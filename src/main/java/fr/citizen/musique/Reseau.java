package fr.citizen.musique;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Messages joueur → serveur. Tout est revérifié ici : distance, verrou, contenu. */
public final class Reseau {

    private Reseau() {}

    public static final int SUIVANT = 0, PAUSE = 1, ARRETER = 2, BOUCLE = 3, VERROU = 4, VOLUME = 5, RETIRER = 6, ECHEC = 7;
    public static final int LOT_MAX = 30;
    private static final Map<UUID, Long> DERNIER_AJOUT = new HashMap<>();

    public record Ajouter(BlockPos pos, List<Morceau> morceaux) implements CustomPacketPayload {
        public static final Type<Ajouter> TYPE = new Type<>(CitizenMusique.id("ajouter"));
        public static final StreamCodec<ByteBuf, Ajouter> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Ajouter::pos,
                Morceau.STREAM_CODEC.apply(ByteBufCodecs.list(LOT_MAX)), Ajouter::morceaux,
                Ajouter::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Action(BlockPos pos, int action, int valeur) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(CitizenMusique.id("action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Action::pos,
                ByteBufCodecs.VAR_INT, Action::action,
                ByteBufCodecs.VAR_INT, Action::valeur,
                Action::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1").optional();
        r.playToServer(Ajouter.TYPE, Ajouter.CODEC, Reseau::surAjout);
        r.playToServer(Action.TYPE, Action.CODEC, Reseau::surAction);
    }

    @Nullable
    private static HarpeBlockEntity harpe(ServerPlayer joueur, BlockPos pos) {
        if (joueur.isSpectator() || joueur.distanceToSqr(pos.getCenter()) > 10 * 10) return null;
        if (!(joueur.serverLevel().getBlockEntity(pos) instanceof HarpeBlockEntity h)) return null;
        if (Config.RESERVE_STAFF.get() && !joueur.hasPermissions(2)) {
            dire(joueur, "Seul le staff peut jouer de la harpe.", ChatFormatting.RED);
            return null;
        }
        if (!h.peutPiloter(joueur)) {
            dire(joueur, "Cette harpe est verrouillée par son propriétaire.", ChatFormatting.RED);
            return null;
        }
        return h;
    }

    private static void surAjout(Ajouter p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer joueur)) return;
            long now = System.currentTimeMillis();
            Long avant = DERNIER_AJOUT.put(joueur.getUUID(), now);
            if (avant != null && now - avant < 1000) return;
            HarpeBlockEntity h = harpe(joueur, p.pos());
            if (h == null) return;
            int n = h.ajouter(p.morceaux());
            if (n == 0) {
                dire(joueur, "Rien n'a été ajouté : file pleine ou morceau de plus de " + Config.DUREE_MAX.get() + " min.", ChatFormatting.RED);
                return;
            }
            dire(joueur, n == 1 ? "Ajouté : " + p.morceaux().get(0).nom() : n + " morceaux ajoutés.", ChatFormatting.GOLD);
            for (Morceau m : p.morceaux()) {
                CitizenMusique.LOG.info("{} a ajouté « {} » ({}) sur la harpe {}", joueur.getGameProfile().getName(), m.nom(), m.id(), p.pos().toShortString());
            }
        });
    }

    private static void surAction(Action p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer joueur)) return;
            if (p.action() == ECHEC) { // vient de tout joueur à portée d'oreille, pas seulement de celui qui pilote
                int r = Config.RAYON.get() + 12;
                if (joueur.distanceToSqr(p.pos().getCenter()) < r * r
                        && joueur.serverLevel().getBlockEntity(p.pos()) instanceof HarpeBlockEntity cible) cible.signalerEchec(joueur, p.valeur());
                return;
            }
            HarpeBlockEntity h = harpe(joueur, p.pos());
            if (h == null) return;
            switch (p.action()) {
                case SUIVANT -> h.suivant(false);
                case PAUSE -> h.basculerPause();
                case ARRETER -> h.arreter();
                case BOUCLE -> h.basculerBoucle();
                case VERROU -> {
                    if (h.gere(joueur)) h.basculerVerrou();
                    else dire(joueur, "Seul le propriétaire peut verrouiller cette harpe.", ChatFormatting.RED);
                }
                case VOLUME -> h.setVolume(p.valeur());
                case RETIRER -> h.retirer(p.valeur());
                default -> { }
            }
        });
    }

    private static void dire(ServerPlayer joueur, String texte, ChatFormatting couleur) {
        joueur.displayClientMessage(Component.literal(texte).withStyle(couleur), true);
    }
}
