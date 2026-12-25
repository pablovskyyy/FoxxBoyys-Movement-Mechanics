package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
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

/** Tells everyone who has rainbow mode on. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record RainbowPacket(int entityId, boolean on) implements CustomPacketPayload {
    public static final Type<RainbowPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "rainbow"));

    public static final StreamCodec<ByteBuf, RainbowPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, RainbowPacket::entityId,
            ByteBufCodecs.BOOL, RainbowPacket::on,
            RainbowPacket::new);

    /** Entity ids of other rainbow players, as known by this client. */
    static final Set<Integer> CLIENT = new HashSet<>();
    private static final Set<UUID> SERVER = new HashSet<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(RainbowPacket::handleClient, RainbowPacket::handleServer));
        }
    }

    private static void handleClient(RainbowPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (packet.on) {
                CLIENT.add(packet.entityId);
            } else {
                CLIENT.remove(packet.entityId);
            }
        });
    }

    private static void handleServer(RainbowPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (packet.on) {
                    SERVER.add(player.getUUID());
                } else {
                    SERVER.remove(player.getUUID());
                }
                PacketDistributor.sendToPlayersTrackingEntity(player, new RainbowPacket(player.getId(), packet.on));
            }
        });
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            PacketDistributor.sendToPlayer(viewer,
                    new RainbowPacket(target.getId(), SERVER.contains(target.getUUID())));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }
}
