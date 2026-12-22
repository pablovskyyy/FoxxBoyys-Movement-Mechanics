package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Who is in cover, synced both ways, and the smaller hitbox that goes with low cover. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record CoverPacket(int entityId, int kind, boolean peeking, int wall, int eyes) implements CustomPacketPayload {

    public static final int NONE = 0;
    public static final int LOW = 1;
    public static final int TALL = 2;
    private static final float LOW_HEIGHT = 0.95F;
    private static final float LOW_EYES = 0.8F;

    public static final Type<CoverPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "cover"));

    public static final StreamCodec<ByteBuf, CoverPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CoverPacket::entityId,
            ByteBufCodecs.VAR_INT, CoverPacket::kind,
            ByteBufCodecs.BOOL, CoverPacket::peeking,
            ByteBufCodecs.VAR_INT, CoverPacket::wall,
            ByteBufCodecs.VAR_INT, CoverPacket::eyes, // peek eye height, hundredths of a block
            CoverPacket::new);

    // Separate maps, because a single player game runs both sides in one program
    private static final Map<UUID, CoverPacket> SERVER = new HashMap<>();
    private static final Map<Integer, CoverPacket> CLIENT = new HashMap<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Null when not in cover. */
    public static CoverPacket of(Player player) {
        return player.level().isClientSide ? CLIENT.get(player.getId()) : SERVER.get(player.getUUID());
    }

    public Direction wallDirection() {
        return Direction.from2DDataValue(wall);
    }

    static void setClient(Player player, CoverPacket state) {
        if (state.kind == NONE) {
            CLIENT.remove(state.entityId);
        } else {
            CLIENT.put(state.entityId, state);
        }
        if (player != null) {
            player.refreshDimensions();
        }
    }

    static void clearClient() {
        CLIENT.clear();
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                    new DirectionalPayloadHandler<>(CoverPacket::handleClient, CoverPacket::handleServer));
        }
    }

    private static void handleServer(CoverPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                boolean realistic;
                try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                    realistic = Config.mode() == MovementMode.REALISTIC;
                }
                CoverPacket state = new CoverPacket(player.getId(),
                        realistic ? Math.max(NONE, Math.min(TALL, packet.kind)) : NONE,
                        packet.peeking, packet.wall, Math.max(80, Math.min(165, packet.eyes)));
                if (state.kind == NONE) {
                    SERVER.remove(player.getUUID());
                } else {
                    SERVER.put(player.getUUID(), state);
                }
                player.refreshDimensions();
                PacketDistributor.sendToPlayersTrackingEntity(player, state);
            }
        });
    }

    private static void handleClient(CoverPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> setClient(
                context.player().level().getEntity(packet.entityId) instanceof Player p ? p : null, packet));
    }

    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        // getGameProfile is null while the player is still being constructed
        if (event.getEntity() instanceof Player player && player.getGameProfile() != null) {
            CoverPacket state = of(player);
            if (state != null && state.kind == LOW) {
                // Peeking only rises far enough to see over this particular wall
                float eyes = state.peeking ? state.eyes / 100.0F : LOW_EYES;
                float height = state.peeking ? Math.min(1.8F, eyes + 0.15F) : LOW_HEIGHT;
                event.setNewSize(EntityDimensions.fixed(0.6F, height).withEyeHeight(eyes));
            }
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            CoverPacket state = SERVER.get(target.getUUID());
            PacketDistributor.sendToPlayer(viewer, state == null
                    ? new CoverPacket(target.getId(), NONE, false, 0, 0)
                    : new CoverPacket(target.getId(), state.kind, state.peeking, state.wall, state.eyes));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }
}
