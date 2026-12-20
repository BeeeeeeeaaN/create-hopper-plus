package dev.claude.hopperplus.registry;

import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.hopper.HopperPlusBlock;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.hopper.HopperPlusMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** All registrations of CHP. Registry ID: create_hopper_plus:hopper_plus (block, item, block entity, menu). */
public final class CHPRegistry {
    public static final String HOPPER_PLUS = "hopper_plus";

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateHopperPlus.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateHopperPlus.MODID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateHopperPlus.MODID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, CreateHopperPlus.MODID);

    public static final DeferredBlock<HopperPlusBlock> HOPPER_PLUS_BLOCK = BLOCKS.register(HOPPER_PLUS,
            () -> new HopperPlusBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f)
                    .sound(SoundType.COPPER)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredItem<BlockItem> HOPPER_PLUS_ITEM =
            ITEMS.register(HOPPER_PLUS, () -> new BlockItem(HOPPER_PLUS_BLOCK.get(), new Item.Properties()));

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HopperPlusBlockEntity>> HOPPER_PLUS_BE =
            BLOCK_ENTITIES.register(HOPPER_PLUS,
                    () -> BlockEntityType.Builder.of(HopperPlusBlockEntity::new, HOPPER_PLUS_BLOCK.get()).build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<HopperPlusMenu>> HOPPER_PLUS_MENU =
            MENUS.register(HOPPER_PLUS, () -> IMenuTypeExtension.create(HopperPlusMenu::new));

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
    }

    private CHPRegistry() {}
}
