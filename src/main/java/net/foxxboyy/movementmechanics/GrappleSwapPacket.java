package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client -> server: swap the held grappling hook for the slice sword (toSword = true)
 * or give the grappling hook back (toSword = false).
 * Registered in {@link GrappleSlicePacket#register}.
 */
public record GrappleSwapPacket(boolean toSword, double clientSpeed) implements CustomPacketPayload {

    public static final Type<GrappleSwapPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "grapple_swap"));

    public static final StreamCodec<FriendlyByteBuf, GrappleSwapPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, pkt) -> {
                        buf.writeBoolean(pkt.toSword);
                        buf.writeDouble(pkt.clientSpeed);
                    },
                    buf -> new GrappleSwapPacket(buf.readBoolean(), buf.readDouble())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void send(boolean toSword, double clientSpeed) {
        GrappleSwapPacket payload = new GrappleSwapPacket(toSword, clientSpeed);
        try {
            PacketDistributor.sendToServer(payload);
        } catch (Throwable ignored) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                mc.getConnection().send(payload);
            }
        }
    }

    public static void handle(GrappleSwapPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) {
                return;
            }

            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                if (pkt.toSword) {
                    if (GrappleStyle.current() != GrappleStyle.KATANA) {
                        return; // no slicing in this preset
                    }
                    if (GrappleSwordSwap.isSliceSword(player.getMainHandItem())) {
                        return; // already swapped
                    }

                    double speed = Math.max(player.getDeltaMovement().length(), Math.max(0.0, pkt.clientSpeed));
                    double minSpeed = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_MIN_SPEED.get() : 0.35;
                    if (speed < minSpeed) {
                        return;
                    }

                    // apply() does nothing unless the player is actually holding the grapple
                    GrappleSwordSwap.apply(player, GrappleSwordSwap.sharpnessForSpeed(speed, minSpeed));
                } else {
                    GrappleSwordSwap.restore(player);
                }
            }
        });
    }
}
