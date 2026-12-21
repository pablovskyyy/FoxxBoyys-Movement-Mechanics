package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import com.mojang.logging.LogUtils;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.joml.Vector3f;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.lang.reflect.Field;
import java.util.Objects;
import java.util.Optional;

@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        value = Dist.CLIENT
)
public class GrappleClient {

    /** A mob (entity), a snapBlocks block, or a plain block point (both null). */
    private record Target(Vec3 point, Entity entity, BlockPos block) {
        boolean isEntity() {
            return entity != null;
        }

        /** Mobs and snap blocks get the rotating square. */
        boolean isMarked() {
            return entity != null || block != null;
        }

        boolean sameAs(Target other) {
            return other != null && entity == other.entity && Objects.equals(block, other.block);
        }
    }

    public static final ResourceLocation GRAPPLE_HOOK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "textures/item/grapple_hook.png");

    private static final double MIN_ROPE = 1.5;
    private static final double MOB_PULL_STOP_DISTANCE = 0.3;
    private static final double GRAPPLE_SLICE_MAX_DISTANCE = 2.6;
    private static final double MAX_GRAPPLE_DISTANCE = 28.0;

    // Look cone for slicing
    private static final double SLICE_MIN_LOOK_DOT = 0.35;

    // Small input buffer (ms) so clicking right before entering range still feels snappy
    private static final long SLICE_BUFFER_MS = 180L;

    // Lowered pull & cap multipliers
    private static final double PULL_SPEED_MULT = 0.65;
    private static final double MAX_SPEED_MULT = 0.65;

    // Vanilla per-tick friction values, compensated while hooked
    private static final double VANILLA_AIR_FRICTION = 0.91;
    private static final double VANILLA_VERTICAL_DRAG = 0.98;
    private static final double VANILLA_WATER_FRICTION = 0.80;

    // Distance-based hook delay (in client/player ticks)
    private static final int MIN_DELAY_TICKS = 1;
    private static final int MAX_DELAY_TICKS = 7;
    private static final double BLOCKS_PER_DELAY_TICK = 6.0;

    // Target lock stability
    private static final double LOCK_SWITCH_FACTOR = 0.75;
    private static final double LOCK_MAX_DRIFT_SQ = 1.25 * 1.25;
    private static final double AIMING_DOWN_THRESHOLD = -0.35;

    // Hard cap (in blocks) on how far off a mob's hitbox the crosshair may be and still pick it,
    // no matter what the config snap radius says. Raise it for more forgiving mob aim.
    private static final double MOB_MAX_SNAP_RADIUS = 0.35;

    // Mob snap distance only starts growing above this speed (a bit more than sprinting)
    private static final double MOB_SNAP_BONUS_START_SPEED = 0.3;

    // Elytra: dives are far faster than a normal swing, so gliding gets its own speed cap
    private static final double GLIDE_MAX_SPEED = 4.0;
    private static final double VANILLA_GLIDE_FRICTION = 0.99;
    private static final float VIEW_FOLLOW = 0.2F;      // share of the gap to your heading closed per tick
    private static final float MAX_VIEW_TURN = 10.0F;   // degrees per tick
    private static final float MAX_VIEW_UP = 15.0F;     // the rope never tilts the view higher than this

    // When not aiming down, a snap candidate may sit at most this far below the aim line.
    // Stops a level look from snapping to the floor far ahead.
    private static final double MAX_SNAP_BELOW_AIM = 0.5;

    private static boolean hooked = false;
    private static Vec3 anchor = Vec3.ZERO;
    private static Entity hookedEntity = null;
    private static BlockPos hookedBlock = null;
    private static double ropeLimit = 0;
    private static float viewYawRate = 0;   // degrees per tick the rope is turning the view
    private static float viewPitchRate = 0;
    private static double ropeTarget = 0;
    private static double initialAttachSpeed = 0.0;

    // Pending hook state for distance-based delay
    private static boolean pendingHook = false;
    private static int pendingDelayTicks = 0;
    private static Target pendingTarget = null;

    private static Target preview = null;
    private static Vec3 lockedPreview = null;
    private static boolean previousUseDown = false;

    // Responsive timed-click + buffer state
    private static long bufferedSliceUntilMillis = 0L;
    private static boolean attackLockedUntilRelease = false;

    // Sword swap: how long slicing may be unavailable before the grapple comes back,
    // and the minimum gap between swap requests sent to the server
    private static final int SWORD_GRACE_TICKS = 6;
    private static final int SWAP_REQUEST_COOLDOWN_TICKS = 5;
    private static int swapCooldownTicks = 0;
    private static int outOfRangeTicks = 0;

    static boolean isHooked() {
        return hooked;
    }

    static Entity getHookedMob() {
        return hooked && hookedEntity != null && hookedEntity.isAlive() ? hookedEntity : null;
    }

    public static boolean holdingHook(Player player) {
        if (player == null) {
            return false;
        }
        // The slice sword counts as "holding the hook" so the swap doesn't drop the rope
        ItemStack held = player.getMainHandItem();
        return isHookKind(held);
    }

    private static boolean isLookingAtTarget(LocalPlayer player, Entity target) {
        Vec3 toTarget = entityAnchor(target).subtract(player.getEyePosition());
        double lenSq = toTarget.lengthSqr();
        if (lenSq < 1.0E-6) {
            return true;
        }
        Vec3 dir = toTarget.scale(1.0 / Math.sqrt(lenSq));
        Vec3 look = player.getLookAngle().normalize();
        return look.dot(dir) >= SLICE_MIN_LOOK_DOT;
    }

    public static boolean canSlice(LocalPlayer player, Entity target) {
        if (player == null || target == null || !target.isAlive() || !Config.SPEC.isLoaded()) {
            return false;
        }
        double dist = center(player).distanceTo(entityAnchor(target));
        if (dist > GRAPPLE_SLICE_MAX_DISTANCE) {
            return false;
        }
        if (!isLookingAtTarget(player, target)) {
            return false;
        }
        return currentSpeed(player) >= Config.GRAPPLE_SLICE_MIN_SPEED.get();
    }

    // ------------------------------------------------------------------ input

    @SubscribeEvent
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || !Config.SPEC.isLoaded() || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && holdingHook(player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onAttackKey(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!event.isAttack() || player == null) {
            return;
        }
        ItemStack held = player.getMainHandItem();

        // The normal grapple can't attack
        if (held.getItem() instanceof GrappleItem) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }

        // Slice katana
        if (!GrappleSwordSwap.isSliceSword(held) || !Config.SPEC.isLoaded() || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);

        if (attackLockedUntilRelease) {
            return;
        }
        attackLockedUntilRelease = true;

        if (hooked && hookedEntity != null) {
            if (canSlice(player, hookedEntity)) {
                triggerSlice(player, hookedEntity);
            } else {
                bufferedSliceUntilMillis = System.currentTimeMillis() + SLICE_BUFFER_MS;
            }
        }
    }

    private static void triggerSlice(LocalPlayer player, Entity target) {
        bufferedSliceUntilMillis = 0L;
        double speed = currentSpeed(player);

        player.swing(InteractionHand.MAIN_HAND);
        swapCooldownTicks = SWAP_REQUEST_COOLDOWN_TICKS;

        GrappleSlicePacket.send(target.getId(), speed);
        release(player); // keeps the momentum through the kill
    }

    // ------------------------------------------------------------ client ticks

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        skipSwapAnimation(mc);

        if (GrappleSwordSwap.isSliceSword(player.getMainHandItem())) {
            // Pre runs before vanilla handles keybinds, so eating the clicks here cancels Q / Ctrl+Q
            while (mc.options.keyDrop.consumeClick()) { }
        }
    }

    /**
     * Drives the whole grapple state machine: target preview, delayed attach,
     * release, and buffered slicing.
     */
    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !Config.SPEC.isLoaded() || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }

        if (swapCooldownTicks > 0) {
            swapCooldownTicks--;
        }

        if (!mc.options.keyAttack.isDown()) {
            attackLockedUntilRelease = false;
        }

        boolean useDown = mc.options.keyUse.isDown();
        boolean holdingSword = GrappleSwordSwap.isSliceSword(player.getMainHandItem());

        if (!holdingHook(player)) {
            preview = null;
            lockedPreview = null;
            clearPending();
            if (hooked) {
                release(player);
            }
            previousUseDown = useDown;
            return;
        }

        if (hooked) {
            if (!useDown) {
                // Hold-to-grapple. Remove this branch if you want toggle behaviour instead.
                release(player);
            } else if (hookedEntity != null) {
                boolean sliceReady = canSlice(player, hookedEntity);

                if (sliceReady && System.currentTimeMillis() < bufferedSliceUntilMillis) {
                    triggerSlice(player, hookedEntity);
                } else if (sliceReady) {
                    // Slicing is available right now: swap to the sword immediately
                    outOfRangeTicks = 0;
                    if (!holdingSword) {
                        requestSwap(player, true);
                    }
                } else if (holdingSword && ++outOfRangeTicks > SWORD_GRACE_TICKS) {
                    // Lost range/speed for a moment: give the grapple back
                    requestSwap(player, false);
                }
            }
        } else if (pendingHook) {
            if (!useDown || pendingTarget == null || !isTargetValid(player, pendingTarget)) {
                clearPending();
            } else if (--pendingDelayTicks <= 0) {
                attach(player, pendingTarget);
            }
        } else {
            preview = findTarget(player);
            if (useDown && !previousUseDown && preview != null) {
                Vec3 p = preview.isEntity() ? entityAnchor(preview.entity()) : preview.point();
                pendingHook = true;
                pendingTarget = preview;
                pendingDelayTicks = computeHookDelayTicks(center(player).distanceTo(p));
            }
        }

        // Hook ended (slice, let go, mob died...) while the sword is still in hand
        if (!hooked && holdingSword) {
            requestSwap(player, false);
        }

        previousUseDown = useDown;
    }

    private static double currentSpeed(LocalPlayer player) {
        return Math.max(player.getDeltaMovement().length(), SlideClient.lastMovement().length());
    }

    private static void requestSwap(LocalPlayer player, boolean toSword) {
        if (swapCooldownTicks > 0) {
            return;
        }
        swapCooldownTicks = SWAP_REQUEST_COOLDOWN_TICKS;
        GrappleSwapPacket.send(toSword, currentSpeed(player));
    }

    // ------------------------------------------------- aim dot smoothing

    private static Vec3 dotDisplay = null;
    private static boolean dotDisplayIsEntity = false;
    private static long dotLastMs = 0L;

    /**
     * The target is only recomputed 20 times a second, so drawing the dot right on it makes it
     * jump. Ease the drawn position toward the target every frame instead. Mobs are already
     * interpolated, so the dot follows them exactly.
     */
    private static Vec3 smoothedDotPoint(float entityPartial) {
        long now = System.currentTimeMillis();
        float dt = dotLastMs == 0L ? 0.0F : Mth.clamp((now - dotLastMs) / 1000.0F, 0.0F, 0.1F);
        dotLastMs = now;

        boolean isEntity = preview.isMarked();
        Vec3 target = preview.isEntity() ? entityAnchor(preview.entity(), entityPartial) : preview.point();

        if (dotDisplay == null || isEntity || dotDisplayIsEntity || dotDisplay.distanceToSqr(target) > 32.0 * 32.0) {
            dotDisplay = target;
        } else {
            double rate = ClientConfig.SPEC.isLoaded() ? ClientConfig.DOT_SMOOTH_RATE.get() : 22.0;
            double k = 1.0 - Math.exp(-rate * dt);
            dotDisplay = dotDisplay.lerp(target, k);
        }
        dotDisplayIsEntity = isEntity;
        return dotDisplay;
    }

    // ------------------------------------------------- mob indicator animation

    private static Target mark = null;
    private static float markScale = 0.0F;
    private static float markAlpha = 0.0F;
    private static long markLastMs = 0L;

    private static void resetMobIndicator() {
        mark = null;
        markScale = 0.0F;
        markAlpha = 0.0F;
    }

    /**
     * Called once per rendered frame. Grows the square in when a mob becomes the target,
     * and fades it out (keeping it on the mob's last position) when the aim leaves it or it dies.
     */
    private static void updateMobIndicator(Target targeted) {
        long now = System.currentTimeMillis();
        float dt = markLastMs == 0L ? 0.0F : Mth.clamp((now - markLastMs) / 1000.0F, 0.0F, 0.1F);
        markLastMs = now;

        if (mark != null && mark.isEntity() && mark.entity().level() != Minecraft.getInstance().level) {
            resetMobIndicator();
        }

        Target wanted = targeted != null && (!targeted.isEntity() || targeted.entity().isAlive()) ? targeted : null;

        float growSec = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_GROW_SECONDS.get() : 0.18F;
        float fadeInSec = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_FADE_IN_SECONDS.get() : 0.12F;
        float fadeOutSec = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_FADE_OUT_SECONDS.get() : 0.25F;

        if (wanted != null) {
            if (!wanted.sameAs(mark)) {
                markScale = 0.0F;
                markAlpha = 0.0F;
            }
            mark = wanted;
            markScale = Math.min(1.0F, markScale + dt / growSec);
            markAlpha = Math.min(1.0F, markAlpha + dt / fadeInSec);
        } else if (mark != null) {
            markAlpha -= dt / fadeOutSec;
            if (markAlpha <= 0.0F) {
                resetMobIndicator();
            }
        }
    }

    // ------------------------------------------------- no equip animation on swap

    private static final Logger LOGGER = LogUtils.getLogger();
    private static Field rendererField;
    private static Field mainHandItemField;
    private static boolean swapAnimationFixBroken = false;

    private static boolean isHookKind(ItemStack stack) {
        return stack.getItem() instanceof GrappleItem || GrappleSwordSwap.isSliceSword(stack);
    }

    /**
     * Vanilla plays the "lower item, raise item" animation whenever the held stack changes.
     * When the change is just grapple <-> slice sword, tell the hand renderer it is already
     * showing the new stack, so the swap is instant. Runs before the renderer ticks and
     * before the hand is drawn each frame.
     */
    private static void skipSwapAnimation(Minecraft mc) {
        if (swapAnimationFixBroken || mc.player == null) {
            return;
        }

        ItemStack current = mc.player.getMainHandItem();
        if (!isHookKind(current)) {
            return;
        }

        try {
            if (rendererField == null || mainHandItemField == null) {
                for (Field f : GameRenderer.class.getDeclaredFields()) {
                    if (f.getType() == ItemInHandRenderer.class) {
                        f.setAccessible(true);
                        rendererField = f;
                        break;
                    }
                }

                Field byName = null;
                Field firstStack = null;
                for (Field f : ItemInHandRenderer.class.getDeclaredFields()) {
                    if (f.getType() != ItemStack.class) {
                        continue;
                    }
                    if (f.getName().equals("mainHandItem")) {
                        byName = f;
                    }
                    if (firstStack == null) {
                        firstStack = f;
                    }
                }
                mainHandItemField = byName != null ? byName : firstStack;

                if (rendererField == null || mainHandItemField == null) {
                    throw new IllegalStateException("hand renderer fields not found");
                }
                mainHandItemField.setAccessible(true);
            }

            Object renderer = rendererField.get(mc.gameRenderer);
            ItemStack shown = (ItemStack) mainHandItemField.get(renderer);
            if (shown != current && isHookKind(shown)) {
                mainHandItemField.set(renderer, current);
            }
        } catch (Throwable t) {
            swapAnimationFixBroken = true;
            LOGGER.warn("Could not skip the grapple/sword swap animation; the vanilla equip animation will play", t);
        }
    }

    // ------------------------------------------------------------ attach / let go

    private static boolean isHookedEntityValid(LocalPlayer player) {
        if (hookedEntity == null) {
            return true;
        }
        if (!hookedEntity.isAlive() || hookedEntity.isRemoved() || hookedEntity.level() != player.level()) {
            return false;
        }
        double maxRange = effectiveRange() * 1.35;
        return player.getEyePosition().distanceToSqr(entityAnchor(hookedEntity)) <= maxRange * maxRange;
    }

    private static Vec3 entityAnchor(Entity entity) {
        return entity.position().add(0, entity.getBbHeight() * 0.55, 0);
    }

    /** Same anchor, but interpolated between ticks so rendering follows moving mobs smoothly. */
    private static Vec3 entityAnchor(Entity entity, float partial) {
        // Same interpolation the game uses when it draws the mob, so the frame sits exactly on it
        double x = Mth.lerp((double) partial, entity.xOld, entity.getX());
        double y = Mth.lerp((double) partial, entity.yOld, entity.getY());
        double z = Mth.lerp((double) partial, entity.zOld, entity.getZ());
        return new Vec3(x, y + entity.getBbHeight() * 0.55, z);
    }

    private static int computeHookDelayTicks(double distance) {
        int ticks = (int) Math.ceil(distance / BLOCKS_PER_DELAY_TICK);
        return Mth.clamp(ticks, MIN_DELAY_TICKS, MAX_DELAY_TICKS);
    }

    private static boolean isTargetValid(LocalPlayer player, Target target) {
        Vec3 point = target.isEntity() ? entityAnchor(target.entity()) : target.point();
        double maxRange = effectiveRange();
        Vec3 eye = player.getEyePosition();
        if (point.distanceToSqr(eye) > maxRange * maxRange) {
            return false;
        }
        if (target.isEntity()
                && (!Config.GRAPPLE_MOB_ENABLED.get() || !target.entity().isAlive() || target.entity().isRemoved())) {
            return false;
        }
        if (target.block() != null) {
            return isSnapBlock(player.level(), target.block()) && canSeeBlock(player, target.block());
        }
        return clearLine(player.level(), player, eye, point);
    }

    private static double effectiveRange() {
        return Math.min(Config.GRAPPLE_RANGE.get(), MAX_GRAPPLE_DISTANCE);
    }

    private static void clearPending() {
        pendingHook = false;
        pendingDelayTicks = 0;
        pendingTarget = null;
    }

    private static void attach(LocalPlayer player, Target target) {
        Vec3 point = target.isEntity() ? entityAnchor(target.entity()) : target.point();
        double distance = center(player).distanceTo(point);

        hookedEntity = target.entity();
        hookedBlock = target.block();
        anchor = point;
        initialAttachSpeed = Math.min(player.getDeltaMovement().length(), effectiveMaxSpeed());
        ropeLimit = distance;
        if (hookedBlock != null) {
            ropeTarget = Math.min(distance, Config.GRAPPLE_BLOCK_STOP_DISTANCE.get());
        } else if (hookedEntity != null) {
            ropeTarget = Math.min(distance, MOB_PULL_STOP_DISTANCE);
        } else {
            ropeTarget = Math.min(distance, Math.max(distance * Config.GRAPPLE_ROPE_FACTOR.get(), MIN_ROPE));
        }
        hooked = true;
        viewYawRate = 0;
        viewPitchRate = 0;
        preview = null;
        lockedPreview = null;
        clearPending();
    }

    private static void release(LocalPlayer player) {
        hooked = false;
        hookedEntity = null;
        hookedBlock = null;
        initialAttachSpeed = 0.0;
        ropeLimit = 0;
        ropeTarget = 0;
        lockedPreview = null;
        bufferedSliceUntilMillis = 0L;
        clearPending();

        Vec3 v = capVelocity(player, player.getDeltaMovement());
        player.setDeltaMovement(v);
        // The elytra carries its own momentum
        if (!player.isFallFlying()) {
            SlideClient.carryMomentum(v);
        }
    }

    // ---------------------------------------------------------------- physics

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!hooked || !(event.getEntity() instanceof LocalPlayer player) || !Config.SPEC.isLoaded()) {
            return;
        }

        if (hookedEntity != null) {
            if (!isHookedEntityValid(player)) {
                release(player);
                return;
            }
            anchor = entityAnchor(hookedEntity);
            ropeTarget = Math.min(ropeLimit, MOB_PULL_STOP_DISTANCE);
        }

        if (hookedBlock != null && !isSnapBlock(player.level(), hookedBlock)) {
            release(player);
            return;
        }

        player.fallDistance = 0;

        double speedScale = Config.GRAPPLE_SPEED_SCALE.get();
        double velocityBoost = 1.0 + initialAttachSpeed * Config.GRAPPLE_INITIAL_VELOCITY_WEIGHT.get() * 0.5;
        double reel = Config.GRAPPLE_REEL_SPEED.get() * speedScale * PULL_SPEED_MULT * velocityBoost;
        if (hookedBlock != null) {
            // Gentler, and without the boost from the speed you attached with
            reel = Config.GRAPPLE_REEL_SPEED.get() * speedScale * PULL_SPEED_MULT
                    * Config.GRAPPLE_BLOCK_PULL_SPEED.get();
        }
        boolean reeling = ropeLimit > ropeTarget + 1.0E-6;

        if (reeling) {
            ropeLimit = Math.max(ropeTarget, ropeLimit - reel);
        }

        // ---- Keep the player inside the rope (position) ----
        Vec3 r = center(player).subtract(anchor);
        double d = r.length();

        if (d > ropeLimit + 1.0E-4 && d > 1.0E-6) {
            player.move(MoverType.SELF, r.scale((ropeLimit - d) / d));
        }

        // ---- ...and take the stretching part out of the velocity ----
        Vec3 v = player.getDeltaMovement();

        r = center(player).subtract(anchor);
        d = r.length();

        if (d > 1.0E-6) {
            Vec3 n = r.scale(1.0 / d);
            double radial = v.dot(n);

            if (player.isFallFlying() && radial > 0 && (reeling || d >= ropeLimit - 0.05)) {
                // Gliding: the rope turns your speed along the swing instead of eating it
                Vec3 along = v.subtract(n.scale(radial));
                double inward = reeling ? reel : 0.0;
                double keep = Math.sqrt(Math.max(0.0, v.lengthSqr() - inward * inward));
                if (along.lengthSqr() > 1.0E-6) {
                    v = along.normalize().scale(keep).subtract(n.scale(inward));
                } else {
                    v = n.scale(-inward);
                }
            } else if (reeling) {
                if (radial > -reel) {
                    v = v.subtract(n.scale(radial + reel));
                }
            } else if (d >= ropeLimit - 0.05 && radial > 0) {
                v = v.subtract(n.scale(radial));
            }
        }

        // ---- Compensate air or water friction so reeling/swinging stays crisp ----
        double drag = Config.GRAPPLE_DRAG.get();
        if (player.isInWater()) {
            v = new Vec3(
                    v.x * drag / VANILLA_WATER_FRICTION,
                    v.y * drag / VANILLA_WATER_FRICTION,
                    v.z * drag / VANILLA_WATER_FRICTION
            );
        } else if (player.isFallFlying()) {
            v = new Vec3(
                    v.x * drag / VANILLA_GLIDE_FRICTION,
                    v.y * drag / VANILLA_VERTICAL_DRAG,
                    v.z * drag / VANILLA_GLIDE_FRICTION
            );
        } else if (!player.onGround()) {
            v = new Vec3(
                    v.x * drag / VANILLA_AIR_FRICTION,
                    v.y * drag / VANILLA_VERTICAL_DRAG,
                    v.z * drag / VANILLA_AIR_FRICTION
            );
        }

        // ---- Snap blocks: brake, so momentum can't carry you past the stop distance ----
        if (hookedBlock != null && d > 1.0E-6) {
            Vec3 n = r.scale(1.0 / d);
            double inward = -v.dot(n);
            double allowed = Math.min(reel, Math.max(0.0, d - ropeTarget));

            if (inward > allowed) {
                v = v.add(n.scale(inward - allowed));
            }
        }

        // ---- Gliding: the hook speeds you up along your flight path ----
        if (player.isFallFlying()) {
            double speed = v.length();
            double boosted = Math.min(
                    speed + Config.GRAPPLE_ELYTRA_BOOST.get(),
                    Config.GRAPPLE_ELYTRA_MAX_SPEED.get());

            // Never slows a dive that is already faster than the boost limit
            if (boosted > speed) {
                Vec3 heading = speed > 0.1 ? v.scale(1.0 / speed) : anchor.subtract(center(player)).normalize();
                v = heading.scale(boosted);
            }
        }

        v = capVelocity(player, v);
        player.setDeltaMovement(v);

        turnWithRope(player);
    }

    /**
     * While gliding on a tight rope, works out how to turn the view so it faces the way you are
     * travelling, which carries you round the anchor. Applied every frame in onRenderFrame.
     */
    private static void turnWithRope(LocalPlayer player) {
        double d = center(player).distanceTo(anchor);
        Vec3 v = player.getDeltaMovement();
        double flat = v.horizontalDistance();
        float yawTurn = 0;
        float pitchTurn = 0;

        // Not when slack, and not when moving almost straight up or down (no clear heading)
        if (player.isFallFlying() && d >= ropeLimit - 0.75 && flat > 0.3) {
            float heading = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
            yawTurn = Mth.clamp(Mth.wrapDegrees(heading - player.getYRot()) * VIEW_FOLLOW,
                    -MAX_VIEW_TURN, MAX_VIEW_TURN);

            // Only a share of the climb or dive angle, and never far upward (negative is up)
            double share = ClientConfig.SPEC.isLoaded() ? ClientConfig.ROPE_VIEW_PITCH.get() : 0.3;
            if (share > 0) {
                float climb = (float) -Math.toDegrees(Math.atan2(v.y, flat));
                float wanted = Math.max((float) (climb * share), -MAX_VIEW_UP);
                pitchTurn = (wanted - player.getXRot()) * VIEW_FOLLOW * 0.5F;
            }
        }

        // Ease toward the new rate so the turn starts, changes and stops gently
        viewYawRate += (yawTurn - viewYawRate) * 0.35F;
        viewPitchRate += (pitchTurn - viewPitchRate) * 0.35F;
    }

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (!hooked || player == null || mc.isPaused() || !player.isFallFlying()
                || (ClientConfig.SPEC.isLoaded() && !ClientConfig.ROPE_TURNS_VIEW.get())) {
            return;
        }

        float ticks = event.getPartialTick().getGameTimeDeltaTicks(); // share of a tick this frame covers

        // turn() works like mouse input, which is scaled by 0.15
        player.turn(viewYawRate * ticks / 0.15, viewPitchRate * ticks / 0.15);
    }

    private static double effectiveMaxSpeed() {
        return Config.GRAPPLE_MAX_SPEED.get() * Config.GRAPPLE_SPEED_SCALE.get() * MAX_SPEED_MULT;
    }

    private static Vec3 capVelocity(LocalPlayer player, Vec3 v) {
        double max = player.isFallFlying() ? Math.max(GLIDE_MAX_SPEED, effectiveMaxSpeed()) : effectiveMaxSpeed();
        double speed = v.length();
        if (speed > max && speed > 1.0E-6) {
            return v.scale(max / speed);
        }
        return v;
    }

    private static Vec3 center(LocalPlayer player) {
        return player.position().add(0, player.getBbHeight() * 0.5, 0);
    }

    // --------------------------------------------------------------- targeting

    private static Target findTarget(LocalPlayer player) {
        Level level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        double range = effectiveRange();
        double rangeSq = range * range;
        boolean aimingDown = look.y < AIMING_DOWN_THRESHOLD;

        var blockHit = level.clip(new ClipContext(
                eye, eye.add(look.scale(range)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double blockDistSq = blockHit.getType() == HitResult.Type.BLOCK
                ? blockHit.getLocation().distanceToSqr(eye)
                : rangeSq;

        if (Config.GRAPPLE_MOB_ENABLED.get()) {
            Entity mobTarget = findEntityTarget(level, player, eye, look, range, blockDistSq);
            if (mobTarget != null) {
                lockedPreview = null;
                return new Target(entityAnchor(mobTarget), mobTarget, null);
            }
        }

        BlockPos block = findSnapBlock(player, eye, look, range);
        if (block != null) {
            lockedPreview = null;
            return new Target(snapAnchor(level, block), null, block);
        }

        if (blockHit.getType() == HitResult.Type.BLOCK) {
            lockedPreview = blockHit.getLocation();
            return new Target(lockedPreview, null, null);
        }

        double radius = Config.GRAPPLE_SNAP_RADIUS.get();
        if (radius <= 0) {
            lockedPreview = null;
            return null;
        }

        Vec3 bestCandidate = null;
        double bestScore = Double.MAX_VALUE;

        for (double t = 2.0; t <= range; t += 1.0) {
            Vec3 rayPoint = eye.add(look.scale(t));
            Vec3 candidate = nearestSurfaceForRay(level, eye, look, rayPoint, radius, aimingDown);

            if (candidate == null || !clearLine(level, player, eye, candidate)) {
                continue;
            }

            double score = rayScore(eye, look, candidate);
            if (score < bestScore) {
                bestScore = score;
                bestCandidate = candidate;
            }
        }

        if (lockedPreview != null) {
            boolean stillInRange = lockedPreview.distanceToSqr(eye) <= rangeSq;
            boolean stillClear = stillInRange && clearLine(level, player, eye, lockedPreview);
            boolean stillAllowed = aimingDown
                    || (!isUnwantedSideOrFloor(lockedPreview, eye, look) && !isFarBelowAim(lockedPreview, eye, look));

            if (stillInRange && stillClear && stillAllowed) {
                double lockedScore = rayScore(eye, look, lockedPreview);
                double driftSq = bestCandidate != null ? lockedPreview.distanceToSqr(bestCandidate) : 0.0;

                if (bestCandidate == null
                        || driftSq <= LOCK_MAX_DRIFT_SQ
                        || bestScore >= lockedScore * LOCK_SWITCH_FACTOR) {
                    return new Target(lockedPreview, null, null);
                }
            }
        }

        lockedPreview = bestCandidate;
        return bestCandidate != null ? new Target(bestCandidate, null, null) : null;
    }

    private static Entity findEntityTarget(Level level, LocalPlayer player, Vec3 eye, Vec3 look,
                                           double range, double blockDistSq) {
        double snapRadius = Math.min(Config.GRAPPLE_MOB_SNAP_RADIUS.get(), MOB_MAX_SNAP_RADIUS);

        // The faster you move, the further off your aim a mob can be
        double fullSpeed = Config.GRAPPLE_MOB_SNAP_FULL_SPEED.get();
        double speedBonus = Config.GRAPPLE_MOB_SNAP_SPEED_BONUS.get() * Mth.clamp(
                (currentSpeed(player) - MOB_SNAP_BONUS_START_SPEED) / (fullSpeed - MOB_SNAP_BONUS_START_SPEED),
                0.0, 1.0);
        snapRadius += speedBonus;

        // How far a mob may be, compared with the block under the crosshair (e.g. the floor at its feet)
        double maxBehindBlock = Math.sqrt(blockDistSq + 0.25) + speedBonus;
        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(range)).inflate(snapRadius + 0.5);

        Entity best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(player, searchBox, e ->
                e instanceof LivingEntity && !(e instanceof Player) && e.isAlive() && !e.isSpectator())) {

            Vec3 anchorPos = entityAnchor(entity);
            double distSq = eye.distanceToSqr(anchorPos);
            if (distSq > range * range || distSq > maxBehindBlock * maxBehindBlock) {
                continue;
            }

            AABB inflated = entity.getBoundingBox().inflate(snapRadius);
            Optional<Vec3> clip = inflated.clip(eye, eye.add(look.scale(range)));
            if (clip.isEmpty() && !inflated.contains(eye)) {
                continue;
            }

            if (!clearLine(level, player, eye, anchorPos)) {
                continue;
            }

            double score = rayScore(eye, look, anchorPos);
            if (score < bestScore) {
                bestScore = score;
                best = entity;
            }
        }

        return best;
    }

    /** A block from the config's snapBlocks list (if it can hang, only while hanging). */
    private static boolean isSnapBlock(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()
                || (state.hasProperty(BlockStateProperties.HANGING) && !state.getValue(BlockStateProperties.HANGING))) {
            return false;
        }
        return Config.GRAPPLE_SNAP_BLOCKS.get()
                .contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }

    /** World-space bounds of the block's outline, so modded shapes are aimed at correctly. */
    private static AABB snapBounds(Level level, BlockPos pos) {
        VoxelShape shape = level.getBlockState(pos).getShape(level, pos);
        // Blocks without an outline (or just broken) get a small box in the middle
        return shape.isEmpty() ? new AABB(pos).deflate(0.3) : shape.bounds().move(pos);
    }

    private static Vec3 snapAnchor(Level level, BlockPos pos) {
        return snapBounds(level, pos).getCenter();
    }

    /** True if nothing but the block itself is between the eyes and its middle. */
    private static boolean canSeeBlock(LocalPlayer player, BlockPos block) {
        var hit = player.level().clip(new ClipContext(player.getEyePosition(), snapAnchor(player.level(), block),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(block);
    }

    private static BlockPos findSnapBlock(LocalPlayer player, Vec3 eye, Vec3 look, double range) {
        Vec3 end = eye.add(look.scale(range));
        BlockPos best = null;
        if (Config.GRAPPLE_SNAP_BLOCKS.get().isEmpty()) {
            return best;
        }
        double radius = Config.GRAPPLE_BLOCK_SNAP_RADIUS.get();
        // How many blocks either side of the aim line need checking
        int reach = (int) Math.ceil(radius) + 1;
        double bestScore = Double.MAX_VALUE;

        // Only look at blocks close to the aim line
        for (double t = 0.0; t <= range; t += 1.0) {
            BlockPos origin = BlockPos.containing(eye.add(look.scale(t)));

            for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-reach, -reach, -reach), origin.offset(reach, reach, reach))) {
                if (!isSnapBlock(player.level(), pos)) {
                    continue;
                }

                Vec3 point = snapAnchor(player.level(), pos);
                double score = rayScore(eye, look, point);
                if (score >= bestScore || point.distanceToSqr(eye) > range * range) {
                    continue;
                }

                AABB box = snapBounds(player.level(), pos).inflate(radius);
                if ((box.clip(eye, end).isEmpty() && !box.contains(eye)) || !canSeeBlock(player, pos)) {
                    continue;
                }

                bestScore = score;
                best = pos.immutable();
            }
        }

        return best;
    }

    private static Vec3 nearestSurfaceForRay(Level level, Vec3 eye, Vec3 look, Vec3 rayPoint,
                                             double radius, boolean aimingDown) {
        int reach = (int) Math.ceil(radius);
        BlockPos origin = BlockPos.containing(rayPoint);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        double maxDistSq = radius * radius;

        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    pos.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }

                    VoxelShape shape = state.getCollisionShape(level, pos);
                    if (shape.isEmpty()) {
                        continue;
                    }

                    for (AABB box : shape.toAabbs()) {
                        double cx = Mth.clamp(rayPoint.x, pos.getX() + box.minX, pos.getX() + box.maxX);
                        double cy = Mth.clamp(rayPoint.y, pos.getY() + box.minY, pos.getY() + box.maxY);
                        double cz = Mth.clamp(rayPoint.z, pos.getZ() + box.minZ, pos.getZ() + box.maxZ);

                        if (rayPoint.distanceToSqr(cx, cy, cz) > maxDistSq) {
                            continue;
                        }

                        Vec3 candidate = new Vec3(cx, cy, cz);
                        if (!aimingDown && (isUnwantedSideOrFloor(candidate, eye, look)
                                || isFarBelowAim(candidate, eye, look))) {
                            continue;
                        }

                        double score = rayScore(eye, look, candidate);
                        if (score < bestScore) {
                            bestScore = score;
                            best = candidate;
                        }
                    }
                }
            }
        }

        return best;
    }

    private static boolean isUnwantedSideOrFloor(Vec3 point, Vec3 eye, Vec3 look) {
        Vec3 toPoint = point.subtract(eye);
        double dist = toPoint.length();
        if (dist < 1.5) {
            return true;
        }

        Vec3 dir = toPoint.scale(1.0 / dist);
        double alignment = dir.dot(look);

        if (alignment < 0.72 && dist < 8.0) {
            return true;
        }

        return point.y < eye.y - 1.25 && dir.y < -0.25 && look.y >= AIMING_DOWN_THRESHOLD;
    }

    /** True if the point lies well below the line you are aiming along (i.e. you aren't aiming at it). */
    private static boolean isFarBelowAim(Vec3 point, Vec3 eye, Vec3 look) {
        double proj = point.subtract(eye).dot(look);
        if (proj <= 0) {
            return false;
        }
        Vec3 closestOnRay = eye.add(look.scale(proj));
        return point.y < closestOnRay.y - MAX_SNAP_BELOW_AIM;
    }

    private static double rayScore(Vec3 eye, Vec3 look, Vec3 point) {
        Vec3 toPoint = point.subtract(eye);
        double proj = toPoint.dot(look);
        if (proj <= 1.0) {
            return Double.MAX_VALUE;
        }
        Vec3 closestOnRay = eye.add(look.scale(proj));
        double perpSq = point.distanceToSqr(closestOnRay);
        return perpSq * 2.5 + proj * 0.02;
    }

    private static boolean clearLine(Level level, LocalPlayer player, Vec3 eye, Vec3 point) {
        var hit = level.clip(new ClipContext(
                eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));

        if (hit.getType() == HitResult.Type.MISS) {
            return true;
        }

        return hit.getLocation().distanceToSqr(eye) >= point.distanceToSqr(eye) - 0.04;
    }

    // --------------------------------------------------------------- rendering

    private static int parseHexRgb(String hex, int fallback) {
        if (hex == null) {
            return fallback;
        }
        String cleaned = hex.trim();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        }
        try {
            return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Holds a render type that ignores the depth buffer, so the aim dot is never hidden by snow etc. */
    private static final class OverlayTypes extends RenderType {
        private OverlayTypes() {
            super("grapple_overlay", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS,
                    256, false, false, () -> { }, () -> { });
            throw new IllegalStateException("Not instantiable");
        }

        static final RenderType DOT_ON_TOP = create(
                "foxxboyy_grapple_dot_on_top",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                256,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        // The aim dot is drawn after weather so falling snow/rain can't cover it
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            renderAimDot(event);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (player == null) {
            return;
        }

        skipSwapAnimation(mc);

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        // Partial tick the game uses for normally-ticking entities; used for mob positions
        float entityPartial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        Target targeted = hooked
                ? (hookedEntity != null || hookedBlock != null ? new Target(anchor, hookedEntity, hookedBlock) : null)
                : (preview != null && preview.isMarked() ? preview : null);

        if (hooked || preview == null) {
            dotDisplay = null; // next time the dot appears it starts on its target
        }

        boolean indicatorEnabled = !ClientConfig.SPEC.isLoaded() || ClientConfig.MOB_INDICATOR_ENABLED.get();
        updateMobIndicator(indicatorEnabled ? targeted : null);
        boolean showIndicator = indicatorEnabled && mark != null && markAlpha > 0.0F;

        if (hooked || showIndicator) {
            VertexConsumer consumer = buffers.getBuffer(RenderType.debugQuads());

            poseStack.pushPose();
            poseStack.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f matrix = poseStack.last().pose();

            if (hooked) {
                Vec3 end = hookedEntity != null ? entityAnchor(hookedEntity, entityPartial) : anchor;
                drawRope(consumer, matrix, mc, player, camera, cam, partial, end);
            }

            if (showIndicator) {
                boolean locked = hooked && mark.sameAs(targeted);
                boolean readyToSlice = locked && mark.isEntity() && canSlice(player, mark.entity());
                Vec3 center = mark.isEntity() ? entityAnchor(mark.entity(), entityPartial) : mark.point();
                float width = mark.isEntity() ? mark.entity().getBbWidth()
                        : (float) snapBounds(player.level(), mark.block()).getXsize();
                drawRotatingMobSquare(consumer, matrix, camera, cam, center, width, locked, readyToSlice);
            }

            poseStack.popPose();
            buffers.endBatch(RenderType.debugQuads());
        }
    }

    /**
     * Draws the aim dot in its own pass, with no other buffer open. Asking the buffer source for a
     * second render type while another is still being written flushes the first one, which crashes
     * if anything is drawn into it afterwards.
     */
    private static void renderAimDot(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || hooked || preview == null
                || (ClientConfig.SPEC.isLoaded() && !ClientConfig.DOT_ENABLED.get())) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        float entityPartial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        Vec3 dotPoint = smoothedDotPoint(entityPartial);

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        drawDot(buffers.getBuffer(OverlayTypes.DOT_ON_TOP), poseStack.last().pose(), camera, cam, dotPoint);
        poseStack.popPose();
        buffers.endBatch(OverlayTypes.DOT_ON_TOP);
    }

    private static void drawRotatingMobSquare(VertexConsumer consumer, Matrix4f matrix,
                                              Camera camera, Vec3 cam, Vec3 center, float width,
                                              boolean locked, boolean readyToSlice) {
        Vec3 toCamera = cam.subtract(center);
        double dist = toCamera.length();
        if (dist < 1.0E-4) {
            return;
        }
        toCamera = toCamera.scale(1.0 / dist);
        // Float the frame in front of the mob's body so the mob never hides part of it
        Vec3 drawCenter = center.add(toCamera.scale(width * 0.5 + 0.12));

        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        float minSize = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_MIN_SIZE.get() : 0.45F;
        float widthScale = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_WIDTH_SCALE.get() : 0.72F;
        float thicknessScale = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.MOB_INDICATOR_THICKNESS_SCALE.get() : 0.18F;
        double spinSeconds = ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_SPIN_SECONDS.get() : 2.618;

        float baseSize = Math.max(minSize, width * widthScale);
        float thickness = Math.max(0.02F, baseSize * thicknessScale);

        // One full turn every ~2.6 s. Uses a small, wrapping value: the raw epoch time is far too
        // large for a float / Mth.sin, which collapsed the square to almost zero size.
        float angle = 0.0F;
        if (spinSeconds > 0.0) {
            long periodMs = Math.max(1L, Math.round(spinSeconds * 1000.0));
            angle = (float) ((System.currentTimeMillis() % periodMs) / (double) periodMs * (Math.PI * 2.0));
        }

        float c = Mth.cos(angle);
        float s = Mth.sin(angle);

        float rx = left.x * c + up.x * s;
        float ry = left.y * c + up.y * s;
        float rz = left.z * c + up.z * s;

        float ux = -left.x * s + up.x * c;
        float uy = -left.y * s + up.y * c;
        float uz = -left.z * s + up.z * c;

        int rgb;
        int a;
        if (!locked) {
            rgb = parseHexRgb(ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_AIM_COLOR.get() : "#FFFFFF", 0xFFFFFF);
            a = ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_AIM_ALPHA.get() : 235;
        } else if (readyToSlice) {
            rgb = parseHexRgb(ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_SLICE_COLOR.get() : "#FF4B4B", 0xFF4B4B);
            a = ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_SLICE_ALPHA.get() : 235;
        } else {
            rgb = parseHexRgb(ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_HOOKED_COLOR.get() : "#EBC337", 0xEBC337);
            a = ClientConfig.SPEC.isLoaded() ? ClientConfig.MOB_INDICATOR_HOOKED_ALPHA.get() : 175;
        }
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        a = Math.round(a * markAlpha);

        // Grow-in: the whole frame scales up from nothing (smoothstep). The bars sit inside the
        // outer edge, so thicker lines never make the square itself bigger.
        float ease = markScale * markScale * (3.0F - 2.0F * markScale);
        float h = baseSize * ease;
        float t = thickness * ease;

        // Top and bottom span the full width; left and right fit between them,
        // so the corners aren't drawn twice (which shows up when faded).
        drawBar(consumer, matrix, drawCenter, rx, ry, rz, ux, uy, uz, -h, h, h - t, h, r, g, b, a);
        drawBar(consumer, matrix, drawCenter, rx, ry, rz, ux, uy, uz, -h, h, -h, -h + t, r, g, b, a);
        drawBar(consumer, matrix, drawCenter, rx, ry, rz, ux, uy, uz, -h, -h + t, -h + t, h - t, r, g, b, a);
        drawBar(consumer, matrix, drawCenter, rx, ry, rz, ux, uy, uz, h - t, h, -h + t, h - t, r, g, b, a);
    }

    private static void drawBar(VertexConsumer consumer, Matrix4f matrix, Vec3 center,
                                float rx, float ry, float rz, float ux, float uy, float uz,
                                float u0, float u1, float v0, float v1,
                                int r, int g, int b, int a) {
        float cx = (float) center.x;
        float cy = (float) center.y;
        float cz = (float) center.z;

        float x0 = cx + rx * u0 + ux * v0;
        float y0 = cy + ry * u0 + uy * v0;
        float z0 = cz + rz * u0 + uz * v0;

        float x1 = cx + rx * u1 + ux * v0;
        float y1 = cy + ry * u1 + uy * v0;
        float z1 = cz + rz * u1 + uz * v0;

        float x2 = cx + rx * u1 + ux * v1;
        float y2 = cy + ry * u1 + uy * v1;
        float z2 = cz + rz * u1 + uz * v1;

        float x3 = cx + rx * u0 + ux * v1;
        float y3 = cy + ry * u0 + uy * v1;
        float z3 = cz + rz * u0 + uz * v1;

        vertex(consumer, matrix, x0, y0, z0, r, g, b, a);
        vertex(consumer, matrix, x1, y1, z1, r, g, b, a);
        vertex(consumer, matrix, x2, y2, z2, r, g, b, a);
        vertex(consumer, matrix, x3, y3, z3, r, g, b, a);
    }

    private static void drawDot(VertexConsumer consumer, Matrix4f matrix, Camera camera, Vec3 cam, Vec3 point) {
        Vec3 toCamera = cam.subtract(point).normalize();
        Vec3 center = point.add(toCamera.scale(0.03));

        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        float radius = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.DOT_SIZE.get() : 0.1F;
        int sides = ClientConfig.SPEC.isLoaded() ? ClientConfig.DOT_SIDES.get() : 12;
        int rgb = parseHexRgb(ClientConfig.SPEC.isLoaded() ? ClientConfig.DOT_COLOR.get() : "#EB1E1E", 0xEB1E1E);
        int a = ClientConfig.SPEC.isLoaded() ? ClientConfig.DOT_ALPHA.get() : 255;

        disc(consumer, matrix, center, left, up, radius, sides,
                (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, a);
    }

    private static void disc(VertexConsumer consumer, Matrix4f matrix, Vec3 center,
                             Vector3f left, Vector3f up, float radius, int sides,
                             int r, int g, int b, int a) {
        int count = Math.max(4, sides + (sides % 2));
        float[][] ring = new float[count][];

        for (int i = 0; i < count; i++) {
            float angle = (float) (i * Math.PI * 2.0 / count);
            float c = Mth.cos(angle) * radius;
            float s = Mth.sin(angle) * radius;

            ring[i] = new float[]{
                    (float) center.x + left.x * c + up.x * s,
                    (float) center.y + left.y * c + up.y * s,
                    (float) center.z + left.z * c + up.z * s
            };
        }

        for (int i = 0; i < count; i += 2) {
            float[] p0 = ring[i];
            float[] p1 = ring[(i + 1) % count];
            float[] p2 = ring[(i + 2) % count];

            vertex(consumer, matrix, (float) center.x, (float) center.y, (float) center.z, r, g, b, a);
            vertex(consumer, matrix, p0[0], p0[1], p0[2], r, g, b, a);
            vertex(consumer, matrix, p1[0], p1[1], p1[2], r, g, b, a);
            vertex(consumer, matrix, p2[0], p2[1], p2[2], r, g, b, a);
        }
    }

    private static void drawRope(VertexConsumer consumer, Matrix4f matrix, Minecraft mc,
                                 LocalPlayer player, Camera camera, Vec3 cam, float partial, Vec3 end) {
        Vec3 start = handPosition(mc, player, camera, cam, partial);
        if (end.distanceToSqr(start) < 1.0E-6) {
            return;
        }
        ribbon(consumer, matrix, start, end, cam);
    }

    private static void ribbon(VertexConsumer consumer, Matrix4f matrix, Vec3 from, Vec3 to, Vec3 cam) {
        Vec3 direction = to.subtract(from);
        Vec3 view = from.add(to).scale(0.5).subtract(cam);
        Vec3 side = direction.cross(view);

        if (side.lengthSqr() < 1.0E-12) {
            return;
        }

        float halfWidth = ClientConfig.SPEC.isLoaded() ? (float) ClientConfig.ROPE_HALF_WIDTH.get() : 0.022F;
        int rgb = parseHexRgb(ClientConfig.SPEC.isLoaded() ? ClientConfig.ROPE_COLOR.get() : "#000000", 0x000000);
        int a = ClientConfig.SPEC.isLoaded() ? ClientConfig.ROPE_ALPHA.get() : 255;

        side = side.normalize().scale(halfWidth);

        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        vertex(consumer, matrix, (float) (from.x + side.x), (float) (from.y + side.y), (float) (from.z + side.z), r, g, b, a);
        vertex(consumer, matrix, (float) (from.x - side.x), (float) (from.y - side.y), (float) (from.z - side.z), r, g, b, a);
        vertex(consumer, matrix, (float) (to.x - side.x), (float) (to.y - side.y), (float) (to.z - side.z), r, g, b, a);
        vertex(consumer, matrix, (float) (to.x + side.x), (float) (to.y + side.y), (float) (to.z + side.z), r, g, b, a);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix,
                               float x, float y, float z, int r, int g, int b, int a) {
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, a);
    }

    private static Vec3 handPosition(Minecraft mc, LocalPlayer player, Camera camera, Vec3 cam, float partial) {
        if (mc.options.getCameraType().isFirstPerson()) {
            Vec3 look = player.getViewVector(partial);
            Vector3f left = camera.getLeftVector();
            double side = player.getMainArm() == HumanoidArm.LEFT ? 1.0 : -1.0;

            return cam
                    .add(look.scale(0.55))
                    .add(left.x * side * 0.3, left.y * side * 0.3 - 0.28, left.z * side * 0.3);
        }

        return player.getPosition(partial).add(0, player.getBbHeight() * 0.65, 0);
    }

    // ------------------------------------------------------------------ reset

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        hooked = false;
        hookedEntity = null;
        hookedBlock = null;
        initialAttachSpeed = 0.0;
        ropeLimit = 0;
        ropeTarget = 0;
        preview = null;
        lockedPreview = null;
        previousUseDown = false;
        bufferedSliceUntilMillis = 0L;
        attackLockedUntilRelease = false;
        swapCooldownTicks = 0;
        outOfRangeTicks = 0;
        resetMobIndicator();
        markLastMs = 0L;
        dotDisplay = null;
        dotLastMs = 0L;
        clearPending();
    }
}