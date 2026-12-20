package dev.claude.hopperplus.compat.jei;

import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.client.HopperPlusScreen;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.hopper.HopperPlusMenu;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Drag a plain item from JEI onto a filter slot. Only loaded when JEI is present. */
@JeiPlugin
public class CHPJeiPlugin implements IModPlugin {
    @Override public ResourceLocation getPluginUid() { return CreateHopperPlus.id("jei"); }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration r) {
        r.addGhostIngredientHandler(HopperPlusScreen.class, new IGhostIngredientHandler<>() {
            @Override
            public <I> List<Target<I>> getTargetsTyped(HopperPlusScreen screen, ITypedIngredient<I> ing, boolean doStart) {
                List<Target<I>> out = new ArrayList<>();
                Optional<ItemStack> item = ing.getIngredient(VanillaTypes.ITEM_STACK);
                // Create filter items are physical (one item = one filter): they can't be conjured from JEI
                if (item.isEmpty() || HopperPlusBlockEntity.isPhysicalFilter(item.get())) return out;
                for (int i = 0; i < HopperPlusMenu.N; i++) {
                    final int slot = i;
                    final var rect = screen.filterRect(i);
                    out.add(new Target<>() {
                        @Override public net.minecraft.client.renderer.Rect2i getArea() { return rect; }
                        @Override public void accept(I o) { if (o instanceof ItemStack s) screen.setFilterFromJei(slot, s); }
                    });
                }
                return out;
            }
            @Override public void onComplete() {}
        });
    }
}
