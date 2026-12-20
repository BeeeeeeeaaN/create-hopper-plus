package dev.claude.hopperplus.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.hopper.HopperPlusBlock;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Draws the lit side lamps from the synced lamp mask (no block state change, so no chunk re-render when slots fill
 * or empty). Lamp i = model {@code create_hopper_plus:block/hopper_plus/lamp_i}, drawn with the same Y rotation as the
 * block model of the current facing, at full brightness. Nothing is drawn while all slots are empty.
 */
public class HopperPlusRenderer implements BlockEntityRenderer<HopperPlusBlockEntity> {
    public static final ModelResourceLocation[] LAMP_MODELS = new ModelResourceLocation[HopperPlusBlockEntity.SLOTS];
    static {
        for (int i = 0; i < LAMP_MODELS.length; i++)
            LAMP_MODELS[i] = ModelResourceLocation.standalone(CreateHopperPlus.id("block/hopper_plus/lamp_" + i));
    }

    public HopperPlusRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(HopperPlusBlockEntity be, float pt, PoseStack ms, MultiBufferSource buf, int light, int overlay) {
        int mask = be.getLampMask();
        if (mask == 0) return;
        ModelManager mm = Minecraft.getInstance().getModelManager();
        BakedModel missing = mm.getMissingModel();
        Direction f = be.getBlockState().getValue(HopperPlusBlock.FACING);
        ms.pushPose();
        if (f != Direction.DOWN) {
            ms.translate(.5, 0, .5);
            ms.mulPose(Axis.YP.rotationDegrees(-yRot(f)));
            ms.translate(-.5, 0, -.5);
        }
        var vc = buf.getBuffer(Sheets.cutoutBlockSheet());
        for (int i = 0; i < LAMP_MODELS.length; i++) {
            if ((mask & (1 << i)) == 0) continue;
            BakedModel model = mm.getModel(LAMP_MODELS[i]);
            if (model == missing) continue;
            Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(ms.last(), vc, be.getBlockState(),
                    model, 1f, 1f, 1f, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.cutout());
        }
        ms.popPose();
    }

    /** same angles as the blockstate file: north 0, east 90, south 180, west 270 */
    static int yRot(Direction f) {
        return switch (f) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        };
    }
}
