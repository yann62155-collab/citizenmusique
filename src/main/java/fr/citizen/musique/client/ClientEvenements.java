package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.Registre;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

final class ClientEvenements {

    private ClientEvenements() {}

    @EventBusSubscriber(modid = CitizenMusique.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    static final class Mod {
        @SubscribeEvent
        static void rendus(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(Registre.HARPE_BE.get(), HarpeRenderer::new);
        }
    }

    @EventBusSubscriber(modid = CitizenMusique.MODID, value = Dist.CLIENT)
    static final class Jeu {
        @SubscribeEvent
        static void tick(ClientTickEvent.Post event) {
            LecteurClient.tick();
        }

        @SubscribeEvent
        static void deconnexion(ClientPlayerNetworkEvent.LoggingOut event) {
            LecteurClient.toutArreter();
        }
    }
}
