package fr.citizen.musique;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;

/** /musique (staff) : lister et couper les harpes autour de soi. */
final class MusiqueCommande {

    private MusiqueCommande() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("musique").requires(s -> s.hasPermission(2))
                .then(Commands.literal("liste").executes(c -> liste(c.getSource(), 64))
                        .then(Commands.argument("rayon", IntegerArgumentType.integer(1, 160))
                                .executes(c -> liste(c.getSource(), IntegerArgumentType.getInteger(c, "rayon")))))
                .then(Commands.literal("arreter").executes(c -> arreter(c.getSource(), 64))
                        .then(Commands.argument("rayon", IntegerArgumentType.integer(1, 160))
                                .executes(c -> arreter(c.getSource(), IntegerArgumentType.getInteger(c, "rayon"))))));
    }

    private static List<HarpeBlockEntity> harpes(CommandSourceStack s, int rayon) {
        List<HarpeBlockEntity> l = new ArrayList<>();
        ServerLevel monde = s.getLevel();
        BlockPos c = BlockPos.containing(s.getPosition());
        for (int cx = (c.getX() - rayon) >> 4; cx <= (c.getX() + rayon) >> 4; cx++) {
            for (int cz = (c.getZ() - rayon) >> 4; cz <= (c.getZ() + rayon) >> 4; cz++) {
                LevelChunk chunk = monde.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof HarpeBlockEntity h && be.getBlockPos().closerThan(c, rayon)) l.add(h);
                }
            }
        }
        return l;
    }

    private static int liste(CommandSourceStack s, int rayon) {
        List<HarpeBlockEntity> l = harpes(s, rayon);
        s.sendSuccess(() -> Component.literal("Harpes à moins de " + rayon + " blocs : " + l.size()), false);
        for (HarpeBlockEntity h : l) {
            Morceau m = h.courant();
            s.sendSuccess(() -> Component.literal("- " + h.getBlockPos().toShortString() + " : "
                    + (m == null ? "silencieuse" : m.nom() + " (" + h.file().size() + " en attente)")), false);
        }
        return l.size();
    }

    private static int arreter(CommandSourceStack s, int rayon) {
        int n = 0;
        for (HarpeBlockEntity h : harpes(s, rayon)) {
            if (h.courant() == null) continue;
            h.arreter();
            n++;
        }
        int total = n;
        s.sendSuccess(() -> Component.literal("Harpes arrêtées : " + total), true);
        return total;
    }
}
