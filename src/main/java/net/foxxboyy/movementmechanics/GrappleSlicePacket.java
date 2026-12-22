package net.foxxboyy.movementmechanics;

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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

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

                // The player should be holding either the slice sword (normal case, swapped in
                // as soon as slicing became available) or still the grapple (swap hadn't landed yet).
                ItemStack held = player.getMainHandItem();
                boolean holdingSword = GrappleSwordSwap.isSliceSword(held);
                if (!holdingSword && !(held.getItem() instanceof GrappleItem)) {
                    return;
                }

                double baseDamage = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_BASE_DAMAGE.get() : 10.0;
                double perSpeed = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_DAMAGE_PER_SPEED.get() : 14.0;
                double maxDamage = Config.SPEC.isLoaded() ? Config.GRAPPLE_SLICE_MAX_DAMAGE.get() : 60.0;

                int sharpness = GrappleSwordSwap.sharpnessForSpeed(speed, minSpeed);
                float sharpnessBonus = 0.5F * sharpness + 0.5F;
                float damage = (float) Math.min(maxDamage, baseDamage + speed * perSpeed) + sharpnessBonus;

                // Creepers don't take the hit: it primes them instead
                if (target instanceof Creeper creeper) {
                    CreeperSlice.start(creeper, player);
                } else {
                    target.hurt(player.damageSources().playerAttack(player), damage);
                }

                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 1.15F);

                // Slicing particles along the look vector toward the target
                Vec3 look = player.getLookAngle().normalize();
                double sliceX = target.getX() + look.x * 0.6;
                double sliceY = target.getY() + target.getBbHeight() * 0.55;
                double sliceZ = target.getZ() + look.z * 0.6;

                level.sendParticles(ParticleTypes.SWEEP_ATTACK, sliceX, sliceY, sliceZ, 1, 0.0, 0.0, 0.0, 0.0);
                level.sendParticles(ParticleTypes.CRIT, sliceX, sliceY, sliceZ, 12, 0.35, 0.35, 0.35, 0.25);
                if (sharpness >= 3) {
                    level.sendParticles(ParticleTypes.ENCHANTED_HIT, sliceX, sliceY, sliceZ, 8, 0.3, 0.3, 0.3, 0.2);
                }

                // Attacked with the sword -> back to the grappling hook
                if (holdingSword) {
                    GrappleSwordSwap.restore(player);
                }

                player.fallDistance = 0;
            }
        });
    }
}