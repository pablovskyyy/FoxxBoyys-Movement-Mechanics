package net.foxxboyy.movementmechanics;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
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

    private static final Map<UUID, GrappleRopePacket> ACTIVE_ROPES = new ConcurrentHashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static boolean isPlayerHookedServer(UUID playerUuid) {
        GrappleRopePacket pkt = ACTIVE_ROPES.get(playerUuid);
        return pkt != null && pkt.hooked();
    }

    public static void sendHooked(int targetEntityId, double x, double y, double z) {
        PacketDistributor.sendToServer(new GrappleRopePacket(0, true, targetEntityId, x, y, z));
    }

    public static void sendReleased() {
        PacketDistributor.sendToServer(new GrappleRopePacket(0, false, -1, 0, 0, 0));
    }

    public static void handleServer(GrappleRopePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sender)) {
                return;
            }

            GrappleRopePacket broadcast = new GrappleRopePacket(
                    sender.getId(),
                    pkt.hooked,
                    pkt.targetEntityId,
                    pkt.anchorX,
                    pkt.anchorY,
                    pkt.anchorZ
            );

            if (pkt.hooked) {
                ACTIVE_ROPES.put(sender.getUUID(), broadcast);
            } else {
                ACTIVE_ROPES.remove(sender.getUUID());
            }

            // Send to all tracking players AND ensure all clients in the same level get it
            // if tracking range/entity-tracker lag skips a newly spawned player.
            for (ServerPlayer player : sender.serverLevel().players()) {
                if (player.getUUID().equals(sender.getUUID())) {
                    continue;
                }
                PacketDistributor.sendToPlayer(player, broadcast);
            }
        });
    }

    public static void handleClient(GrappleRopePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GrappleClient.updateRemoteRope(
                pkt.playerId,
                pkt.hooked,
                pkt.targetEntityId,
                pkt.anchorX,
                pkt.anchorY,
                pkt.anchorZ
        ));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) {
            return;
        }
        if (!(event.getTarget() instanceof ServerPlayer tracked)) {
            return;
        }

        GrappleRopePacket active = ACTIVE_ROPES.get(tracked.getUUID());
        if (active != null && active.hooked()) {
            PacketDistributor.sendToPlayer(viewer, new GrappleRopePacket(
                    tracked.getId(),
                    true,
                    active.targetEntityId(),
                    active.anchorX(),
                    active.anchorY(),
                    active.anchorZ()
            ));
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        GrappleRopePacket removed = ACTIVE_ROPES.remove(uuid);
        if (removed != null && event.getEntity() instanceof ServerPlayer departed) {
            GrappleRopePacket release = new GrappleRopePacket(
                    departed.getId(), false, -1, 0, 0, 0
            );
            for (ServerPlayer player : departed.serverLevel().players()) {
                if (!player.getUUID().equals(departed.getUUID())) {
                    PacketDistributor.sendToPlayer(player, release);
                }
            }
        }
    }
}