package fr.citizen.musique.client;

import fr.citizen.musique.HarpeBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Seul point de passage du code commun vers le code client. */
public final class ClientAcces {

    private ClientAcces() {}

    public static void ouvrirHarpe(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getBlockEntity(pos) instanceof HarpeBlockEntity) {
            MoteurAudio.preparer();
            mc.setScreen(new HarpeScreen(pos));
        }
    }

    public static void tickHarpe(HarpeBlockEntity harpe) {
        LecteurClient.tickHarpe(harpe);
    }
}
