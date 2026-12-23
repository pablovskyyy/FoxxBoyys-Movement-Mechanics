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

/**
 * One player's animation for one action, synced both ways. The whole file is sent, because other
 * players don't have it. Empty text means the default; action -1 forgets the player.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record FbaniPacket(UUID player, int action, String text) implements CustomPacketPayload {

    /** A client can't send more than 32767 bytes at once. */
    public static final int MAX_TEXT = 30000;

    public static final Type<FbaniPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "fbani"));

    public static final StreamCodec<ByteBuf, FbaniPacket> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, FbaniPacket::player,
            ByteBufCodecs.VAR_INT, FbaniPacket::action,
            ByteBufCodecs.stringUtf8(MAX_TEXT), FbaniPacket::text,
            FbaniPacket::new);

    // Separate maps, because a single player game runs both sides in one program
    private static final Map<UUID, String[]> SERVER = new HashMap<>();
    private static final Map<UUID, FbaniAnimation[]> CLIENT = new HashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Another player's choices, indexed by action, or null if they use only defaults. */
    static FbaniAnimation[] remote(UUID player) {
        return CLIENT.get(player);
    }

    static void clearClient() {
        CLIENT.clear();
    }

    private static boolean validAction(int action) {
        return action >= 0 && action < FbaniAction.ALL.length;
    }

    private static void handleServer(FbaniPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !validAction(packet.action)) {
                return;
            }
            String text = null;
            if (!packet.text.isEmpty()) {
                try {
                    // Checked and clamped here, so a modified client can't send nonsense to others
                    text = FbaniAnimation.parse(packet.text).write();
                } catch (IOException e) {
                    return;
                }
                if (text.length() > MAX_TEXT) {
                    return;
                }
            }
            String[] texts = SERVER.computeIfAbsent(player.getUUID(),
                    id -> new String[FbaniAction.ALL.length]);
            if (java.util.Objects.equals(texts[packet.action], text)) {
                return;
            }
            texts[packet.action] = text;
            // The sender's own id, whatever the packet claimed
            PacketDistributor.sendToAllPlayers(
                    new FbaniPacket(player.getUUID(), packet.action, text == null ? "" : text));
        });
    }

    private static void handleClient(FbaniPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (packet.action == -1) {
                CLIENT.remove(packet.player);
                return;
            }
            if (!validAction(packet.action)) {
                return;
            }
            FbaniAnimation animation = null;
            if (!packet.text.isEmpty()) {
                try {
                    animation = FbaniAnimation.parse(packet.text);
                } catch (IOException e) {
                    return;
                }
            }
            CLIENT.computeIfAbsent(packet.player,
                    id -> new FbaniAnimation[FbaniAction.ALL.length])[packet.action] = animation;
        });
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer viewer) {
            SERVER.forEach((id, texts) -> {
                for (int i = 0; i < texts.length; i++) {
                    if (texts[i] != null) {
                        PacketDistributor.sendToPlayer(viewer, new FbaniPacket(id, i, texts[i]));
                    }
                }
            });
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        if (SERVER.remove(id) != null) {
            PacketDistributor.sendToAllPlayers(new FbaniPacket(id, -1, ""));
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(FbaniPacket::handleClient, FbaniPacket::handleServer));
        }
    }
}
