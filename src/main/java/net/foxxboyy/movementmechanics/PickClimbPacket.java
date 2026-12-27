package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Tells other players who is climbing with pickaxes, and which way the wall is. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record PickClimbPacket(int entityId, boolean climbing, float wallYaw) implements CustomPacketPayload {
    public static final Type<PickClimbPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "pick_climb_sync"));

    public static final StreamCodec<ByteBuf, PickClimbPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PickClimbPacket::entityId,
            ByteBufCodecs.BOOL, PickClimbPacket::climbing,
            ByteBufCodecs.FLOAT, PickClimbPacket::wallYaw,
            PickClimbPacket::new);

    /** Other climbing players on this client: entity id to wall yaw. */
    static final Map<Integer, Float> CLIENT = new HashMap<>();
    private static final Map<UUID, Float> SERVER = new HashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(PickClimbPacket::handleClient, PickClimbPacket::handleServer));
        }
    }

    private static void handleClient(PickClimbPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (packet.climbing) {
                CLIENT.put(packet.entityId, packet.wallYaw);
            } else {
                CLIENT.remove(packet.entityId);
            }
        });
    }

    private static void handleServer(PickClimbPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (packet.climbing) {
                    SERVER.put(player.getUUID(), packet.wallYaw);
                } else {
                    SERVER.remove(player.getUUID());
                }
                PacketDistributor.sendToPlayersTrackingEntity(player,
                        new PickClimbPacket(player.getId(), packet.climbing, packet.wallYaw));
            }
        });
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            Float yaw = SERVER.get(target.getUUID());
            PacketDistributor.sendToPlayer(viewer,
                    new PickClimbPacket(target.getId(), yaw != null, yaw == null ? 0.0F : yaw));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
    public static final class Client {
        private static boolean sent;
        private static float sentYaw;

        @SubscribeEvent
        public static void onTick(ClientTickEvent.Post event) {
            Player player = Minecraft.getInstance().player;
            if (player == null) {
                return;
            }
            boolean climbing = SlideClient.isPickClimbing(player);
            float yaw = climbing ? SlideClient.pickWallYaw() : 0.0F;
            if (climbing != sent || yaw != sentYaw) {
                sent = climbing;
                sentYaw = yaw;
                PacketDistributor.sendToServer(new PickClimbPacket(player.getId(), climbing, yaw));
            }
        }

        /** Other players' bodies turn to the wall, like the climber's own does. */
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            Player player = event.getEntity();
            if (!player.level().isClientSide || player == Minecraft.getInstance().player) {
                return;
            }
            Float yaw = CLIENT.get(player.getId());
            if (yaw != null) {
                player.yBodyRot = Mth.approachDegrees(player.yBodyRotO, yaw, 35.0F);
            }
        }

        @SubscribeEvent
        public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            sent = false;
            sentYaw = 0.0F;
            CLIENT.clear();
        }
    }
}
