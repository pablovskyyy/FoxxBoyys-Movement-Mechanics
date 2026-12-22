package net.foxxboyy.movementmechanics;

import com.mojang.logging.LogUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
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

    /** Registers both directions here, so the packet can't be wired up one-way by accident. */
    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("2").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(
                            GrappleRopePacket::handleClient,
                            GrappleRopePacket::handleServer));
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static GrappleRopePacket activeRope(UUID playerUuid) {
        return ACTIVE_ROPES.get(playerUuid);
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
            LogUtils.getLogger().info("[grapple] server got {} hooked={} target={}",
                    sender.getScoreboardName(), pkt.hooked, pkt.targetEntityId);
            if (!pkt.hooked) {
                clearRope(sender);
                return;
            }
            // The server decides: a player who is using their own hook can't be grappled,
            // so two players can never be hooked to each other, even if both click at once.
            if (sender.serverLevel().getEntity(pkt.targetEntityId) instanceof ServerPlayer target
                    && (target == sender || ACTIVE_ROPES.containsKey(target.getUUID()))) {
                clearRope(sender);
                // Always tell the sender, so their client lets go.
                PacketDistributor.sendToPlayer(sender, released(sender.getId()));
                return;
            }

            GrappleRopePacket rope = new GrappleRopePacket(sender.getId(), true,
                    pkt.targetEntityId, pkt.anchorX, pkt.anchorY, pkt.anchorZ);
            ACTIVE_ROPES.put(sender.getUUID(), rope);
            for (ServerPlayer player : sender.serverLevel().players()) {
                if (player != sender) {
                    PacketDistributor.sendToPlayer(player, rope);
                }
            }
        });
    }

    private static GrappleRopePacket released(int playerId) {
        return new GrappleRopePacket(playerId, false, -1, 0, 0, 0);
    }

    /** Releases go to everyone, so nobody keeps a stale rope after a dimension change. */
    private static void clearRope(ServerPlayer owner) {
        if (ACTIVE_ROPES.remove(owner.getUUID()) == null) {
            return;
        }
        GrappleRopePacket release = released(owner.getId());
        for (ServerPlayer player : owner.server.getPlayerList().getPlayers()) {
            if (player != owner) {
                PacketDistributor.sendToPlayer(player, release);
            }
        }
    }

    public static void handleClient(GrappleRopePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            LogUtils.getLogger().info("[grapple] client got rope for entity {} hooked={}",
                    pkt.playerId, pkt.hooked);
            GrappleClient.updateRemoteRope(pkt.playerId, pkt.hooked, pkt.targetEntityId,
                    pkt.anchorX, pkt.anchorY, pkt.anchorZ);
        });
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
        if (active != null) {
            PacketDistributor.sendToPlayer(viewer, active);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearRope(player);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ACTIVE_ROPES.containsKey(player.getUUID())) {
            clearRope(player);
            PacketDistributor.sendToPlayer(player, released(player.getId()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearRope(player);
        }
    }
}
