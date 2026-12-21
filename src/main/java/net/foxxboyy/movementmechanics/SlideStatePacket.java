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
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Server to client: tells other players who is sliding. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record SlideStatePacket(int entityId, boolean sliding) implements CustomPacketPayload {

    public static final Type<SlideStatePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "slide_state"));

    public static final StreamCodec<ByteBuf, SlideStatePacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SlideStatePacket::entityId,
            ByteBufCodecs.BOOL, SlideStatePacket::sliding,
            SlideStatePacket::new);

    private static final Set<UUID> SERVER_SLIDING = new HashSet<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void broadcast(ServerPlayer player, boolean sliding) {
        if (sliding) {
            SERVER_SLIDING.add(player.getUUID());
        } else {
            SERVER_SLIDING.remove(player.getUUID());
        }
        PacketDistributor.sendToPlayersTrackingEntity(player, new SlideStatePacket(player.getId(), sliding));
    }

    static void handle(SlideStatePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> SlideAnimation.setRemote(packet.entityId, packet.sliding));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            PacketDistributor.sendToPlayer(viewer,
                    new SlideStatePacket(target.getId(), SERVER_SLIDING.contains(target.getUUID())));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER_SLIDING.remove(event.getEntity().getUUID());
    }
}
