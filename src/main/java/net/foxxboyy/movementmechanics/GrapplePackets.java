package net.foxxboyy.movementmechanics;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class GrapplePackets {

    private GrapplePackets() {}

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

                if (sender.serverLevel().getEntity(pkt.targetEntityId) instanceof ServerPlayer target
                        && (target == sender || ACTIVE_ROPES.containsKey(target.getUUID()))) {
                    clearRope(sender);

                    PacketDistributor.sendToPlayer(sender, released(sender.getId()));
                    return;
                }

                GrappleRopePacket rope = new GrappleRopePacket(sender.getId(), true,
                        pkt.targetEntityId, pkt.anchorX, pkt.anchorY, pkt.anchorZ);
                ACTIVE_ROPES.put(sender.getUUID(), rope);
                wear(sender);
                for (ServerPlayer player : sender.serverLevel().players()) {
                    if (player != sender) {
                        PacketDistributor.sendToPlayer(player, rope);
                    }
                }
            });
        }

        /** Each shot costs the katana one durability. A bare-handed rope costs nothing. */
        private static void wear(ServerPlayer player) {
            if (GrappleSwordSwap.isSliceSword(player.getMainHandItem())) {
                GrappleSwordSwap.restore(player);
            }
            if (player.getMainHandItem().getItem() instanceof ModItems.GrappleItem) {
                player.getMainHandItem().hurtAndBreak(1, player, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            } else if (player.getOffhandItem().getItem() instanceof ModItems.GrappleItem) {
                player.getOffhandItem().hurtAndBreak(1, player, net.minecraft.world.entity.EquipmentSlot.OFFHAND);
            }
        }

        private static GrappleRopePacket released(int playerId) {
            return new GrappleRopePacket(playerId, false, -1, 0, 0, 0);
        }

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

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public record GrappleSlicePacket(int entityId, double clientSpeed) implements CustomPacketPayload {
        public static final Type<GrappleSlicePacket> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "grapple_slice"));

        public static final StreamCodec<FriendlyByteBuf, GrappleSlicePacket> STREAM_CODEC =
                StreamCodec.of(
                        (buf, pkt) -> {
                            buf.writeVarInt(pkt.entityId);
                            buf.writeDouble(pkt.clientSpeed);
                        },
                        buf -> new GrappleSlicePacket(buf.readVarInt(), buf.readDouble())
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            PayloadRegistrar registrar = event.registrar("1");
            registrar.playToServer(TYPE, STREAM_CODEC, GrappleSlicePacket::handle);
            registrar.playToServer(GrappleSwapPacket.TYPE, GrappleSwapPacket.STREAM_CODEC, GrappleSwapPacket::handle);
        }

        public static void send(int entityId, double clientSpeed) {
            GrappleSlicePacket payload = new GrappleSlicePacket(entityId, clientSpeed);
            try {
                PacketDistributor.sendToServer(payload);
            } catch (Throwable ignored) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.getConnection() != null) {
                    mc.getConnection().send(payload);
                }
            }
        }

        // When each player last sliced each target, in game time
        private static final Map<Entity, Map<UUID, Long>> SLICED = new java.util.WeakHashMap<>();

        public static void handle(GrappleSlicePacket pkt, IPayloadContext ctx) {
            ctx.enqueueWork(() -> {
                if (!(ctx.player() instanceof ServerPlayer player)) {
                    return;
                }

                try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                    ServerLevel level = player.serverLevel();
                    Entity target = level.getEntity(pkt.entityId);
                    if (target == null || !target.isAlive() || target == player
                            || GrappleStyle.current() != GrappleStyle.KATANA) {
                        return;
                    }
                    if (!(target instanceof Mob || target instanceof Animal || target instanceof Player)) {
                        return;
                    }
                    if (target instanceof Player targetPlayer) {
                        boolean allowPlayers = !Config.SPEC.isLoaded() || Config.GRAPPLE_PLAYER_ENABLED.get();
                        if (!allowPlayers || targetPlayer.isCreative() || targetPlayer.isSpectator()
                                || !level.getServer().isPvpAllowed()) {
                            return;
                        }
                    }

                    if (player.distanceTo(target) > 3.25) {
                        return;
                    }

                    double speed = Math.max(player.getDeltaMovement().length(), Math.max(0.0, pkt.clientSpeed));
                    double minSpeed = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_MIN_SPEED.get() : 0.35;
                    if (speed < minSpeed) {
                        return;
                    }

                    ItemStack held = player.getMainHandItem();
                    boolean holdingSword = GrappleSwordSwap.isSliceSword(held);
                    boolean spiderKatana = Config.mode() == MovementMode.SPIDERMAN && held.is(ModItems.ATTACK_KATANA);
                    if (!holdingSword && !spiderKatana && !(held.getItem() instanceof ModItems.GrappleItem)) {
                        return;
                    }

                    if (Config.SPEC.isLoaded()) {
                        long now = level.getGameTime();
                        Long last = SLICED.computeIfAbsent(target, t -> new java.util.HashMap<>()).get(player.getUUID());
                        // Two ticks of slack, so uneven lag doesn't refuse a slice the client allowed
                        long wait = Math.round(Config.GRAPPLE_SLICE_COOLDOWN_SECONDS.get() * 20.0) - 2;
                        if (last != null && now - last < wait) {
                            return;
                        }
                        SLICED.get(target).put(player.getUUID(), now);
                    }

                    double baseDamage = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_BASE_DAMAGE.get() : 10.0;
                    double perSpeed = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_DAMAGE_PER_SPEED.get() : 14.0;
                    double maxDamage = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_MAX_DAMAGE.get() : 60.0;

                    int sharpness = GrappleSwordSwap.sharpnessForSpeed(speed, minSpeed);
                    float sharpnessBonus = 0.5F * sharpness + 0.5F;
                    float damage = (float) Math.min(maxDamage, baseDamage + speed * perSpeed) + sharpnessBonus;

                    if (target instanceof Creeper creeper) {
                        CreeperSlice.start(creeper, player);
                    } else {
                        target.hurt(player.damageSources().playerAttack(player), damage);
                    }

                    level.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 1.15F);

                    Vec3 look = player.getLookAngle().normalize();
                    double sliceX = target.getX() + look.x * 0.6;
                    double sliceY = target.getY() + target.getBbHeight() * 0.55;
                    double sliceZ = target.getZ() + look.z * 0.6;

                    level.sendParticles(ParticleTypes.SWEEP_ATTACK, sliceX, sliceY, sliceZ, 1, 0.0, 0.0, 0.0, 0.0);
                    level.sendParticles(ParticleTypes.CRIT, sliceX, sliceY, sliceZ, 12, 0.35, 0.35, 0.35, 0.25);
                    if (sharpness >= 3) {
                        level.sendParticles(ParticleTypes.ENCHANTED_HIT, sliceX, sliceY, sliceZ, 8, 0.3, 0.3, 0.3, 0.2);
                    }

                    if (holdingSword) {
                        GrappleSwordSwap.restore(player);
                    }

                    player.fallDistance = 0;
                }
            });
        }
    }

    public record GrappleSwapPacket(boolean toSword, double clientSpeed) implements CustomPacketPayload {
        public static final Type<GrappleSwapPacket> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "grapple_swap"));

        public static final StreamCodec<FriendlyByteBuf, GrappleSwapPacket> STREAM_CODEC =
                StreamCodec.of(
                        (buf, pkt) -> {
                            buf.writeBoolean(pkt.toSword);
                            buf.writeDouble(pkt.clientSpeed);
                        },
                        buf -> new GrappleSwapPacket(buf.readBoolean(), buf.readDouble())
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void send(boolean toSword, double clientSpeed) {
            GrappleSwapPacket payload = new GrappleSwapPacket(toSword, clientSpeed);
            try {
                PacketDistributor.sendToServer(payload);
            } catch (Throwable ignored) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.getConnection() != null) {
                    mc.getConnection().send(payload);
                }
            }
        }

        public static void handle(GrappleSwapPacket pkt, IPayloadContext ctx) {
            ctx.enqueueWork(() -> {
                if (!(ctx.player() instanceof ServerPlayer player)) {
                    return;
                }

                try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                    if (pkt.toSword) {
                        if (GrappleStyle.current() != GrappleStyle.KATANA) {
                            return;
                        }
                        if (GrappleSwordSwap.isSliceSword(player.getMainHandItem())) {
                            return;
                        }

                        double speed = Math.max(player.getDeltaMovement().length(), Math.max(0.0, pkt.clientSpeed));
                        double minSpeed = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_MIN_SPEED.get() : 0.35;
                        if (speed < minSpeed) {
                            return;
                        }

                        GrappleSwordSwap.apply(player, GrappleSwordSwap.sharpnessForSpeed(speed, minSpeed));
                    } else {
                        GrappleSwordSwap.restore(player);
                    }
                }
            });
        }
    }
}
