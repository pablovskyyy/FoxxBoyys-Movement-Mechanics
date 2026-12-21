package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record GrappleRopePacket(
        int playerId,
        boolean hooked,
        int targetEntityId,
        double anchorX,
        double anchorY,
        double anchorZ
) implements CustomPacketPayload {

    public static final Type<GrappleRopePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "grapple_rope"));

    public static final StreamCodec<FriendlyByteBuf, GrappleRopePacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, pkt) -> {
                        buf.writeVarInt(pkt.playerId);
                        buf.writeBoolean(pkt.hooked);
                        buf.writeVarInt(pkt.targetEntityId);
                        buf.writeDouble(pkt.anchorX);
                        buf.writeDouble(pkt.anchorY);
                        buf.writeDouble(pkt.anchorZ);
                    },
                    buf -> new GrappleRopePacket(
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void sendHooked(int targetEntityId, double x, double y, double z) {
        sendToServer(new GrappleRopePacket(0, true, targetEntityId, x, y, z));
    }

    public static void sendReleased() {
        sendToServer(new GrappleRopePacket(0, false, -1, 0, 0, 0));
    }

    private static void sendToServer(GrappleRopePacket payload) {
        try {
            PacketDistributor.sendToServer(payload);
        } catch (Throwable ignored) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                mc.getConnection().send(payload);
            }
        }
    }

    public static void handleServer(GrappleRopePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sender)) {
                return;
            }
            GrappleRopePacket broadcast = new GrappleRopePacket(
                    sender.getId(), pkt.hooked, pkt.targetEntityId, pkt.anchorX, pkt.anchorY, pkt.anchorZ
            );
            PacketDistributor.sendToPlayersTrackingEntity(sender, broadcast);
        });
    }

    public static void handleClient(GrappleRopePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GrappleClient.updateRemoteRope(
                pkt.playerId, pkt.hooked, pkt.targetEntityId, pkt.anchorX, pkt.anchorY, pkt.anchorZ
        ));
    }
}