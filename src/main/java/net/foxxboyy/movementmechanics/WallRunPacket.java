package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** side: -1 wall on the left, 0 not wall running, 1 wall on the right. enabled: mechanics toggled on. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record WallRunPacket(int entityId, int side, boolean enabled) implements CustomPacketPayload {

    public static final Type<WallRunPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "wall_run"));

    public static final StreamCodec<ByteBuf, WallRunPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WallRunPacket::entityId,
            ByteBufCodecs.VAR_INT, WallRunPacket::side,
            ByteBufCodecs.BOOL, WallRunPacket::enabled,
            WallRunPacket::new);

    private static final Map<UUID, WallRunPacket> SERVER_STATES = new HashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(WallRunPacket::handleClient, WallRunPacket::handleServer));
        }
    }

    private static void handleServer(WallRunPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                WallRunPacket state = new WallRunPacket(
                        player.getId(), Integer.signum(packet.side), packet.enabled);
                SERVER_STATES.put(player.getUUID(), state);
                PacketDistributor.sendToPlayersTrackingEntity(player, state);
            }
        });
    }

    private static void handleClient(WallRunPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> SlideAnimation.setRemoteState(packet.entityId, packet.side, packet.enabled));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            WallRunPacket state = SERVER_STATES.get(target.getUUID());
            // Entity ids can change between sessions, so send the current one
            PacketDistributor.sendToPlayer(viewer, new WallRunPacket(target.getId(),
                    state == null ? 0 : state.side, state != null && state.enabled));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER_STATES.remove(event.getEntity().getUUID());
    }
}
