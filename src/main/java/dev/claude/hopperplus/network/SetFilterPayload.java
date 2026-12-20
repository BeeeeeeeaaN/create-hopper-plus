package dev.claude.hopperplus.network;

import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.hopper.HopperPlusMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * client → server: JEI drag & drop of an item onto a filter slot (JEI has no carried item on the server).
 * Checked on the server: same open menu (container id), menu still valid, slot range, plain items only, count 1.
 */
public record SetFilterPayload(int containerId, int slot, ItemStack stack) implements CustomPacketPayload {
    public static final Type<SetFilterPayload> TYPE = new Type<>(CreateHopperPlus.id("set_filter"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SetFilterPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetFilterPayload::containerId,
            ByteBufCodecs.VAR_INT, SetFilterPayload::slot,
            ItemStack.OPTIONAL_STREAM_CODEC, SetFilterPayload::stack,
            SetFilterPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(SetFilterPayload m, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer p) || p.isSpectator()) return;
        if (!(p.containerMenu instanceof HopperPlusMenu menu) || menu.containerId != m.containerId || !menu.stillValid(p)) return;
        menu.setGhostFilter(m.slot, m.stack.isEmpty() ? ItemStack.EMPTY : m.stack.copyWithCount(1));
    }
}
