package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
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

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A player starting an emote, or stopping when the text is empty. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record EmotePacket(UUID player, String text) implements CustomPacketPayload {
    public static final Type<EmotePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "emote"));

    public static final StreamCodec<ByteBuf, EmotePacket> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, EmotePacket::player,
            ByteBufCodecs.stringUtf8(FbaniPacket.MAX_TEXT), EmotePacket::text,
            EmotePacket::new);

    /** An emote being played, and the age it was first drawn at. */
    public static final class Playing {
        final FbaniAnimation animation;
        float start = -1.0F;

        Playing(FbaniAnimation animation) {
            this.animation = animation;
        }
    }

    private static final Map<UUID, String> SERVER = new HashMap<>();
    private static final Map<UUID, Playing> CLIENT = new HashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static Playing playing(UUID player) {
        return CLIENT.get(player);
    }

    static void set(UUID player, FbaniAnimation animation) {
        if (animation == null) {
            CLIENT.remove(player);
        } else {
            CLIENT.put(player, new Playing(animation));
        }
    }

    static void clearClient() {
        CLIENT.clear();
    }

    private static void handleServer(EmotePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            String text = "";
            if (!packet.text.isEmpty()) {
                try {
                    text = FbaniAnimation.parse(packet.text).write();
                } catch (IOException e) {
                    return;
                }
                if (text.length() > FbaniPacket.MAX_TEXT) {
                    return;
                }
            }
            if (text.isEmpty()) {
                SERVER.remove(player.getUUID());
            } else {
                SERVER.put(player.getUUID(), text);
            }
            PacketDistributor.sendToAllPlayers(new EmotePacket(player.getUUID(), text));
        });
    }

    private static void handleClient(EmotePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            // Our own emote is already set here, and a late echo must not restart a cancelled one
            if (packet.player.equals(context.player().getUUID())) {
                return;
            }
            try {
                set(packet.player, packet.text.isEmpty() ? null : FbaniAnimation.parse(packet.text));
            } catch (IOException e) {
                set(packet.player, null);
            }
        });
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer viewer) {
            SERVER.forEach((id, text) -> PacketDistributor.sendToPlayer(viewer, new EmotePacket(id, text)));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        if (SERVER.remove(id) != null) {
            PacketDistributor.sendToAllPlayers(new EmotePacket(id, ""));
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(EmotePacket::handleClient, EmotePacket::handleServer));
        }
    }
}
