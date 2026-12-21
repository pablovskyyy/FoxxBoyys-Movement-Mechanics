package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * A sliced creeper charges up briefly, then blows up in a way that only hurts mobs:
 * no block damage, and nothing happens to the player who sliced it.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public final class CreeperSlice {

    private static final int CHARGE_TICKS = 7;       // 20 ticks = 1 second
    private static final float BLAST_RADIUS = 3.0F;   // same as a normal creeper; doubled if charged

    private record Charge(UUID slicer, int ticksLeft) {}

    private static final Map<UUID, Charge> CHARGING = new HashMap<>();

    private CreeperSlice() {}

    public static void start(Creeper creeper, ServerPlayer slicer) {
        // Slicing again doesn't restart the timer
        CHARGING.putIfAbsent(creeper.getUUID(), new Charge(slicer.getUUID(), CHARGE_TICKS));
        creeper.setSwellDir(1); // swell and hiss
    }

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Creeper creeper)
                || !(creeper.level() instanceof ServerLevel level)) {
            return;
        }

        Charge charge = CHARGING.get(creeper.getUUID());
        if (charge == null) {
            return;
        }

        if (charge.ticksLeft() <= 1) {
            detonate(level, creeper);
            creeper.discard();
            return;
        }

        CHARGING.put(creeper.getUUID(), new Charge(charge.slicer(), charge.ticksLeft() - 1));
        creeper.getNavigation().stop();
        creeper.setSwellDir(1); // the creeper's own AI would otherwise calm it down
    }

    /** A creeper that was already about to blow can finish its own fuse first: swap in our blast. */
    @SubscribeEvent
    public static void onVanillaExplosion(ExplosionEvent.Start event) {
        if (event.getExplosion().getDirectSourceEntity() instanceof Creeper creeper
                && CHARGING.containsKey(creeper.getUUID())
                && event.getLevel() instanceof ServerLevel level) {
            event.setCanceled(true);
            detonate(level, creeper);
        }
    }

    /** Nothing else can kill the creeper while it charges. */
    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (CHARGING.containsKey(event.getEntity().getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            CHARGING.remove(event.getEntity().getUUID());
        }
    }

    private static void detonate(ServerLevel level, Creeper creeper) {
        // Removed first, so the explosion below isn't treated as the creeper's own
        Charge charge = CHARGING.remove(creeper.getUUID());
        if (charge == null) {
            return;
        }

        ServerPlayer slicer = level.getServer().getPlayerList().getPlayer(charge.slicer());

        ExplosionDamageCalculator mobsOnly = new ExplosionDamageCalculator() {
            @Override
            public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
                return entity instanceof Mob;
            }

            @Override
            public float getKnockbackMultiplier(Entity entity) {
                return entity instanceof Mob ? 1.0F : 0.0F;
            }
        };

        level.explode(
                creeper,
                level.damageSources().explosion(creeper, slicer), // kills count for the slicer
                mobsOnly,
                creeper.getX(), creeper.getY(), creeper.getZ(),
                creeper.isPowered() ? BLAST_RADIUS * 2 : BLAST_RADIUS,
                false,
                Level.ExplosionInteraction.NONE
        );

        // Explosions that break no blocks only get a small puff, so add the big burst
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                creeper.getX(), creeper.getY(0.5), creeper.getZ(),
                1, 0.0, 0.0, 0.0, 0.0);
    }
}
