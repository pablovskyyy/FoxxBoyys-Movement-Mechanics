package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Singleplayer only: slows the tick rate while the player is in the thick of it. The client follows the
 * tick rate, so movement, mobs and projectiles all slow down together.
 * Times are counted in real milliseconds, worked out from the tick rate, so pausing doesn't use them up.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public class SlowMotion {

    private static final float NORMAL_RATE = 20.0F;
    private static final float RAMP_PER_TICK = 3.0F;

    private static final double MOB_RANGE = 12.0;
    private static final double PROJECTILE_RANGE = 10.0;
    private static final double PROJECTILE_MIN_SPEED = 0.3;
    private static final double HIT_SCORE = 1.5;
    private static final double EXPLOSION_SCORE = 4.0;
    /** How much score from hits and explosions fades per real second. */
    private static final double FADE_PER_SECOND = 2.0;

    /** Score from hits and explosions, per player. */
    private static final Map<UUID, Double> HEAT = new HashMap<>();

    private static boolean active;
    private static volatile float setRate = NORMAL_RATE; // what we last set the tick rate to
    private static double timeLeft;
    private static double cooldown;
    private static double cooldownLength;

    /**
     * The speed slow motion is running the game at, 1 when it isn't. The client reads this directly,
     * which works because this is singleplayer only and both sides share one game process.
     */
    public static float speed() {
        return setRate / NORMAL_RATE;
    }

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0) {
            return;
        }
        Entity attacker = event.getSource().getEntity();
        // Falling, drowning and the like have no attacker and aren't action
        if (attacker == null || attacker == event.getEntity()) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer victim) {
            HEAT.merge(victim.getUUID(), HIT_SCORE, Double::sum);
        }
        if (attacker instanceof ServerPlayer player) {
            HEAT.merge(player.getUUID(), HIT_SCORE, Double::sum);
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        for (Entity entity : event.getAffectedEntities()) {
            if (entity instanceof ServerPlayer player) {
                HEAT.merge(player.getUUID(), EXPLOSION_SCORE, Double::sum);
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerTickRateManager ticks = server.tickRateManager();
        if (ticks.isFrozen() || ticks.isSprinting()) {
            return;
        }
        // Someone used /tick rate: leave their rate alone
        if (Math.abs(ticks.tickrate() - setRate) > 0.01F) {
            active = false;
            setRate = NORMAL_RATE;
            if (Math.abs(ticks.tickrate() - NORMAL_RATE) > 0.01F) {
                return;
            }
        }

        double millis = 1000.0 / ticks.tickrate();
        double fade = FADE_PER_SECOND * millis / 1000.0;
        HEAT.replaceAll((id, heat) -> heat - fade);
        HEAT.values().removeIf(heat -> heat <= 0);

        boolean start = false;
        boolean keep = false;
        float slowRate = NORMAL_RATE;
        double seconds = 0;
        double wait = 0;

        // Not on dedicated servers, and not once the world is opened to LAN. A slow motion that is
        // already running then ends, because no player counts towards it any more
        boolean singleplayer = server.isSingleplayer() && !server.isPublished();

        for (ServerPlayer player : singleplayer ? server.getPlayerList().getPlayers() : List.<ServerPlayer>of()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                if (!Config.SLOW_MO_ENABLED.get() || ModeServer.isOff(player)) {
                    continue;
                }
                double score = score(player);
                double threshold = Config.SLOW_MO_THRESHOLD.get();
                if (score >= threshold) {
                    start = true;
                }
                // Keep going down to half the threshold, so it doesn't flicker on and off
                if (score >= threshold / 2) {
                    keep = true;
                    slowRate = Math.min(slowRate, (float) (NORMAL_RATE * Config.SLOW_MO_SPEED.get()));
                    seconds = Math.max(seconds, Config.SLOW_MO_SECONDS.get() * 1000.0);
                    wait = Math.max(wait, Config.SLOW_MO_COOLDOWN_SECONDS.get() * 1000.0);
                }
            }
        }

        if (active) {
            timeLeft -= millis;
            if (!keep || timeLeft <= 0) {
                active = false;
                cooldown = cooldownLength;
            }
        } else if (cooldown > 0) {
            cooldown -= millis;
        } else if (start) {
            active = true;
            timeLeft = seconds;
            cooldownLength = wait;
        }

        float target = active ? slowRate : NORMAL_RATE;
        if (setRate != target) {
            setRate = setRate < target
                    ? Math.min(target, setRate + RAMP_PER_TICK)
                    : Math.max(target, setRate - RAMP_PER_TICK);
            ticks.setTickRate(setRate);
        }
    }

    private static double score(ServerPlayer player) {
        double score = HEAT.getOrDefault(player.getUUID(), 0.0);

        score += player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(MOB_RANGE),
                mob -> mob.isAlive() && mob.getTarget() == player).size();

        Vec3 middle = player.getBoundingBox().getCenter();
        score += 2 * player.level().getEntitiesOfClass(Projectile.class,
                player.getBoundingBox().inflate(PROJECTILE_RANGE),
                projectile -> {
                    Vec3 motion = projectile.getDeltaMovement();
                    return projectile.getOwner() != player
                            && motion.lengthSqr() > PROJECTILE_MIN_SPEED * PROJECTILE_MIN_SPEED
                            && motion.dot(middle.subtract(projectile.position())) > 0;
                }).size();

        return score;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        if (setRate != NORMAL_RATE) {
            event.getServer().tickRateManager().setTickRate(NORMAL_RATE);
        }
        HEAT.clear();
        active = false;
        setRate = NORMAL_RATE;
        timeLeft = 0;
        cooldown = 0;
        cooldownLength = 0;
    }
}
