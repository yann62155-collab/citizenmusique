package fr.citizen.musique;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * État d'une harpe. Le serveur ne transporte aucun son : il tient la file et l'horloge du morceau,
 * et chaque joueur proche lit le même morceau à la même position.
 */
public class HarpeBlockEntity extends BlockEntity {

    /** Avance laissée aux joueurs pour charger le morceau avant la première note. */
    private static final long PREPARATION_MS = 3500;
    private static final int RESYNC_TICKS = 200;

    private final List<Morceau> file = new ArrayList<>();
    @Nullable private Morceau courant;
    @Nullable private UUID proprietaire;
    private boolean verrou;
    private boolean boucle;
    private boolean pause;
    private int volume = 80;
    private long positionMs;
    /** Change à chaque nouveau départ de morceau. */
    private int serie;
    private int rayon = 32;

    /** Joueurs qui n'arrivent pas à lire le morceau en cours. */
    private final Set<UUID> echecs = new HashSet<>();
    private long horloge;
    private int ticks;
    /** Côté joueur : moment de réception du dernier état. */
    private long recuMs;

    public HarpeBlockEntity(BlockPos pos, BlockState state) {
        super(Registre.HARPE_BE.get(), pos, state);
    }

    // ---------- Lecture de l'état ----------

    @Nullable public Morceau courant() { return courant; }
    public List<Morceau> file() { return file; }
    public boolean verrou() { return verrou; }
    public boolean boucle() { return boucle; }
    public boolean enPause() { return pause; }
    public int volume() { return volume; }
    public int serie() { return serie; }
    public int rayon() { return rayon; }

    /** Position du morceau estimée chez le joueur (négative pendant la préparation). */
    public long positionEstimee() {
        return pause || courant == null ? positionMs : positionMs + System.currentTimeMillis() - recuMs;
    }

    public boolean gere(Player joueur) {
        return joueur.hasPermissions(2) || joueur.getUUID().equals(proprietaire);
    }

    public boolean peutPiloter(Player joueur) {
        return !verrou || gere(joueur);
    }

    public void setProprietaire(UUID joueur) {
        proprietaire = joueur;
        synchroniser();
    }

    // ---------- Actions (serveur) ----------

    /** Ajoute des morceaux ; renvoie le nombre réellement ajouté. */
    public int ajouter(List<Morceau> morceaux) {
        int n = 0;
        int dureeMax = Config.DUREE_MAX.get() * 60_000;
        for (Morceau m : morceaux) {
            if (file.size() >= Config.FILE_MAX.get()) break;
            Morceau ok = m.verifie(dureeMax);
            if (ok == null) continue;
            file.add(ok);
            n++;
        }
        if (n > 0) {
            if (courant == null) suivant(false);
            else synchroniser();
        }
        return n;
    }

    /** Passe au morceau suivant. En boucle, le morceau terminé retourne en fin de file. */
    public void suivant(boolean garder) {
        if (garder && courant != null) file.add(courant);
        courant = file.isEmpty() ? null : file.remove(0);
        positionMs = -PREPARATION_MS;
        pause = false;
        serie++;
        echecs.clear();
        synchroniser();
    }

    /** Un joueur signale que le morceau est refusé chez lui. À la moitié des joueurs présents, on passe au suivant. */
    public void signalerEchec(ServerPlayer joueur, int serieRefusee) {
        if (courant == null || pause || serieRefusee != serie || !(level instanceof ServerLevel monde)) return;
        echecs.add(joueur.getUUID());
        List<ServerPlayer> autour = monde.getPlayers(p -> p.distanceToSqr(worldPosition.getCenter()) < (double) rayon * rayon);
        long touches = autour.stream().filter(p -> echecs.contains(p.getUUID())).count();
        if (touches == 0 || touches * 2 < autour.size()) return;
        Component texte = Component.literal("« " + courant.titre() + " » est refusé" + (courant.duRoyaume() ? "" : " par YouTube")
                + (file.isEmpty() ? "." : ", morceau suivant…")).withStyle(ChatFormatting.RED);
        autour.forEach(p -> p.displayClientMessage(texte, true));
        CitizenMusique.LOG.warn("Harpe {} : « {} » ({}) refusé chez les joueurs, on passe.", worldPosition.toShortString(), courant.nom(), courant.id());
        suivant(false);
    }

    public void arreter() {
        file.clear();
        courant = null;
        pause = false;
        serie++;
        synchroniser();
    }

    public void retirer(int index) {
        if (index >= 0 && index < file.size()) {
            file.remove(index);
            synchroniser();
        }
    }

    public void basculerPause() {
        if (courant == null) return;
        pause = !pause;
        synchroniser();
    }

    public void basculerBoucle() {
        boucle = !boucle;
        synchroniser();
    }

    public void basculerVerrou() {
        verrou = !verrou;
        synchroniser();
    }

    public void setVolume(int v) {
        volume = Math.max(0, Math.min(100, v));
        synchroniser();
    }

    void tickServeur() {
        long now = System.currentTimeMillis();
        long ecoule = horloge == 0 ? 0 : Math.max(0, Math.min(1000, now - horloge));
        horloge = now;
        if (courant == null || pause) return;
        positionMs += ecoule;
        if (positionMs > courant.dureeMs() + 1200) {
            suivant(boucle);
        } else if (++ticks % RESYNC_TICKS == 0) {
            synchroniser();
        }
    }

    private void synchroniser() {
        setChanged();
        if (!(level instanceof ServerLevel monde)) return;
        rayon = Config.RAYON.get();
        BlockState etat = getBlockState();
        boolean joue = courant != null && !pause;
        if (etat.getValue(HarpeBlock.JOUE) != joue) {
            monde.setBlock(worldPosition, etat.setValue(HarpeBlock.JOUE, joue), 3);
        }
        monde.getChunkSource().blockChanged(worldPosition);
    }

    // ---------- Sauvegarde et envoi aux joueurs ----------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ecrire(tag);
    }

    private void ecrire(CompoundTag tag) {
        if (courant != null) tag.put("courant", courant.versTag());
        ListTag l = new ListTag();
        for (Morceau m : file) l.add(m.versTag());
        tag.put("file", l);
        if (proprietaire != null) tag.putUUID("proprietaire", proprietaire);
        tag.putBoolean("verrou", verrou);
        tag.putBoolean("boucle", boucle);
        tag.putBoolean("pause", pause);
        tag.putInt("volume", volume);
        tag.putLong("position", positionMs);
        tag.putInt("serie", serie);
        tag.putInt("rayon", rayon);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        courant = tag.contains("courant") ? Morceau.depuisTag(tag.getCompound("courant")) : null;
        file.clear();
        ListTag l = tag.getList("file", Tag.TAG_COMPOUND);
        for (int i = 0; i < l.size(); i++) file.add(Morceau.depuisTag(l.getCompound(i)));
        proprietaire = tag.hasUUID("proprietaire") ? tag.getUUID("proprietaire") : null;
        verrou = tag.getBoolean("verrou");
        boucle = tag.getBoolean("boucle");
        pause = tag.getBoolean("pause");
        volume = tag.contains("volume") ? tag.getInt("volume") : 80;
        positionMs = tag.getLong("position");
        serie = tag.getInt("serie");
        rayon = tag.contains("rayon") ? tag.getInt("rayon") : 32;
        recuMs = System.currentTimeMillis();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ecrire(tag);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
