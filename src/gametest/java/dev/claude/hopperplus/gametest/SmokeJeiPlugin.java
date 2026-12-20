package dev.claude.hopperplus.gametest;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** Dev-only: gives the client smoke run the JEI runtime (search box text, ingredient under the mouse). */
@JeiPlugin
public class SmokeJeiPlugin implements IModPlugin {
    static IJeiRuntime runtime;

    @Override public ResourceLocation getPluginUid() { return ResourceLocation.fromNamespaceAndPath("chptest", "smoke"); }
    @Override public void onRuntimeAvailable(IJeiRuntime r) { runtime = r; }
    @Override public void onRuntimeUnavailable() { runtime = null; }

    static boolean ready() { return runtime != null && runtime.getIngredientListOverlay().isListDisplayed(); }
    static void search(String text) { runtime.getIngredientFilter().setFilterText(text); }
    static Optional<ItemStack> itemUnderMouse() {
        return runtime.getIngredientListOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK) instanceof ItemStack s
                ? Optional.of(s) : Optional.empty();
    }
}
