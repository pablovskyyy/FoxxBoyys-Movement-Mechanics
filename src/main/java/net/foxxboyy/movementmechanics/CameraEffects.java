package net.foxxboyy.movementmechanics;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.logging.LogUtils;

import org.slf4j.Logger;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/**
 * Everything the camera and screen do: wall run roll, speed FOV, the camera
 * trailing behind while falling, the shake that grows with speed, the dip and pitch kick on landing, and the
 * white speed streaks that flash on the screen when moving fast (Karlson style).
 *
 * SlideClient calls tick() once per client tick; the rendering side is driven
 * by the events below. Roll is positive when leaning right, pitch is positive
 * when looking down.
 */
@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        value = Dist.CLIENT
)
public class CameraEffects {

    private static final Logger LOGGER = LogUtils.getLogger();

    // Fall speeds (blocks per tick) that scale the lag and the landing effects
    private static final double LAG_START_SPEED = 0.4;
    private static final double LAG_FULL_SPEED = 1.6;
    private static final double LAND_START_SPEED = 0.3;
    private static final double LAND_FULL_SPEED = 1.2;

    // Speed FOV range with the mechanics off, sized for vanilla movement (blocks per tick)
    private static final double VANILLA_FOV_START_SPEED = 0.1;
    private static final double VANILLA_FOV_FULL_SPEED = 0.8;

    // Roll
    private static float wallTilt = 0;
    private static float prevWallTilt = 0;

    // Pitch (landing kick)
    private static float kickPitch = 0;
    private static float prevKickPitch = 0;

    // Field of view
    private static float fovExtra = 0;
    private static float prevFovExtra = 0;

    // Vertical camera offset: lag (above, while falling) and dip (below, after landing)
    private static float lag = 0;
    private static float prevLag = 0;
    private static float dip = 0;
    private static float prevDip = 0;

    // Speed shake (0 to 1), and the tick count that drives its wobble
    private static float shake = 0;
    private static float prevShake = 0;
    private static int shakeClock = 0;

    // Explosion shake (0 to 1), set by nearby explosions and dying away quickly
    private static float blast = 0;
    private static float prevBlast = 0;

    private static Method setPositionMethod = null;
    private static boolean positionHookFailed = false;

    // Speed streaks
    private static final int MAX_STREAKS = 90;
    private static final List<Streak> STREAKS = new ArrayList<>();
    private static float streakStrength = 0;

    private static final class Streak {
        final float cos;
        final float sin;
        float start;       // distance from the screen centre, as a share of the half diagonal
        final float length; // share of the half diagonal
        final float drift;  // outward movement per tick
        final int life;
        int age = 0;

        Streak(float angle, float start, float length, float drift, int life) {
            this.cos = Mth.cos(angle);
            this.sin = Mth.sin(angle);
            this.start = start;
            this.length = length;
            this.drift = drift;
            this.life = life;
        }
    }

    // ------------------------------------------------------------------ ticking

    /** Called by SlideClient at the end of every client player tick. */
    static void tick(LocalPlayer player, boolean landed, double impact, boolean onGround) {

        prevWallTilt = wallTilt;
        prevKickPitch = kickPitch;
        prevFovExtra = fovExtra;
        prevLag = lag;
        prevDip = dip;
        prevShake = shake;
        prevBlast = blast;
        blast = decay(blast, 0.86F);
        shakeClock = player.tickCount;

        // Camera effects stay on when the movement mechanics are toggled off
        boolean wallRunning = SlideClient.isWallRunning();

        // ---- Wall run roll: lean away from the wall ----
        float wallTarget = 0;

        if (wallRunning) {
            double yaw = Math.toRadians(player.getYRot());
            Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));

