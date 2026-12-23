package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.WeakHashMap;

/** Who is going over a wall and where its top edge is, so everyone sees the hands planted on it. */
public record VaultPacket(int entityId, boolean active, double x, double y, double z, float yaw)
        implements CustomPacketPayload {

    private static final int TIMEOUT = 60; // ticks, in case the end never arrives

    public static final Type<VaultPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "vault"));

    public static final StreamCodec<ByteBuf, VaultPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, VaultPacket::entityId,
            ByteBufCodecs.BOOL, VaultPacket::active,
            ByteBufCodecs.DOUBLE, VaultPacket::x,
            ByteBufCodecs.DOUBLE, VaultPacket::y,
            ByteBufCodecs.DOUBLE, VaultPacket::z,
            ByteBufCodecs.FLOAT, VaultPacket::yaw,
            VaultPacket::new);

    public record Vault(Vec3 edge, float yaw, long since) {}

    // Client side only
    private static final Map<Player, Vault> CLIENT = new WeakHashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Null when not going over a wall. */
    public static Vault of(Player player) {
        Vault vault = CLIENT.get(player);
        if (vault != null && player.level().getGameTime() - vault.since > TIMEOUT) {
            CLIENT.remove(player);
            return null;
        }
        return vault;
    }

    static void setClient(Player player, VaultPacket packet) {
        if (packet.active) {
            CLIENT.put(player, new Vault(new Vec3(packet.x, packet.y, packet.z), packet.yaw,
                    player.level().getGameTime()));
        } else {
            CLIENT.remove(player);
        }
    }

    private static void handleClient(VaultPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().level().getEntity(packet.entityId) instanceof Player player) {
                setClient(player, packet);
            }
        });
    }

    private static void handleServer(VaultPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                // The sender's own id, whatever the packet claimed
                PacketDistributor.sendToPlayersTrackingEntity(player, new VaultPacket(player.getId(),
                        packet.active, packet.x, packet.y, packet.z, packet.yaw));
            }
        });
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(VaultPacket::handleClient, VaultPacket::handleServer));
        }
    }
}
