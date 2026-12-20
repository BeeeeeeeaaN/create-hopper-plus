package dev.claude.hopperplus;

import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.network.SetFilterPayload;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Create: Hopper Plus (CHP). Create is required; Create: Filter Plus and JEI are optional. */
@Mod(CreateHopperPlus.MODID)
public final class CreateHopperPlus {
    public static final String MODID = "create_hopper_plus";

    public CreateHopperPlus(IEventBus modBus) {
        CHPRegistry.register(modBus);
        modBus.addListener(CreateHopperPlus::registerCapabilities);
        modBus.addListener(CreateHopperPlus::registerPayloads);
        modBus.addListener(CreateHopperPlus::addToTabs);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent e) {
        e.registerBlockEntity(Capabilities.ItemHandler.BLOCK, CHPRegistry.HOPPER_PLUS_BE.get(),
                (HopperPlusBlockEntity be, net.minecraft.core.Direction side) -> be.external);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent e) {
        e.registrar("1").playToServer(SetFilterPayload.TYPE, SetFilterPayload.CODEC, SetFilterPayload::handle);
    }

    private static void addToTabs(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS)
            e.insertAfter(new ItemStack(Items.HOPPER), new ItemStack(CHPRegistry.HOPPER_PLUS_ITEM.get()),
                    net.minecraft.world.item.CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }
}
