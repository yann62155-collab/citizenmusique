package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.Registre;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public final class ClientEvenements {

    private ClientEvenements() {}

    @EventBusSubscriber(modid = CitizenMusique.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Mod {
        @SubscribeEvent
        public static void rendus(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(Registre.HARPE_BE.get(), HarpeRenderer::new);
        }
    }

    @EventBusSubscriber(modid = CitizenMusique.MODID, value = Dist.CLIENT)
    public static final class Jeu {
        @SubscribeEvent
        public static void tick(ClientTickEvent.Post event) {
            LecteurClient.tick();
        }

        @SubscribeEvent
        public static void deconnexion(ClientPlayerNetworkEvent.LoggingOut event) {
            LecteurClient.toutArreter();
        }
    }
}