            // Positive when the wall is on the player's right
            double side = SlideClient.wallDirection().dot(right);
            wallTarget = (float) (-side * ClientConfig.WALL_RUN_TILT.get());
        }

        wallTilt = ease(wallTilt, wallTarget, 0.25F);

        // ---- Total speed this tick (blocks per tick, including falling) ----
        double dx = player.getX() - player.xo;
        double dy = player.getY() - player.yo;
        double dz = player.getZ() - player.zo;
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);

        // ---- Landing pitch kick decays back to zero ----
        kickPitch = decay(kickPitch);

        // ---- Speed FOV ----
        float fovTarget = 0;

        boolean mechanics = SlideClient.isEnabled();
        double fovStart = mechanics ? ClientConfig.FOV_BOOST_START_SPEED.get() : VANILLA_FOV_START_SPEED;
        double fovEnd = mechanics ? Math.max(Config.maxSpeed(), fovStart + 0.05) : VANILLA_FOV_FULL_SPEED;
        double t = Mth.clamp((speed - fovStart) / (fovEnd - fovStart), 0.0, 1.0);

        fovTarget = (float) (t * ClientConfig.FOV_SPEED_BOOST.get());

        fovExtra = ease(fovExtra, fovTarget, 0.15F);

        // ---- Speed shake: grows steadily between the start and full speeds ----
        double shakeStart = ClientConfig.SHAKE_START_SPEED.get();
        double shakeEnd = Math.max(ClientConfig.SHAKE_FULL_SPEED.get(), shakeStart + 0.05);
        float shakeTarget = (float) Mth.clamp((speed - shakeStart) / (shakeEnd - shakeStart), 0.0, 1.0);

        // Low rate, so changes in speed fade in and out instead of jolting
        shake = ease(shake, shakeTarget, 0.08F);

        // ---- Fall lag and landing dip ----
        double lagMax = ClientConfig.CAMERA_FALL_LAG.get();
        double dipMax = ClientConfig.CAMERA_LAND_DIP.get();
        double landPitch = ClientConfig.LAND_PITCH.get();

        double vy = player.getDeltaMovement().y;

        boolean falling = !onGround
                && vy < 0
                && !player.getAbilities().flying
                && !player.isFallFlying()
                && !player.isInWater()
                && !player.isPassenger();

        // The dip eases back up on its own
        dip = decay(dip, 0.82F);

        if (landed) {

            // The trailing camera catches up instantly, then dips and recovers
            lag = 0;

            double strength = Mth.clamp(
                    (impact - LAND_START_SPEED) / (LAND_FULL_SPEED - LAND_START_SPEED), 0.0, 1.0);

            if (strength > 0) {
                dip = -(float) (strength * dipMax);

                if (landPitch > 0) {
                    kickPitch = (float) (strength * landPitch);
                }
            }

        } else if (falling && lagMax > 0) {

            double strength = Mth.clamp(
                    (-vy - LAG_START_SPEED) / (LAG_FULL_SPEED - LAG_START_SPEED), 0.0, 1.0);

            lag = ease(lag, (float) (strength * lagMax), 0.2F);

        } else {
            lag = decay(lag, 0.7F);
        }

        // ---- Speed streaks ----
        tickStreaks(ClientConfig.SPEED_LINES_ENABLED.get(), speed);
    }

    private static void tickStreaks(boolean enabled, double speed) {

        Iterator<Streak> it = STREAKS.iterator();

        while (it.hasNext()) {
            Streak s = it.next();
            s.age++;
            s.start += s.drift;

            if (s.age >= s.life) {
                it.remove();
            }
        }

        float target = 0;

        if (enabled) {
            double start = ClientConfig.SPEED_LINES_START_SPEED.get();
            double end = Math.max(Config.maxSpeed(), start + 0.1);
            target = (float) Mth.clamp((speed - start) / (end - start), 0.0, 1.0);
        }

        streakStrength = ease(streakStrength, target, 0.2F);

        if (streakStrength <= 0) {
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();

        // Up to about 4 new streaks per tick at full speed
        int count = (int) Math.floor(streakStrength * 4.0 + rng.nextDouble());

        for (int i = 0; i < count && STREAKS.size() < MAX_STREAKS; i++) {

            float angle = (float) (rng.nextDouble() * Math.PI * 2.0);
            float from = 0.35F + (float) rng.nextDouble() * 0.4F;
            float length = 0.12F + (float) rng.nextDouble() * 0.2F;
            float drift = 0.03F + (float) rng.nextDouble() * 0.04F;
            int life = 3 + rng.nextInt(4);

            STREAKS.add(new Streak(angle, from, length, drift, life));
        }
    }

    // ---------------------------------------------------------------- explosions

    /** Every vanilla explosion plays this sound on the client, so it doubles as the signal. */
    @SubscribeEvent
    public static void onSound(PlaySoundEvent event) {

        SoundInstance sound = event.getSound();
        LocalPlayer player = Minecraft.getInstance().player;

        if (sound == null || player == null || !ClientConfig.SPEC.isLoaded()
                || !sound.getLocation().toString().equals("minecraft:entity.generic.explode")) {
            return;
        }

        double distance = Math.sqrt(player.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()));
        float strength = (float) Mth.clamp(
                1.0 - distance / ClientConfig.EXPLOSION_SHAKE_RANGE.get(), 0.0, 1.0);

        // Several blasts at once don't stack: the strongest wins
        blast = Math.max(blast, strength);
    }

    // ---------------------------------------------------------------- rendering

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {

        float pt = (float) event.getPartialTick();

        float roll = Mth.lerp(pt, prevWallTilt, wallTilt);

        if (roll != 0) {
            event.setRoll(event.getRoll() + roll);
        }

        float pitch = Mth.lerp(pt, prevKickPitch, kickPitch);

        if (pitch != 0) {
            event.setPitch(event.getPitch() + pitch);
        }

        float amount = Mth.lerp(pt, prevShake, shake);

        if (amount > 0) {
            float degrees = (float) (amount * ClientConfig.SHAKE_STRENGTH.get());
            double time = shakeClock + pt;

            // A slow sway on each axis; the different rates keep it from looking like a loop
            event.setPitch(event.getPitch() + degrees * wobble(time, 0.75, 1.3));
            event.setYaw(event.getYaw() + degrees * 0.6F * wobble(time, 0.6, 1.1));
            event.setRoll(event.getRoll() + degrees * 0.8F * wobble(time, 0.45, 0.95));
        }

        float boom = Mth.lerp(pt, prevBlast, blast);

        if (boom > 0) {
            float degrees = (float) (boom * ClientConfig.EXPLOSION_SHAKE_STRENGTH.get());
            double time = shakeClock + pt;

            // Quicker than the speed sway, so it reads as an impact
            event.setPitch(event.getPitch() + degrees * wobble(time, 1.8, 2.5));
            event.setYaw(event.getYaw() + degrees * 0.6F * wobble(time, 1.5, 2.2));
            event.setRoll(event.getRoll() + degrees * 0.8F * wobble(time, 1.3, 2.0));
        }

        float offset = Mth.lerp(pt, prevLag, lag) + Mth.lerp(pt, prevDip, dip);

        if (offset != 0 && !event.getCamera().isDetached()) {
            offsetCamera(event.getCamera(), offset);
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {

        float extra = Mth.lerp((float) event.getPartialTick(), prevFovExtra, fovExtra);

        if (extra != 0) {
            event.setFOV(event.getFOV() + extra);
        }
    }

    /**
     * Stops vanilla widening the view with the movement speed attribute, so the base view is the
     * one set in the options. The speed boost above is added on top. Drawing a bow still zooms.
     */
    @SubscribeEvent
    public static void onFovModifier(ComputeFovModifierEvent event) {
        Player player = event.getPlayer();
        float modifier = 1.0F;

        // Battlefield 1 widens the view while sprinting: the same amount as vanilla's sprint
        if (SlideClient.isEnabled() && Config.mode() == MovementMode.REALISTIC && player.isSprinting()) {
            modifier = 1.15F;
        }

        if (player.isUsingItem() && player.getUseItem().is(Items.BOW)) {
            float draw = Math.min(1.0F, player.getTicksUsingItem() / 20.0F);
            modifier -= draw * draw * 0.15F;
        }

        double effects = Minecraft.getInstance().options.fovEffectScale().get();
        event.setNewFovModifier((float) Mth.lerp(effects, 1.0, modifier));
    }

    /** Draws the white speed streaks over the world, under the rest of the screen. */
    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Pre event) {

        if (STREAKS.isEmpty() || streakStrength <= 0 || Minecraft.getInstance().options.hideGui) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        float cx = width / 2.0F;
        float cy = height / 2.0F;
        float half = (float) Math.sqrt(cx * cx + cy * cy);

        float opacity = (float) ClientConfig.SPEED_LINES_OPACITY.get();

        for (Streak s : STREAKS) {

            // Fade in and out over the streak's short life
            float life = Mth.sin((float) Math.PI * (s.age + 0.5F) / s.life);
            float alpha = Mth.clamp(life * streakStrength * opacity, 0.0F, 1.0F);

            if (alpha <= 0.01F) {
                continue;
            }

            float r0 = s.start * half;
            float r1 = (s.start + s.length) * half;

            // Dots along the line (works on any GuiGraphics version; no rotation needed)
            for (float r = r0; r <= r1; r += 2.0F) {

                int x = Math.round(cx + s.cos * r);
                int y = Math.round(cy + s.sin * r);

                if (x < 0 || y < 0 || x >= width || y >= height) {
                    continue;
                }

                // Brighter toward the outer end
                float along = (r - r0) / Math.max(r1 - r0, 1.0F);
                int a = (int) (alpha * (0.25F + 0.75F * along) * 255.0F);

                if (a <= 0) {
                    continue;
                }

                graphics.fill(x - 1, y - 1, x + 1, y + 1, (a << 24) | 0xFFFFFF);
            }
        }
    }

    /**
     * Moves the camera vertically. NeoForge has no public hook for this, so the
     * camera's protected setPosition is called through reflection. If that ever
     * fails the vertical effects just turn themselves off.
     */
    private static void offsetCamera(Camera camera, double dy) {

        if (positionHookFailed) {
            return;
        }

        try {
            if (setPositionMethod == null) {
                Method m = Camera.class.getDeclaredMethod(
                        "setPosition", double.class, double.class, double.class);
                m.setAccessible(true);
                setPositionMethod = m;
            }

            Vec3 p = camera.getPosition();
            setPositionMethod.invoke(camera, p.x, p.y + dy, p.z);

        } catch (Exception | LinkageError e) {
            positionHookFailed = true;
            LOGGER.warn("Camera fall lag / landing dip disabled: could not move the camera", e);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Smooth, irregular value between -1 and 1: a slow wave with a smaller, quicker one on top. */
    private static float wobble(double time, double a, double b) {
        return (float) (Math.sin(time * a) * 0.75 + Math.sin(time * b + 1.3) * 0.25);
    }

    /** Moves value toward target by the given share, snapping to 0 when it gets tiny. */
    private static float ease(float value, float target, float rate) {

        float result = value + (target - value) * rate;

        if (target == 0 && Math.abs(result) < 0.01F) {
            return 0;
        }

        return result;
    }

    private static float decay(float value) {
        return decay(value, 0.75F);
    }

    private static float decay(float value, float factor) {

        float result = value * factor;

        return Math.abs(result) < 0.01F ? 0 : result;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        wallTilt = prevWallTilt = 0;
        kickPitch = prevKickPitch = 0;
        fovExtra = prevFovExtra = 0;
        lag = prevLag = 0;
        dip = prevDip = 0;
        shake = prevShake = 0;
        blast = prevBlast = 0;
        streakStrength = 0;
        STREAKS.clear();
    }
}
