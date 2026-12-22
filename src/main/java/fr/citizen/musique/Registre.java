package fr.citizen.musique;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class Registre {

    private Registre() {}

    public static final DeferredRegister.Blocks BLOCS = DeferredRegister.createBlocks(CitizenMusique.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CitizenMusique.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CitizenMusique.MODID);

    public static final DeferredBlock<HarpeBlock> HARPE = BLOCS.register("harpe",
            () -> new HarpeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredItem<BlockItem> HARPE_ITEM = ITEMS.register("harpe",
            () -> new BlockItem(HARPE.get(), new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HarpeBlockEntity>> HARPE_BE =
            BLOCK_ENTITIES.register("harpe", () -> BlockEntityType.Builder.of(HarpeBlockEntity::new, HARPE.get()).build(null));

    public static void register(IEventBus modBus) {
        BLOCS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
    }
}
