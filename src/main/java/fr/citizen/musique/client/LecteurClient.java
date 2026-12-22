package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.Config;
import fr.citizen.musique.HarpeBlockEntity;
import fr.citizen.musique.Morceau;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Lit chez le joueur les harpes proches, calées sur la position donnée par le serveur. */
final class LecteurClient {

    private LecteurClient() {}

    private static final Map<BlockPos, Session> SESSIONS = new HashMap<>();
    private static int ticks;

    static void tickHarpe(HarpeBlockEntity harpe) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        BlockPos pos = harpe.getBlockPos();
        Morceau m = harpe.courant();
        Session s = SESSIONS.get(pos);
        double d = Math.sqrt(mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5));
        boolean audible = m != null && !harpe.enPause() && Config.MON_VOLUME.get() > 0
                && mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0
                && mc.options.getSoundSourceVolume(SoundSource.RECORDS) > 0
                && d < harpe.rayon() + (s == null ? 4 : 10);
        if (s != null && (!audible || s.serie != harpe.serie())) {
            s.fermer();
            SESSIONS.remove(pos);
            s = null;
        }
        if (!audible) return;
        if (s == null) {
            s = new Session(pos.immutable(), harpe.serie(), m);
            SESSIONS.put(s.pos, s);
        }
        s.vu = ticks;
        float loin = (float) Math.max(0, Math.min(1, (d - 3) / Math.max(1, harpe.rayon() - 3)));
        s.gain = (1 - loin) * (1 - loin) * harpe.volume() / 100F * Config.MON_VOLUME.get() / 100F;
        s.tick(mc, harpe);
    }

    /** Coupe les harpes cassées, déchargées ou laissées derrière soi. */
    static void tick() {
        ticks++;
        for (Iterator<Session> it = SESSIONS.values().iterator(); it.hasNext(); ) {
            Session s = it.next();
            if (ticks - s.vu > 10) {
                s.fermer();
                it.remove();
            }
        }
    }

    static void toutArreter() {
        SESSIONS.values().forEach(Session::fermer);
        SESSIONS.clear();
    }

    private static final class Session {
        final BlockPos pos;
        final int serie;
        final Morceau morceau;
        int vu;
        float gain;

        private CompletableFuture<InputStream> ouverture;
        private long debut;
        private FluxAudio flux;
        private SonHarpe son;
        private int lance;
        private int attendre;
        private int essais;
        private boolean abandon;

        Session(BlockPos pos, int serie, Morceau morceau) {
            this.pos = pos;
            this.serie = serie;
            this.morceau = morceau;
        }

        void tick(Minecraft mc, HarpeBlockEntity harpe) {
            long attendu = harpe.positionEstimee();
            if (abandon || attendu > morceau.dureeMs()) return;
            if (attendre > 0) { attendre--; return; }

            if (flux == null) {
                if (ouverture == null) {
                    // On vise un peu plus loin que la position actuelle, le temps que le morceau charge.
                    debut = attendu <= 0 ? 0 : attendu + 2500;
                    if (debut >= morceau.dureeMs() - 1500) { abandon = true; return; }
                    ouverture = MoteurAudio.ouvrir(morceau.id(), debut);
                }
                if (!ouverture.isDone()) return;
                try {
                    flux = new FluxAudio(ouverture.join(), debut);
                } catch (RuntimeException e) {
                    echec(mc, MoteurAudio.message(e));
                }
                ouverture = null;
                return;
            }

            flux.remplir();
            if (flux.erreur() != null) { echec(mc, flux.erreur()); return; }

            if (son == null) {
                long retard = attendu - flux.positionMs();
                if (retard > 40) flux.sauter(retard);
                boolean pret = flux.disponibleMs() >= 1500 || flux.finRecue();
                if (pret && attendu >= flux.positionMs() - 60) {
                    if (flux.termine()) { abandon = true; return; }
                    mc.getMusicManager().stopPlaying();
                    son = new SonHarpe(flux, pos, gain);
                    lance = ticks;
                    mc.getSoundManager().play(son);
                    CitizenMusique.LOG.info("Lecture de « {} » à {} s", morceau.nom(), flux.positionMs() / 1000);
                }
                return;
            }

            son.gain(gain);
            if (ticks % 20 == 0) mc.getMusicManager().stopPlaying();
            notes(mc);
            if (flux.termine()) return;
            int age = ticks - lance;
            long ecart = Math.abs(attendu - (flux.positionMs() - 4L * FluxAudio.BLOC_MS));
            if (age > 60 && (ecart > 4000 || !mc.getSoundManager().isActive(son))) relancer(20);
            else if (age > 600) essais = 0;
        }

        private void notes(Minecraft mc) {
            if (mc.level == null || gain <= 0 || ticks % 14 != 0) return;
            RandomSource r = mc.level.random;
            mc.level.addParticle(ParticleTypes.NOTE, pos.getX() + 0.2 + r.nextDouble() * 0.6, pos.getY() + 2 + r.nextDouble() * 0.4,
                    pos.getZ() + 0.2 + r.nextDouble() * 0.6, r.nextInt(25) / 24.0, 0, 0);
        }

        private void echec(Minecraft mc, String raison) {
            CitizenMusique.LOG.warn("Lecture impossible de « {} » ({}) : {}", morceau.nom(), morceau.id(), raison);
            relancer(60);
            if (abandon && mc.player != null) {
                mc.player.displayClientMessage(Component.literal("Impossible de lire « " + morceau.titre() + " »").withStyle(ChatFormatting.RED), true);
            }
        }

        private void relancer(int delai) {
            fermer();
            if (++essais >= 4) abandon = true;
            attendre = delai * essais;
        }

        void fermer() {
            if (ouverture != null) {
                ouverture.thenAccept(in -> new FluxAudio(in, 0).close());
                ouverture = null;
            }
            if (son != null) {
                son.couper();
                Minecraft.getInstance().getSoundManager().stop(son);
                son = null;
            }
            if (flux != null) {
                flux.close();
                flux = null;
            }
        }
    }
}
