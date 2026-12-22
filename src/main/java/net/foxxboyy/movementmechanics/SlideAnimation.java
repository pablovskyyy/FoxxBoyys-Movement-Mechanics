package net.foxxboyy.movementmechanics;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Whole-body lean while sliding. The limb pose is in mixin/HumanoidModelMixin. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class SlideAnimation {
    private static final float LEAN_DEGREES = 30.0F;

    private static final float HIP_HEIGHT = 0.7F;
    private static final float DROP = 0.55F; // how far the body sinks towards the ground

    private static final Set<Integer> REMOTE_SLIDING = new HashSet<>();

    static void setRemote(int entityId, boolean sliding) {
        if (sliding) {
            REMOTE_SLIDING.add(entityId);
        } else {
            REMOTE_SLIDING.remove(entityId);
        }
    }

    public static boolean isSliding(Player player) {
        return player == Minecraft.getInstance().player
                ? SlideClient.isSliding()
                : REMOTE_SLIDING.contains(player.getId());
    }

    private static final float IN_SECONDS = 0.25F;
    private static final float OUT_SECONDS = 0.2F;

    private static final class State {
        float progress;      // 0 = standing, 1 = fully in the slide
        long lastUpdate = System.currentTimeMillis();
        long lastSliding;
        float wallProgress;
        int wallSide;        // -1 wall on the left, 1 on the right
        float runProgress;
        float backProgress;  // 0 to 1: walking backward
        float swingProgress;
        float swayForward;   // smoothed speed relative to the body, blocks per tick
        float swayRight;
        float pitch;         // radians, + leans forward
        float pitchRate;     // radians per second
        float flipFrom;
        float flipTime = -1.0F; // -1 = not flipping
        boolean wasOnRope;
        float airTime;           // seconds spent off the ground
        float dive;              // 0 to 1: forward dive while sliding in the air
        float rollTime = -1.0F;  // -1 = not rolling
        float rollFrom;          // body angle (degrees) when the roll started
        float rollDropFrom;      // how far the body was sunk when the roll started
        float fall;              // 0 to 1: falling pose, stronger the faster you fall
        float jump;              // 0 to 1: jumping pose
        boolean jumping;         // took off and still rising
        boolean wasGrounded;
        boolean wasOnWall;
        float landSeconds;       // how long this landing lasts
        float airPeak;           // fastest fall of the current airtime, for deaths
        float impactSpeed;       // how fast the last landing was, and when
        long impactAt;
        boolean deathChecked;
        boolean flop;            // died from or during a fall
        float hang;              // 0 to 1: going limp while still in the air
        float flopTime = -1.0F;  // -1 = not on the ground yet
        float flopDirection = 1.0F; // 1 = onto the front, -1 = onto the back
        float prone;             // 0 = up, 1 = lying flat
        long lastProne;
        float fallPeak;          // fastest fall since leaving the ground, blocks per tick
        float landTime = -1.0F;  // -1 = not landing
        float landStrength;      // 0 to 1, from how hard you hit
    }

    private static final Map<Integer, State> STATES = new HashMap<>();

    private static State update(Player player) {
        State state = STATES.computeIfAbsent(player.getId(), id -> new State());
        long now = System.currentTimeMillis();
        float seconds = (now - state.lastUpdate) / 1000.0F;
        state.lastUpdate = now;
        state.airTime = player.onGround() ? 0.0F : state.airTime + seconds;
        boolean sliding = isSliding(player);
        if (sliding) {
            state.lastSliding = now;
        }
        // The slide pose only builds up on the ground. A very short hop off it (a step) keeps the pose as it is
        if (sliding && player.onGround()) {
            state.progress = Math.min(1.0F, state.progress + seconds / IN_SECONDS);
        } else if (!sliding || state.airTime > DIVE_DELAY) {
            state.progress = Math.max(0.0F, state.progress - seconds / OUT_SECONDS);
        }
        updateProne(player, state, seconds, now);
        int side = currentWallSide(player);
        if (side != 0) {
            state.wallSide = side;
            state.wallProgress = Math.min(1.0F, state.wallProgress + seconds / IN_SECONDS);
        } else {
            state.wallProgress = Math.max(0.0F, state.wallProgress - seconds / OUT_SECONDS);
        }
        boolean running = side == 0 && !isSliding(player) && mechanicsEnabled(player)
                && player.onGround() && !player.isPassenger() && !player.isCrouching()
                && !player.isInWater() && !player.isFallFlying()
                && player.getPose() != Pose.SWIMMING;
        state.runProgress = Mth.clamp(
                state.runProgress + (running ? seconds : -seconds) / RUN_BLEND_SECONDS, 0.0F, 1.0F);
        boolean hooked = player == Minecraft.getInstance().player
                ? GrappleClient.isHooked()
                : GrappleClient.isRemotePlayerHooked(player.getId());
        boolean onRope = hooked && !player.onGround() && !isSliding(player) && side == 0;
        state.swingProgress = Mth.clamp(
                state.swingProgress + (onRope ? seconds : -seconds) / IN_SECONDS, 0.0F, 1.0F);

        float yaw = player.yBodyRot * Mth.DEG_TO_RAD;
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        float forward = (float) (dx * -Mth.sin(yaw) + dz * Mth.cos(yaw));
        float right = (float) (dx * -Mth.cos(yaw) + dz * -Mth.sin(yaw));
        float follow = 1.0F - (float) Math.exp(-SWAY_SMOOTHING * seconds);
        state.swayForward = Mth.lerp(follow, state.swayForward, forward);
        state.swayRight = Mth.lerp(follow, state.swayRight, right);
        boolean backward = side == 0 && !isSliding(player) && mechanicsEnabled(player)
                && player.onGround() && player.isAlive() && !player.isPassenger()
                && !player.isCrouching() && !player.isInWater() && player.getPose() != Pose.SWIMMING
                && forward < BACK_MIN_SPEED && -forward > Math.abs(right) * 0.6F; // not mostly sideways
        state.backProgress = approach(state.backProgress, backward ? 1.0F : 0.0F, 12.0F, seconds);
        updatePitch(player, state, seconds, hooked, onRope);
        updateDive(player, state, seconds, hooked || side != 0);
        updateFall(player, state, seconds, hooked, side != 0);
        updateDeath(player, state, seconds, now);
        return state;
    }

    // ---------------------------------------------------------------- prone

    private static final float PRONE_SECONDS = 0.3F;

    private static void updateProne(Player player, State state, float seconds, long now) {
        // Other players: lying in the swim pose on dry land without having just slid
        boolean lying = player == Minecraft.getInstance().player
                ? ModeMovement.isProne()
                : player.getPose() == Pose.SWIMMING && !player.isInWater() && !isSliding(player)
                        && now - state.lastSliding > 300L;
        if (lying) {
            state.lastProne = now;
        }
        state.prone = Mth.clamp(state.prone + (lying ? seconds : -seconds) / PRONE_SECONDS, 0.0F, 1.0F);
    }

    /** 0 to 1. */
    public static float proneBlend(Player player) {
        return smooth(update(player).prone);
    }

    // ---------------------------------------------------------------- air dive and somersault

    private static final float DIVE_LEAN_DEGREES = 55.0F;
    private static final float DIVE_DELAY = 0.05F;    // airtime before diving (about one tick)
    private static final float DIVE_IN_SECONDS = 0.1F;
    private static final float ROLL_SECONDS = 0.5F;
    private static final float ROLL_MIN_DIVE = 0.35F; // how far into the dive you must be to roll on landing
    private static final float ROLL_LIFT = 0.65F;     // raises the pivot so the head doesn't go through the floor

    private static void updateDive(Player player, State state, float seconds, boolean interrupted) {
        // Not drawn for a while (such as in first person): don't play anything stale
        if (seconds > 0.25F) {
            state.dive = 0.0F;
            state.rollTime = -1.0F;
            return;
        }
        if (interrupted || player.isInWater() || player.isPassenger() || player.isFallFlying()) {
            state.dive = 0.0F;
            state.rollTime = -1.0F;
            return;
        }
        boolean sliding = isSliding(player);

        // Landed while still sliding: somersault, starting from the current dive angle
        if (state.rollTime < 0.0F && sliding && player.onGround() && state.dive >= ROLL_MIN_DIVE) {
            state.rollFrom = leanDegrees(state, blendOf(state, true));
            state.rollDropFrom = DROP * blendOf(state, true) * (1.0F - smooth(state.dive));
            state.rollTime = 0.0F;
            state.dive = 0.0F;
        }

        if (state.rollTime >= 0.0F) {
            state.rollTime += seconds / ROLL_SECONDS;
            if (state.rollTime >= 1.0F) {
                state.rollTime = -1.0F;
            }
            return;
        }

        float change = sliding && state.airTime > DIVE_DELAY ? seconds / DIVE_IN_SECONDS : -seconds / OUT_SECONDS;
        state.dive = Mth.clamp(state.dive + change, 0.0F, 1.0F);
    }

    private static float smooth(float t) {
        return t * t * (3.0F - 2.0F * t);
    }

    /** Body angle outside a roll: leaning back in a slide, forward in a dive. */
    private static float leanDegrees(State state, float blend) {
        return Mth.lerp(smooth(state.dive), -LEAN_DEGREES * blend, DIVE_LEAN_DEGREES);
    }

    public static float diveBlend(Player player) {
        return smooth(update(player).dive);
    }

    /** 0 to 1: how tightly to curl up during the somersault. */
    public static float rollTuck(Player player) {
        float t = update(player).rollTime;
        if (t < 0.0F) {
            return 0.0F;
        }
        return Mth.clamp(Math.min(t * 6.0F, (1.0F - t) * 4.0F), 0.0F, 1.0F);
    }

    // ---------------------------------------------------------------- jumping, falling and landing

    // Speeds are in blocks per tick
    private static final float JUMP_MIN_SPEED = 0.2F;   // upward speed that counts as taking off
    private static final float JUMP_FULL_SPEED = 0.4F;  // the jump pose eases out as you slow down towards the top
    private static final float FALL_MIN_SPEED = 0.35F;  // the falling pose starts above this
    private static final float LAND_MIN_SPEED = 0.3F;   // softer landings have no animation
    private static final float FULL_FALL_SPEED = 1.5F;  // falling and landing poses are at their strongest here
    private static final float LAND_MIN_SECONDS = 0.25F;
    private static final float LAND_MAX_SECONDS = 0.55F;
    private static final float LAND_LEG_ANGLE = 0.9F;   // radians, how far the legs split on the hardest landing

    private static float fallAmount(float speed, float from) {
        return Mth.clamp((speed - from) / (FULL_FALL_SPEED - from), 0.0F, 1.0F);
    }

    private static float approach(float value, float target, float rate, float seconds) {
        return Mth.lerp(1.0F - (float) Math.exp(-rate * seconds), value, target);
    }

    private static void updateFall(Player player, State state, float seconds, boolean hooked, boolean onWall) {
        boolean onGround = player.onGround();
        boolean tookOff = state.wasGrounded || state.wasOnWall;
        state.wasGrounded = onGround;
        state.wasOnWall = onWall;

        boolean busy = hooked || onWall || seconds > 0.25F || !mechanicsEnabled(player)
                || isSliding(player) || player.getPose() == Pose.SWIMMING || state.rollTime >= 0.0F || state.flipTime >= 0.0F
                || player.isInWater() || player.isPassenger() || player.isFallFlying()
                || player.onClimbable() || player.getAbilities().flying;
        if (busy) {
            state.fall = 0.0F;
            state.jump = 0.0F;
            state.jumping = false;
            state.fallPeak = 0.0F;
            state.landTime = -1.0F;
            return;
        }
        float up = (float) (player.getY() - player.yo);

        if (onGround) {
            float hard = fallAmount(state.fallPeak, LAND_MIN_SPEED);
            if (hard > 0.0F) {
                state.landStrength = hard;
                state.landSeconds = Mth.lerp(hard, LAND_MIN_SECONDS, LAND_MAX_SECONDS);
                state.landTime = 0.0F;
            }
            state.fallPeak = 0.0F;
            state.jumping = false;
        } else {
            state.fallPeak = Math.max(state.fallPeak, -up);
            state.landTime = -1.0F; // jumped again
            if (tookOff && up > JUMP_MIN_SPEED) {
                state.jumping = true;
            } else if (up <= 0.0F) {
                state.jumping = false;
            }
        }

        float jumpTarget = state.jumping ? Mth.clamp(up / JUMP_FULL_SPEED, 0.0F, 1.0F) : 0.0F;
        state.jump = approach(state.jump, jumpTarget, 16.0F, seconds);
        float fallTarget = onGround ? 0.0F : fallAmount(-up, FALL_MIN_SPEED);
        state.fall = approach(state.fall, fallTarget, onGround ? 20.0F : 6.0F, seconds);

        if (state.landTime >= 0.0F) {
            state.landTime += seconds / state.landSeconds;
            if (state.landTime >= 1.0F) {
                state.landTime = -1.0F;
            }
        }
    }

    public static float jumpBlend(Player player) {
        return update(player).jump;
    }

    public static float fallBlend(Player player) {
        return update(player).fall;
    }

    /** 0 to 1: how deep into the landing pose. Hits fast, recovers slowly. */
    public static float landBlend(Player player) {
        State state = update(player);
        float t = state.landTime;
        if (t < 0.0F) {
            return 0.0F;
        }
        float shape = t < 0.2F ? t / 0.2F : smooth(1.0F - (t - 0.2F) / 0.8F);
        return shape * state.landStrength;
    }

    public static float landLegAngle() {
        return LAND_LEG_ANGLE;
    }

    // ---------------------------------------------------------------- death from a fall

    private static final float FLOP_MIN_SPEED = 0.6F;  // blocks per tick; about where fall damage starts
    private static final long FLOP_WINDOW_MS = 1000L;  // the death message can arrive after the landing
    private static final float FLOP_SECONDS = 0.45F;
    private static final float HANG_DEGREES = 35.0F;
    private static final float LYING_HEIGHT = 0.15F;

    private static void updateDeath(Player player, State state, float seconds, long now) {
        boolean onGround = player.onGround();
        if (!player.isDeadOrDying()) {
            state.deathChecked = false;
            state.flop = false;
            state.hang = 0.0F;
            state.flopTime = -1.0F;
            if (seconds > 0.25F || player.isInWater() || player.isFallFlying() || player.onClimbable()) {
                state.airPeak = 0.0F;
            } else if (!onGround) {
                state.airPeak = Math.max(state.airPeak, (float) (player.yo - player.getY()));
            } else {
                if (state.airPeak > FLOP_MIN_SPEED) {
                    state.impactSpeed = state.airPeak;
                    state.impactAt = now;
                }
                state.airPeak = 0.0F;
            }
            return;
        }
        if (!state.deathChecked) {
            state.deathChecked = true;
            state.flop = state.airPeak > FLOP_MIN_SPEED
                    || (state.impactSpeed > FLOP_MIN_SPEED && now - state.impactAt < FLOP_WINDOW_MS);
            state.flopDirection = state.swayForward < -0.05F ? -1.0F : 1.0F;
            state.impactAt = 0L;
            state.airPeak = 0.0F;
        }
        if (!state.flop) {
            return;
        }
        if (!onGround && state.flopTime < 0.0F) {
            state.hang = Math.min(1.0F, state.hang + seconds / 0.3F);
        } else {
            state.flopTime = Math.min(1.0F, Math.max(0.0F, state.flopTime) + seconds / FLOP_SECONDS);
        }
    }

    public static boolean isFlopping(Player player) {
        return update(player).flop;
    }

    /** 0 to 1: how far the body has gone over. */
    private static float flopProgress(State state) {
        float t = Mth.clamp(state.flopTime / 0.6F, 0.0F, 1.0F);
        return t * t; // speeds up like a real fall
    }

    /** 0 to 1 and back: the small bounce after hitting the ground. */
    public static float flopBounce(Player player) {
        return bounce(update(player));
    }

    private static float bounce(State state) {
        return state.flopTime <= 0.6F ? 0.0F : Mth.sin((state.flopTime - 0.6F) / 0.4F * Mth.PI);
    }

    /** 1 = lying on the front, -1 = on the back. */
    public static float flopDirection(Player player) {
        return update(player).flopDirection;
    }

    /** How limp the limbs are: partly while still in the air, fully once down. */
    public static float flopLimp(Player player) {
        State state = update(player);
        return Math.max(state.hang * 0.5F, flopProgress(state));
    }

    // ---------------------------------------------------------------- grapple and katana

    private static final float SWAY_SMOOTHING = 8.0F; // higher = legs react faster

    private static final float FLIP_SECONDS = 0.6F;
    private static final float FLIP_MIN_RATE = 0.8F;  // how fast you must be rotating backwards
    private static final float MAX_PITCH = 2.8F;

    private static void updatePitch(Player player, State state, float seconds, boolean hooked, boolean onRope) {
        if (seconds <= 0.0F) {
            return;
        }
        // Not drawn for a while (such as in first person): don't play anything stale
        if (seconds > 0.25F) {
            state.pitch = 0.0F;
            state.pitchRate = 0.0F;
            state.flipTime = -1.0F;
            state.wasOnRope = false;
        }
        if (state.wasOnRope && !hooked && !player.onGround() && state.pitchRate < -FLIP_MIN_RATE) {
            state.flipFrom = state.pitch;
            state.flipTime = 0.0F;
        }
        state.wasOnRope = onRope;

        if (state.flipTime >= 0.0F) {
            state.flipTime += seconds / FLIP_SECONDS;
            boolean cancelled = hooked || player.onGround() || player.isInWater() || isSliding(player);
            if (cancelled || state.flipTime >= 1.0F) {
                state.pitch = cancelled ? Mth.wrapDegrees(flipPitch(state) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD : 0.0F;
                state.flipTime = -1.0F;
                state.pitchRate = 0.0F;
            }
            return;
        }

        float target = 0.0F;
        Vec3 end = onRope ? GrappleClient.ropeEnd(player, 1.0F) : null;
        if (end != null) {
            Vec3 rope = end.subtract(player.position().add(0.0, HIP_HEIGHT, 0.0));
            float yaw = player.yBodyRot * Mth.DEG_TO_RAD;
            double forward = rope.x * -Mth.sin(yaw) + rope.z * Mth.cos(yaw);
            target = Mth.clamp((float) Mth.atan2(forward, rope.y), -MAX_PITCH, MAX_PITCH);
        }
        float before = state.pitch;
        state.pitch = Mth.lerp(1.0F - (float) Math.exp(-10.0F * seconds), before, target);
        if (onRope) {
            float rate = (state.pitch - before) / seconds;
            state.pitchRate = Mth.lerp(1.0F - (float) Math.exp(-12.0F * seconds), state.pitchRate, rate);
        }
    }

    private static float flipPitch(State state) {
        float t = Mth.clamp(state.flipTime, 0.0F, 1.0F);
        t = t * t * (3.0F - 2.0F * t);
        return Mth.lerp(t, state.flipFrom, -Mth.TWO_PI); // backwards, ending upright
    }

    /** 0 to 1: how tightly to hold the flip pose. */
    public static float flipTuck(Player player) {
        State state = update(player);
        if (state.flipTime < 0.0F) {
            return 0.0F;
        }
        return Mth.clamp(Math.min(state.flipTime * 8.0F, (1.0F - state.flipTime) * 5.0F), 0.0F, 1.0F);
    }

    /** Whole-body rotation from swinging or flipping, in radians. */
    public static float bodyPitch(Player player) {
        State state = update(player);
        return state.flipTime >= 0.0F ? flipPitch(state) : state.pitch;
    }

    public static float swayForward(Player player) {
        return update(player).swayForward;
    }

    public static float swayRight(Player player) {
        return update(player).swayRight;
    }

    public static float swingBlend(Player player) {
        float t = update(player).swingProgress;
        return t * t * (3.0F - 2.0F * t);
    }

    public static boolean holdingKatana(Player player) {
        return GrappleClient.holdingHook(player);
    }

    // ---------------------------------------------------------------- running

    private static final float RUN_BLEND_SECONDS = 0.15F;
    private static final float RUN_LEAN_DEGREES = 12.0F;
    private static final Set<Integer> REMOTE_ENABLED = new HashSet<>();

    private static boolean mechanicsEnabled(Player player) {
        return player == Minecraft.getInstance().player
                ? SlideClient.isEnabled()
                : REMOTE_ENABLED.contains(player.getId());
    }

    public static float runBlend(Player player) {
        State state = update(player);
        return state.runProgress * (1.0F - state.backProgress); // no run cycle while backing up
    }

    // ---------------------------------------------------------------- walking backward

    private static final float BACK_MIN_SPEED = -0.03F; // blocks per tick, negative = backward
    private static final float BACK_LEAN_DEGREES = 8.0F;

    public static float backBlend(Player player) {
        return update(player).backProgress;
    }

    // ---------------------------------------------------------------- wall run

    private static final float WALL_TILT_DEGREES = 25.0F;
    private static final Map<Integer, Integer> REMOTE_WALL = new HashMap<>();
    private static int lastSentSide = 0;
    private static Boolean lastSentEnabled = null;

    static void setRemoteState(int entityId, int side, boolean enabled) {
        if (enabled) {
            REMOTE_ENABLED.add(entityId);
        } else {
            REMOTE_ENABLED.remove(entityId);
        }
        if (side != 0) {
            REMOTE_WALL.put(entityId, side);
        } else {
            REMOTE_WALL.remove(entityId);
        }
    }

    private static int currentWallSide(Player player) {
        if (player != Minecraft.getInstance().player) {
            return REMOTE_WALL.getOrDefault(player.getId(), 0);
        }
        if (!SlideClient.isWallRunning()) {
            return 0;
        }
        Vec3 wall = SlideClient.wallDirection();
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        return wall.x * -Mth.cos(yaw) + wall.z * -Mth.sin(yaw) >= 0 ? 1 : -1;
    }

    /** 0 to 1. Multiply by wallSide for the direction. */
    public static float wallBlend(Player player) {
        float t = update(player).wallProgress;
        return t * t * (3.0F - 2.0F * t);
    }

    public static int wallSide(Player player) {
        return update(player).wallSide;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        int side = currentWallSide(player);
        boolean enabled = SlideClient.isEnabled();
        if (side != lastSentSide || lastSentEnabled == null || enabled != lastSentEnabled) {
            lastSentSide = side;
            lastSentEnabled = enabled;
            PacketDistributor.sendToServer(new WallRunPacket(0, side, enabled));
        }
    }

    /** How strongly to apply the slide pose. Briefly goes past 1 on the way in, for a sense of impact. */
    public static float blend(Player player) {
        // The overshoot is for hitting the ground only
        return blendOf(update(player), isSliding(player) && player.onGround());
    }

    private static float blendOf(State state, boolean sliding) {
        float t = state.progress;
        if (sliding) {
            float u = t - 1.0F;
            return 1.0F + 2.7F * u * u * u + 1.7F * u * u; // ease out with overshoot
        }
        return t * t * (3.0F - 2.0F * t);
    }

    /** Keeps the swim pose hidden until vanilla has finished fading it out after a slide. */
    public static boolean hideSwim(Player player) {
        State state = update(player);
        long now = System.currentTimeMillis();
        return isSliding(player) || (!player.isInWater() && (now - state.lastSliding < 700L
                || state.prone > 0.0F || now - state.lastProne < 700L));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        REMOTE_SLIDING.clear();
        STATES.clear();
        REMOTE_WALL.clear();
        lastSentSide = 0;
        lastSentEnabled = null;
        REMOTE_ENABLED.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void before(RenderPlayerEvent.Pre event) {
        Player player = event.getEntity();
        event.getPoseStack().pushPose();
        State body = update(player);
        if (body.flop) {
            // Replaces every other body movement
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            float down = flopProgress(body);
            float angle = Mth.lerp(down, HANG_DEGREES * body.hang, 90.0F - 7.0F * bounce(body));
            float height = Mth.lerp(down, HIP_HEIGHT, LYING_HEIGHT) + 0.12F * bounce(body);
            event.getPoseStack().translate(0.0F, height, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(angle * body.flopDirection));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
            return;
        }
        float prone = smooth(body.prone);
        if (prone > 0.0F) {
            // Tip forward about the hips onto the front, in place of the other body movements
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            event.getPoseStack().translate(0.0F, Mth.lerp(prone, HIP_HEIGHT, LYING_HEIGHT), 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(90.0F * prone));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
            return;
        }
        // Splitting the legs lifts the feet, so lower the body by the same amount
        float legs = LAND_LEG_ANGLE * landBlend(player);
        if (legs > 0.0F) {
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT * (1.0F - Mth.cos(legs)), 0.0F);
        }
        float blend = blend(player);
        float wall = wallBlend(player);
        float pitch = bodyPitch(player);
        State state = update(player);
        boolean rolling = state.rollTime >= 0.0F;
        if (Math.abs(pitch) > 0.001F && blend <= 0.0F && !rolling) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Swing and flip around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotation(pitch));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
        if (wall > 0.0F && blend <= 0.0F && !rolling) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Tilt away from the wall, around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.ZP.rotationDegrees(-wallSide(player) * WALL_TILT_DEGREES * wall));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
        float run = runBlend(player) * Math.min(1.0F, player.walkAnimation.speed(event.getPartialTick()));
        if (run > 0.0F && blend <= 0.0F && !rolling) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Lean into the run
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(RUN_LEAN_DEGREES * run));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
        }
        float back = backBlend(player) * Math.min(1.0F, player.walkAnimation.speed(event.getPartialTick()) * 1.5F);
        if (back > 0.001F && blend <= 0.0F && !rolling) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Lean away from where you are going
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(-BACK_LEAN_DEGREES * back));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
        }
        if (blend > 0.0F || state.dive > 0.0F || rolling) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            float angle = leanDegrees(state, blend);
            float drop = DROP * blend * (1.0F - smooth(state.dive)); // no sinking while in the air
            float lift = 0.0F;
            if (rolling) {
                float t = smooth(state.rollTime);
                // One full turn forwards, ending in the slide's lean
                angle = Mth.lerp(t, state.rollFrom, 360.0F - LEAN_DEGREES * blend);
                drop = Mth.lerp(t, state.rollDropFrom, DROP * blend);
                lift = Mth.sin(state.rollTime * Mth.PI) * ROLL_LIFT;
            }
            // Sink (or rise), then rotate around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT - drop + lift, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(angle));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
    }

    @SubscribeEvent
    public static void after(RenderPlayerEvent.Post event) {
        event.getPoseStack().popPose();
    }
}
