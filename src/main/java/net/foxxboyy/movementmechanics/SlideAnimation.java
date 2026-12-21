package net.foxxboyy.movementmechanics;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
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
        float swingProgress;
        float swayForward;   // smoothed speed relative to the body, blocks per tick
        float swayRight;
        float pitch;         // radians, + leans forward
        float pitchRate;     // radians per second
        float flipFrom;
        float flipTime = -1.0F; // -1 = not flipping
        boolean wasOnRope;
    }

    private static final Map<Integer, State> STATES = new HashMap<>();

    private static State update(Player player) {
        State state = STATES.computeIfAbsent(player.getId(), id -> new State());
        long now = System.currentTimeMillis();
        float seconds = (now - state.lastUpdate) / 1000.0F;
        state.lastUpdate = now;
        if (isSliding(player)) {
            state.lastSliding = now;
            state.progress = Math.min(1.0F, state.progress + seconds / IN_SECONDS);
        } else {
            state.progress = Math.max(0.0F, state.progress - seconds / OUT_SECONDS);
        }
        int side = currentWallSide(player);
        if (side != 0) {
            state.wallSide = side;
            state.wallProgress = Math.min(1.0F, state.wallProgress + seconds / IN_SECONDS);
        } else {
            state.wallProgress = Math.max(0.0F, state.wallProgress - seconds / OUT_SECONDS);
        }
        boolean running = side == 0 && !isSliding(player) && mechanicsEnabled(player)
                && player.onGround() && !player.isPassenger() && !player.isCrouching()
                && !player.isInWater() && !player.isFallFlying();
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
        updatePitch(player, state, seconds, hooked, onRope);
        return state;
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
        return update(player).runProgress;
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
        float t = update(player).progress;
        if (isSliding(player)) {
            float u = t - 1.0F;
            return 1.0F + 2.7F * u * u * u + 1.7F * u * u; // ease out with overshoot
        }
        return t * t * (3.0F - 2.0F * t);
    }

    /** Keeps the swim pose hidden until vanilla has finished fading it out after a slide. */
    public static boolean hideSwim(Player player) {
        State state = update(player);
        return isSliding(player)
                || (!player.isInWater() && System.currentTimeMillis() - state.lastSliding < 700L);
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
        float blend = blend(player);
        float wall = wallBlend(player);
        float pitch = bodyPitch(player);
        if (Math.abs(pitch) > 0.001F && blend <= 0.0F) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Swing and flip around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotation(pitch));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
        if (wall > 0.0F && blend <= 0.0F) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Tilt away from the wall, around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.ZP.rotationDegrees(-wallSide(player) * WALL_TILT_DEGREES * wall));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
        float run = runBlend(player) * Math.min(1.0F, player.walkAnimation.speed(event.getPartialTick()));
        if (run > 0.0F && blend <= 0.0F) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Lean into the run
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(RUN_LEAN_DEGREES * run));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
        }
        if (blend > 0.0F) {
            float yaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
            // Sink, then lean back around the hips
            event.getPoseStack().translate(0.0F, HIP_HEIGHT - DROP * blend, 0.0F);
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(-yaw));
            event.getPoseStack().mulPose(Axis.XP.rotationDegrees(-LEAN_DEGREES * blend));
            event.getPoseStack().mulPose(Axis.YP.rotationDegrees(yaw));
            event.getPoseStack().translate(0.0F, -HIP_HEIGHT, 0.0F);
        }
    }

    @SubscribeEvent
    public static void after(RenderPlayerEvent.Post event) {
        event.getPoseStack().popPose();
    }
}
