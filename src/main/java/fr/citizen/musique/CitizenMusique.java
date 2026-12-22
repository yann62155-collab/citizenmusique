package fr.citizen.musique;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(CitizenMusique.MODID)
public final class CitizenMusique {

    public static final String MODID = "citizenmusique";
    public static final Logger LOG = LoggerFactory.getLogger("Citizen Musique");

    public CitizenMusique(IEventBus modBus, ModContainer container) {
        Registre.register(modBus);
        container.registerConfig(ModConfig.Type.SERVER, Config.SERVEUR_SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, Config.CLIENT_SPEC);
        modBus.addListener(Reseau::register);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) event.accept(Registre.HARPE_ITEM.get());
        });
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> MusiqueCommande.register(event.getDispatcher()));
    }

    public static ResourceLocation id(String chemin) {
        return ResourceLocation.fromNamespaceAndPath(MODID, chemin);
    }
}
