package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import io.netty.buffer.ByteBuf;

import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class MovementPackets {

    private MovementPackets() {}

    @EventBusSubscriber(
            modid = "foxxboyysmovementmechanics",
            bus = EventBusSubscriber.Bus.MOD
    )
    public record SlidePacket(boolean start) implements CustomPacketPayload {
        public static final Type<SlidePacket> TYPE =
                new Type<>(
                        ResourceLocation.fromNamespaceAndPath(
                                "foxxboyysmovementmechanics",
                                "slide"
                        )
                );

        public static final StreamCodec<ByteBuf, SlidePacket> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.BOOL, SlidePacket::start,
                        SlidePacket::new
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public record TacklePacket(int entityId, double speed) implements CustomPacketPayload {
            public static final Type<TacklePacket> TYPE =
                    new Type<>(
                            ResourceLocation.fromNamespaceAndPath(
                                    "foxxboyysmovementmechanics",
                                    "slide_tackle"
                            )
                    );

            public static final StreamCodec<FriendlyByteBuf, TacklePacket> STREAM_CODEC =
                    StreamCodec.of(
                            (buf, pkt) -> {
                                buf.writeVarInt(pkt.entityId);
                                buf.writeDouble(pkt.speed);
                            },
                            buf -> new TacklePacket(buf.readVarInt(), buf.readDouble())
                    );

            @Override
            public Type<? extends CustomPacketPayload> type() {
                return TYPE;
            }

            public static void send(int entityId, double speed) {
                PacketDistributor.sendToServer(new TacklePacket(entityId, speed));
            }

            private static void handle(TacklePacket packet, IPayloadContext context) {
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        SlideMechanic.handleSlideTackle(player, packet.entityId, packet.speed);
                    }
                });
            }
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            var registrar = event.registrar("1");

            registrar.playToServer(
                    TYPE,
                    STREAM_CODEC,
                    SlidePacket::handle
            );

            registrar.playToClient(
                    SlideStatePacket.TYPE,
                    SlideStatePacket.STREAM_CODEC,
                    SlideStatePacket::handle
            );

            registrar.playToServer(
                    TacklePacket.TYPE,
                    TacklePacket.STREAM_CODEC,
                    TacklePacket::handle
            );

            registrar.playToServer(
                    MoveStatePacket.TYPE,
                    MoveStatePacket.STREAM_CODEC,
                    MoveStatePacket::handle
            );
        }

        private static void handle(SlidePacket packet, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    if (packet.start()) {
                        SlideMechanic.startSlide(player);
                    } else {
                        SlideMechanic.stopSlide(player);
                    }
                    SlideStatePacket.broadcast(player, packet.start());
                }
            });
        }

        public static void send(boolean start) {
            PacketDistributor.sendToServer(new SlidePacket(start));
        }
    }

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

        /** Game time each player last let go of a wall. */
        private static final Map<UUID, Long> LEFT_WALL = new HashMap<>();
        private static final int LANDING_WINDOW_TICKS = 5;

        /** Whether the player is wall running or grabbing, or only just stopped. */
        static boolean onWall(ServerPlayer player) {
            WallRunPacket state = SERVER_STATES.get(player.getUUID());
            if (state != null && state.side != 0) {
                return true;
            }
            Long left = LEFT_WALL.get(player.getUUID());
            long since = left == null ? -1 : player.level().getGameTime() - left;
            return since >= 0 && since <= LANDING_WINDOW_TICKS;
        }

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
                    WallRunPacket before = SERVER_STATES.put(player.getUUID(), state);
                    if (before != null && before.side != 0 && state.side == 0) {
                        LEFT_WALL.put(player.getUUID(), player.level().getGameTime());
                    }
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

                PacketDistributor.sendToPlayer(viewer, new WallRunPacket(target.getId(),
                        state == null ? 0 : state.side, state != null && state.enabled));
            }
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            SERVER_STATES.remove(event.getEntity().getUUID());
            LEFT_WALL.remove(event.getEntity().getUUID());
        }
    }

    public record MoveStatePacket(boolean prone, boolean enabled, boolean resetFall) implements CustomPacketPayload {
        public static final Type<MoveStatePacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "move_state"));

        public static final StreamCodec<ByteBuf, MoveStatePacket> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, MoveStatePacket::prone,
                ByteBufCodecs.BOOL, MoveStatePacket::enabled,
                ByteBufCodecs.BOOL, MoveStatePacket::resetFall,
                MoveStatePacket::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        static void handle(MoveStatePacket packet, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    ModeServer.update(player, packet);
                }
            });
        }
    }

    public record VaultPacket(int entityId, int state, double x, double y, double z, float yaw)
            implements CustomPacketPayload {
        private static final int TIMEOUT = 60;

        public static final Type<VaultPacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "vault"));

        public static final StreamCodec<ByteBuf, VaultPacket> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VaultPacket::entityId,
                ByteBufCodecs.VAR_INT, VaultPacket::state,
                ByteBufCodecs.DOUBLE, VaultPacket::x,
                ByteBufCodecs.DOUBLE, VaultPacket::y,
                ByteBufCodecs.DOUBLE, VaultPacket::z,
                ByteBufCodecs.FLOAT, VaultPacket::yaw,
                VaultPacket::new);

        public record Vault(Vec3 edge, float yaw, long since, boolean climb) {}

        /** States: over, an ordinary vault, and one that ends a pickaxe climb standing. */
        static final int OVER = 0;
        static final int VAULT = 1;
        static final int CLIMB = 2;

        private static final Map<Player, Vault> CLIENT = new WeakHashMap<>();

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static Vault of(Player player) {
            Vault vault = CLIENT.get(player);
            if (vault != null && player.level().getGameTime() - vault.since > TIMEOUT) {
                CLIENT.remove(player);
                return null;
            }
            return vault;
        }

        static void setClient(Player player, VaultPacket packet) {
            if (packet.state != OVER) {
                CLIENT.put(player, new Vault(new Vec3(packet.x, packet.y, packet.z), packet.yaw,
                        player.level().getGameTime(), packet.state == CLIMB));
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
                    PacketDistributor.sendToPlayersTrackingEntity(player, new VaultPacket(player.getId(),
                            packet.state, packet.x, packet.y, packet.z, packet.yaw));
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
                ByteBufCodecs.VAR_INT, CoverPacket::eyes,
                CoverPacket::new);

        private static final Map<UUID, CoverPacket> SERVER = new HashMap<>();
        private static final Map<Integer, CoverPacket> CLIENT = new HashMap<>();

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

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
                        realistic = Config.mode().realisticMoves();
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
            if (event.getEntity() instanceof Player player && player.getGameProfile() != null) {
                CoverPacket state = of(player);
                if (state != null && state.kind == LOW) {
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
}
