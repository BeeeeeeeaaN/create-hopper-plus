package dev.claude.hopperplus.client;

import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.TooltipModifier;
import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** Client entry: screen, lamp renderer + its models, Create-style item tooltip. */
@Mod(value = CreateHopperPlus.MODID, dist = Dist.CLIENT)
public final class CHPClient {
    public CHPClient(IEventBus modBus) {
        modBus.addListener(CHPClient::screens);
        modBus.addListener(CHPClient::renderers);
        modBus.addListener(CHPClient::models);
        modBus.addListener(CHPClient::setup);
    }

    private static void screens(RegisterMenuScreensEvent e) {
        e.register(CHPRegistry.HOPPER_PLUS_MENU.get(), HopperPlusScreen::new);
    }

    private static void renderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(CHPRegistry.HOPPER_PLUS_BE.get(), HopperPlusRenderer::new);
    }

    private static void models(ModelEvent.RegisterAdditional e) {
        for (ModelResourceLocation m : HopperPlusRenderer.LAMP_MODELS) e.register(m);
    }

    private static void setup(FMLClientSetupEvent e) {
        e.enqueueWork(() -> TooltipModifier.REGISTRY.register(CHPRegistry.HOPPER_PLUS_ITEM.get(),
                new ItemDescription.Modifier(CHPRegistry.HOPPER_PLUS_ITEM.get(), FontHelper.Palette.STANDARD_CREATE)));
    }
}
