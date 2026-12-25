package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
import net.minecraft.world.level.block.Block;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        value = Dist.CLIENT
)
public class GrappleClient {
    private record Target(Vec3 point, Entity entity, BlockPos block) {
        boolean isEntity() {
            return entity != null;
        }

        boolean isMarked() {
            return entity != null || block != null;
        }

        boolean sameAs(Target other) {
            return other != null && entity == other.entity && Objects.equals(block, other.block);
        }
    }

    private record RemoteRope(int targetEntityId, Vec3 anchor) {}

    private static final double MIN_ROPE = 1.5;
    private static final double MOB_PULL_STOP_DISTANCE = 0.3;
    private static final double GRAPPLE_SLICE_MAX_DISTANCE = 2.6;
    private static final double MAX_GRAPPLE_DISTANCE = 28.0;

    private static final double SLICE_MIN_LOOK_DOT = 0.35;

    private static final long SLICE_BUFFER_MS = 180L;

    private static final double PULL_SPEED_MULT = 0.65;
    private static final double MAX_SPEED_MULT = 0.65;

    private static final double VANILLA_AIR_FRICTION = 0.91;
    private static final double VANILLA_VERTICAL_DRAG = 0.98;
    private static final double VANILLA_WATER_FRICTION = 0.80;

    private static final int MIN_DELAY_TICKS = 1;
    private static final int MAX_DELAY_TICKS = 7;
    private static final double BLOCKS_PER_DELAY_TICK = 6.0;

    private static final double AIMING_DOWN_THRESHOLD = -0.35;

    private static final double MOB_MAX_SNAP_RADIUS = 0.35;

    private static final double MOB_SNAP_BONUS_START_SPEED = 0.3;

    private static final double GLIDE_MAX_SPEED = 4.0;
    private static final double VANILLA_GLIDE_FRICTION = 0.99;
    private static final float VIEW_FOLLOW = 0.2F;
    private static final float MAX_VIEW_TURN = 10.0F;
    private static final float MAX_VIEW_UP = 15.0F;

    private static final double MAX_SNAP_BELOW_AIM = 0.5;

    private static boolean hooked = false;
    private static int hookedTicks;
    private static final int LIFT_TICKS = 10;
    private static final double SWING_SPEED = 0.35;
    private static Vec3 anchor = Vec3.ZERO;
    private static Vec3 anchorRaw = Vec3.ZERO;
    private static Vec3 anchorCarry = Vec3.ZERO;
    private static Entity hookedEntity = null;
    private static BlockPos hookedBlock = null;
    private static double ropeLimit = 0;
    private static float viewYawRate = 0;
    private static float viewPitchRate = 0;
    private static double ropeTarget = 0;
    private static double initialAttachSpeed = 0.0;
    private static final double FREE_SPIN_SPEED = 0.15;
    private static double lastSpin = -1.0;

    private static final Map<Integer, RemoteRope> REMOTE_ROPES = new HashMap<>();

    private static boolean pendingHook = false;
    private static int pendingDelayTicks = 0;
    private static Target pendingTarget = null;

    private static Target preview = null;
    private static Vec3 lockedPreview = null;
    private static boolean previousUseDown = false;

    private static long bufferedSliceUntilMillis = 0L;
    private static boolean attackLockedUntilRelease = false;

    private static boolean wasSliceReady = false;
    private static long lastSliceReadySoundMs = 0L;
    private static final long SLICE_READY_SOUND_COOLDOWN_MS = 250L;

    private static final int SWORD_GRACE_TICKS = 6;
    private static final int SWAP_REQUEST_COOLDOWN_TICKS = 5;
    private static int swapCooldownTicks = 0;
    private static int outOfRangeTicks = 0;

    private static int refireTicks = 0;
    private static int charges = GrappleStyle.TF_CHARGES;
    private static int rechargeTicks = 0;
    private static boolean previousJumpDown = false;
    private static boolean jumpBoostUsed = false;
    private static int hiddenTicks = 0;

    private static boolean configLoaded() {
        return Config.SPEC.isLoaded();
    }

    private static boolean clientConfigLoaded() {
        return ClientConfig.SPEC.isLoaded();
    }

    static int charges() {
        return charges;
    }

    static int rechargeTicks() {
        return rechargeTicks;
    }

    static boolean isHooked() {
        return hooked;
    }

    static Entity getHookedMob() {
        return hooked && hookedEntity != null && hookedEntity.isAlive() ? hookedEntity : null;
    }

    public static boolean holdingHook(Player player) {
        return player != null && (isHookKind(player.getMainHandItem()) || hookInOffhand(player) || bareHanded(player));
    }

    /** In the Spider-Man preset an empty off hand shoots the rope too, whatever the main hand holds. */
    private static boolean bareHanded(Player player) {
        return Config.SPEC.isLoaded() && Config.mode() == MovementMode.SPIDERMAN
                && !isHookKind(player.getMainHandItem()) && player.getOffhandItem().isEmpty();
    }

    /** In the Spider-Man preset the katana is the sword, not the grapple, and it can still slice. */
    static boolean spiderKatana(Player player) {
        return Config.SPEC.isLoaded() && Config.mode() == MovementMode.SPIDERMAN
                && player.getMainHandItem().is(ModItems.ATTACK_KATANA);
    }

    /** Whether a use click belongs to the block or mob in reach, not to a bare-handed rope. */
    private static boolean reaching(Minecraft mc, LocalPlayer player) {
        return bareHanded(player) && mc.hitResult != null
                && mc.hitResult.getType() != net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** The off hand hook grapples but never slices. A hook in the main hand comes first. */
    public static boolean hookInOffhand(Player player) {
        return !isHookKind(player.getMainHandItem())
                && player.getOffhandItem().getItem() instanceof ModItems.GrappleItem;
    }

    public static HumanoidArm ropeArm(Player player) {
        // A gun keeps the main hand, so the other one holds the rope
        return hookInOffhand(player) || bareHanded(player) || GunCompat.holdingGun(player)
                ? player.getMainArm().getOpposite() : player.getMainArm();
    }

    public static boolean isRemotePlayerHooked(int playerId) {
        return REMOTE_ROPES.containsKey(playerId);
    }

    public static void updateRemoteRope(int playerId, boolean isHooked, int targetEntityId,
                                        double x, double y, double z) {
        LocalPlayer local = Minecraft.getInstance().player;
        if (local != null && playerId == local.getId()) {
            if (!isHooked) {
                clearPending();
                if (hooked) {
                    release(local);
                }
            }
            return;
        }
        if (isHooked) {
            REMOTE_ROPES.put(playerId, new RemoteRope(targetEntityId, new Vec3(x, y, z)));
        } else {
            REMOTE_ROPES.remove(playerId);
        }
    }

    private static boolean canTargetEntity(LocalPlayer player, Entity entity) {
        if (!(entity instanceof LivingEntity) || entity == player
                || !entity.isAlive() || entity.isSpectator()) {
            return false;
        }

        if (entity instanceof Player targetPlayer) {
            if (!Config.GRAPPLE_PLAYER_ENABLED.get()) {
                return false;
            }

            if (isRemotePlayerHooked(targetPlayer.getId())) {
                return false;
            }

            return true;
        }

        return Config.GRAPPLE_MOB_ENABLED.get();
    }

    private static boolean isLookingAtTarget(LocalPlayer player, Entity target) {
        Vec3 toTarget = entityAnchor(target).subtract(player.getEyePosition());
        double lenSq = toTarget.lengthSqr();
        if (lenSq < 1.0E-6) {
            return true;
        }
        Vec3 look = player.getLookAngle().normalize();
        return look.dot(toTarget.scale(1.0 / Math.sqrt(lenSq))) >= SLICE_MIN_LOOK_DOT;
    }

    private static final Map<Entity, Long> LAST_SLICED = new java.util.WeakHashMap<>();

    private static boolean coolingDown(Entity target) {
        Long last = LAST_SLICED.get(target);
        return last != null && target.level().getGameTime() - last
                < Math.round(Config.GRAPPLE_SLICE_COOLDOWN_SECONDS.get() * 20.0);
    }

    public static boolean canSlice(LocalPlayer player, Entity target) {
        if (player == null || target == null || !target.isAlive() || !configLoaded()
                || GrappleStyle.current() != GrappleStyle.KATANA || !isHookKind(player.getMainHandItem()) && !spiderKatana(player) || coolingDown(target)) {
            return false;
        }
        if (center(player).distanceToSqr(entityAnchor(target)) > GRAPPLE_SLICE_MAX_DISTANCE * GRAPPLE_SLICE_MAX_DISTANCE) {
            return false;
        }
        return isLookingAtTarget(player, target) && currentSpeed(player) >= Config.GRAPPLE_SLICE_MIN_SPEED.get();
    }

    @SubscribeEvent
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || !configLoaded() || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        // With the hook in the off hand, the main hand's item keeps its own use
        if (player != null && holdingHook(player)
                // Bare-handed, the click is only taken when there is something to shoot at
                && (!bareHanded(player) || hooked || pendingHook
                        || preview != null && !reaching(Minecraft.getInstance(), player))
                && (!hookInOffhand(player) && !bareHanded(player) || event.getHand() == InteractionHand.OFF_HAND)) {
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

        if (held.getItem() instanceof ModItems.GrappleItem) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }

        // Spider-Man's katana only takes the click when it can slice; otherwise it's a normal attack
        boolean slicing = configLoaded() && spiderKatana(player) && hooked && hookedEntity != null
                && canSlice(player, hookedEntity);
        if (!slicing && (!GrappleSwordSwap.isSliceSword(held) || !configLoaded() || !Config.GRAPPLE_ENABLED.get())) {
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

        LAST_SLICED.put(target, target.level().getGameTime());
        GrapplePackets.GrappleSlicePacket.send(target.getId(), speed);
        release(player);
    }

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }

        skipSwapAnimation(mc, player);

        if (GrappleSwordSwap.isSliceSword(player.getMainHandItem())) {
            while (mc.options.keyDrop.consumeClick()) {
            }
        }
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !configLoaded() || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }

        if (swapCooldownTicks > 0) {
            swapCooldownTicks--;
        }
        if (refireTicks > 0) {
            refireTicks--;
        }
        if (!mc.isPaused() && charges < GrappleStyle.TF_CHARGES
                && ++rechargeTicks >= GrappleStyle.TF_RECHARGE_TICKS) {
            charges++;
            rechargeTicks = 0;
            if (GrappleStyle.current() == GrappleStyle.TITANFALL) {
                player.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.6F);
            }
        }
        if (!mc.options.keyAttack.isDown()) {
            attackLockedUntilRelease = false;
        }

        boolean useDown = mc.options.keyUse.isDown() && !CoverClient.active();
        boolean holdingSword = GrappleSwordSwap.isSliceSword(player.getMainHandItem());

        if (!holdingHook(player)) {
            preview = null;
            lockedPreview = null;
            wasSliceReady = false;
            clearPending();
            if (hooked) {
                release(player);
            }
            previousUseDown = useDown;
            return;
        }

        GrappleStyle style = GrappleStyle.current();
        boolean tapToFire = style == GrappleStyle.TITANFALL;

        if (hooked) {
            if (tapToFire ? useDown && !previousUseDown : !useDown) {
                release(player);
            } else if (hookedEntity != null) {
                boolean sliceReady = canSlice(player, hookedEntity);

                if (sliceReady && !wasSliceReady) {
                    long now = System.currentTimeMillis();
                    if (now - lastSliceReadySoundMs >= SLICE_READY_SOUND_COOLDOWN_MS) {
                        lastSliceReadySoundMs = now;
                        player.playNotifySound(SoundEvents.ARMOR_EQUIP_CHAIN.value(), SoundSource.PLAYERS, 0.9F, 1.35F);
                    }
                }
                wasSliceReady = sliceReady;

                if (sliceReady) {
                    if (System.currentTimeMillis() < bufferedSliceUntilMillis) {
                        triggerSlice(player, hookedEntity);
                    } else {
                        outOfRangeTicks = 0;
                        if (!holdingSword && !spiderKatana(player)) {
                            requestSwap(player, true);
                        }
                    }
                } else if (holdingSword && ++outOfRangeTicks > SWORD_GRACE_TICKS) {
                    requestSwap(player, false);
                }
            } else {
                wasSliceReady = false;
            }
        } else if (pendingHook) {
            if ((!useDown && !tapToFire) || pendingTarget == null || !isTargetValid(player, pendingTarget)) {
                clearPending();
            } else if (--pendingDelayTicks <= 0) {
                attach(player, pendingTarget);
            }
        } else {
            boolean fire = useDown && !previousUseDown && preview != null && refireTicks == 0
                    && !reaching(mc, player);
            if (fire && tapToFire) {
                if (charges > 0) {
                    charges--;
                } else {
                    fire = false;
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                            "foxxboyysmovementmechanics.grapple.recharging"), true);
                }
            }
            if (fire) {
                Vec3 p = preview.isEntity() ? entityAnchor(preview.entity())
                        : SableCompat.toWorld(player.level(), preview.point());
                pendingHook = true;
                pendingTarget = preview;
                pendingDelayTicks = computeHookDelayTicks(center(player).distanceTo(p));
            }
        }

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
        GrapplePackets.GrappleSwapPacket.send(toSword, currentSpeed(player));
    }

    private static void updatePreview(Minecraft mc, LocalPlayer player, Camera camera, float partial) {
        if (hooked || pendingHook) {
            return;
        }
        if (!configLoaded() || !Config.GRAPPLE_ENABLED.get() || !holdingHook(player)) {
            preview = null;
            return;
        }

        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        Vec3 eye = firstPerson ? camera.getPosition() : player.getEyePosition(partial);
        Vec3 look = firstPerson ? new Vec3(camera.getLookVector()) : player.getViewVector(partial);

        Level level = player.level();
        var hit = level.clip(new ClipContext(eye, eye.add(look.scale(effectiveRange())),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK && SableCompat.onSubLevel(level, hit.getLocation())) {
            Vec3 drawn = SableCompat.toRender(level, hit.getLocation(), partial);
            eye = eye.subtract(drawn.subtract(SableCompat.toWorld(level, hit.getLocation())));
        }

        Target found = findTarget(player, eye, look);
        preview = found != null && inFront(player, found) ? found : null;
    }

    /** Aim assist, the third person camera and turning mid-shot must not send the rope backwards. */
    private static boolean inFront(LocalPlayer player, Target target) {
        Vec3 point = target.isEntity() ? entityAnchor(target.entity())
                : SableCompat.toWorld(player.level(), target.point());
        return point.subtract(player.getEyePosition()).dot(player.getViewVector(1.0F)) > 0.0;
    }

    private static Target mark = null;
    private static float markScale = 0.0F;
    private static float markAlpha = 0.0F;
    private static long markLastMs = 0L;

    private static void resetMobIndicator() {
        mark = null;
        markScale = 0.0F;
        markAlpha = 0.0F;
    }

    private static void updateMobIndicator(Target targeted) {
        long now = System.currentTimeMillis();
        float dt = markLastMs == 0L ? 0.0F : Mth.clamp((now - markLastMs) / 1000.0F, 0.0F, 0.1F);
        markLastMs = now;

        if (mark != null && mark.isEntity() && mark.entity().level() != Minecraft.getInstance().level) {
            resetMobIndicator();
        }

        Target wanted = targeted != null && (!targeted.isEntity() || targeted.entity().isAlive()) ? targeted : null;

        float growSec = clientConfigLoaded() ? (float) ClientConfig.MOB_INDICATOR_GROW_SECONDS.get() : 0.18F;
        float fadeInSec = clientConfigLoaded() ? (float) ClientConfig.MOB_INDICATOR_FADE_IN_SECONDS.get() : 0.12F;
        float fadeOutSec = clientConfigLoaded() ? (float) ClientConfig.MOB_INDICATOR_FADE_OUT_SECONDS.get() : 0.25F;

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

    private static final Logger LOGGER = LogUtils.getLogger();
    private static Field rendererField;
    private static Field mainHandItemField;
    private static boolean swapAnimationFixBroken = false;

    static boolean isHookKind(ItemStack stack) {
        return stack.getItem() instanceof ModItems.GrappleItem || GrappleSwordSwap.isSliceSword(stack);
    }

    private static void skipSwapAnimation(Minecraft mc, LocalPlayer player) {
        if (swapAnimationFixBroken) {
            return;
        }

        ItemStack current = player.getMainHandItem();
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
                    if ("mainHandItem".equals(f.getName())) {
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

    private static boolean isHookedEntityValid(LocalPlayer player) {
        if (hookedEntity == null) {
            return true;
        }
        if (!hookedEntity.isAlive() || hookedEntity.isRemoved() || hookedEntity.level() != player.level()) {
            return false;
        }
        if (hookedEntity instanceof Player targetPlayer && isRemotePlayerHooked(targetPlayer.getId())) {
            return false;
        }
        double maxRange = effectiveRange() * 1.35;
        return player.getEyePosition().distanceToSqr(entityAnchor(hookedEntity)) <= maxRange * maxRange;
    }

    private static Vec3 entityAnchor(Entity entity) {
        return SableCompat.toWorld(entity.level(), entity.position().add(0, entity.getBbHeight() * 0.55, 0));
    }

    private static Vec3 entityAnchor(Entity entity, float partial) {
        double x = Mth.lerp((double) partial, entity.xOld, entity.getX());
        double y = Mth.lerp((double) partial, entity.yOld, entity.getY());
        double z = Mth.lerp((double) partial, entity.zOld, entity.getZ());
        return SableCompat.toRender(entity.level(), new Vec3(x, y + entity.getBbHeight() * 0.55, z), partial);
    }

    private static int computeHookDelayTicks(double distance) {
        GrappleStyle style = GrappleStyle.current();
        if (style != GrappleStyle.KATANA) {
            double speed = style == GrappleStyle.TF2 ? GrappleStyle.TF2_HOOK_SPEED : GrappleStyle.TF_HOOK_SPEED;
            return Math.max(1, (int) Math.ceil(distance / speed));
        }
        return Mth.clamp((int) Math.ceil(distance / BLOCKS_PER_DELAY_TICK), MIN_DELAY_TICKS, MAX_DELAY_TICKS);
    }

    private static boolean isTargetValid(LocalPlayer player, Target target) {
        Vec3 point = target.isEntity() ? entityAnchor(target.entity()) : target.point();
        double maxRange = effectiveRange();
        Vec3 eye = player.getEyePosition();
        if (SableCompat.isOrphaned(player.level(), point)
                || SableCompat.toWorld(player.level(), point).distanceToSqr(eye) > maxRange * maxRange) {
            return false;
        }
        if (!inFront(player, target)) {
            return false;
        }
        if (target.isEntity() && (!canTargetEntity(player, target.entity()) || target.entity().isRemoved())) {
            return false;
        }
        if (target.block() != null) {
            return isSnapBlock(player.level(), target.block()) && canSeeBlock(player, target.block());
        }
        return clearLine(player.level(), player, eye, point);
    }

    private static double effectiveRange() {
        if (GrappleStyle.current() == GrappleStyle.TF2) {
            return GrappleStyle.TF2_RANGE;
        }
        return Math.min(Config.GRAPPLE_RANGE.get(), MAX_GRAPPLE_DISTANCE);
    }

    private static void clearPending() {
        pendingHook = false;
        pendingDelayTicks = 0;
        pendingTarget = null;
    }

    private static void attach(LocalPlayer player, Target target) {
        lastSpin = -1.0;
        Vec3 raw = target.isEntity() ? entityAnchor(target.entity()) : target.point();
        Vec3 point = SableCompat.toWorld(player.level(), raw);
        double distance = center(player).distanceTo(point);

        hookedEntity = target.entity();
        hookedBlock = target.block();
        anchor = point;
        anchorRaw = raw;
        anchorCarry = Vec3.ZERO;
        double armorMult = ArmorMomentum.buildUpMultiplier(player);
        initialAttachSpeed = Math.min(player.getDeltaMovement().length(), effectiveMaxSpeed(armorMult));
        ropeLimit = distance;
        if (hookedBlock != null) {
            ropeTarget = Math.min(distance, Config.GRAPPLE_BLOCK_STOP_DISTANCE.get());
        } else if (hookedEntity != null) {
            ropeTarget = Math.min(distance, MOB_PULL_STOP_DISTANCE);
        } else {
            ropeTarget = Math.min(distance, Math.max(distance * Config.GRAPPLE_ROPE_FACTOR.get(), MIN_ROPE));
        }
        hooked = true;
        hookedTicks = 0;
        previousJumpDown = Minecraft.getInstance().options.keyJump.isDown();
        jumpBoostUsed = false;
        hiddenTicks = 0;
        wasSliceReady = false;
        viewYawRate = 0;
        viewPitchRate = 0;
        preview = null;
        lockedPreview = null;
        clearPending();

        int targetId = hookedEntity != null ? hookedEntity.getId() : -1;
        GrapplePackets.GrappleRopePacket.sendHooked(targetId, anchorRaw.x, anchorRaw.y, anchorRaw.z);
    }

    private static void release(LocalPlayer player) {
        if (hooked) {
            GrapplePackets.GrappleRopePacket.sendReleased();
            if (GrappleStyle.current() == GrappleStyle.TF2) {
                refireTicks = GrappleStyle.TF2_REFIRE_TICKS;
            }
        }

        hooked = false;
        hookedEntity = null;
        hookedBlock = null;
        initialAttachSpeed = 0.0;
        ropeLimit = 0;
        ropeTarget = 0;
        lockedPreview = null;
        bufferedSliceUntilMillis = 0L;
        wasSliceReady = false;
        clearPending();

        double armorMult = ArmorMomentum.buildUpMultiplier(player);

        Vec3 v = GrappleStyle.current() == GrappleStyle.KATANA
                ? capVelocity(player, player.getDeltaMovement().subtract(anchorCarry), armorMult).add(anchorCarry)
                : player.getDeltaMovement();
        anchorCarry = Vec3.ZERO;
        player.setDeltaMovement(v);
        if (!player.isFallFlying()) {
            SlideClient.carryMomentum(v);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!hooked || !(event.getEntity() instanceof LocalPlayer player) || !configLoaded()) {
            return;
        }

        if (hookedEntity != null) {
            if (!isHookedEntityValid(player)) {
                release(player);
                return;
            }
            anchor = entityAnchor(hookedEntity);
            anchorRaw = anchor;
            ropeTarget = Math.min(ropeLimit, MOB_PULL_STOP_DISTANCE);
        }

        if (hookedBlock != null && !isSnapBlock(player.level(), hookedBlock)) {
            release(player);
            return;
        }

        anchorCarry = Vec3.ZERO;
        if (hookedEntity == null) {
            if (SableCompat.isOrphaned(player.level(), anchorRaw)) {
                release(player);
                return;
            }
            if (SableCompat.onSubLevel(player.level(), anchorRaw)) {
                Vec3 moved = SableCompat.toWorld(player.level(), anchorRaw);
                Vec3 step = moved.subtract(anchor);
                anchor = moved;
                if (step.lengthSqr() < 64.0) {
                    anchorCarry = step;
                }
            }
        }

        player.fallDistance = 0;

        hookedTicks++;
        GrappleStyle style = GrappleStyle.current();
        boolean pulling = hookedTicks <= LIFT_TICKS
                || (style == GrappleStyle.KATANA && ropeLimit > ropeTarget + 1.0E-6);

        skipGroundFriction(player, style, pulling);

        if (style != GrappleStyle.KATANA) {
            pull(player, style);
            return;
        }

        double armorMult = ArmorMomentum.buildUpMultiplier(player);
        double speedScale = Config.GRAPPLE_SPEED_SCALE.get();
        double velocityBoost = 1.0 + initialAttachSpeed * Config.GRAPPLE_INITIAL_VELOCITY_WEIGHT.get() * 0.5 * armorMult;
        double reel = Config.GRAPPLE_REEL_SPEED.get() * speedScale * PULL_SPEED_MULT * armorMult
                * (hookedBlock != null ? Config.GRAPPLE_BLOCK_PULL_SPEED.get() : velocityBoost);
        boolean reeling = ropeLimit > ropeTarget + 1.0E-6;

        if (reeling) {
            ropeLimit = Math.max(ropeTarget, ropeLimit - reel);
        }

        Vec3 r = center(player).subtract(anchor);
        double d = r.length();

        if (d > ropeLimit + 1.0E-4 && d > 1.0E-6) {
            player.move(MoverType.SELF, r.scale((ropeLimit - d) / d));
        }

        Vec3 v = player.getDeltaMovement();
        if (!player.onGround()) {
            v = v.add(anchorCarry.multiply(
                    1.0 - VANILLA_AIR_FRICTION, 1.0 - VANILLA_VERTICAL_DRAG, 1.0 - VANILLA_AIR_FRICTION));
        }
        v = v.subtract(anchorCarry);
        r = center(player).subtract(anchor);
        d = r.length();

        if (d > 1.0E-6) {
            Vec3 n = r.scale(1.0 / d);
            double radial = v.dot(n);

            if (player.isFallFlying() && radial > 0 && (reeling || d >= ropeLimit - 0.05)) {
                Vec3 along = v.subtract(n.scale(radial));
                double inward = reeling ? reel : 0.0;
                double keep = Math.sqrt(Math.max(0.0, v.lengthSqr() - inward * inward));
                v = along.lengthSqr() > 1.0E-6
                        ? along.normalize().scale(keep).subtract(n.scale(inward))
                        : n.scale(-inward);
            } else if (reeling) {
                if (radial > -reel) {
                    v = v.subtract(n.scale(radial + reel));
                }
            } else if (d >= ropeLimit - 0.05 && radial > 0) {
                v = v.subtract(n.scale(radial));
            }
        }

        double drag = Config.GRAPPLE_DRAG.get();
        if (player.isInWater()) {
            v = v.scale(drag / VANILLA_WATER_FRICTION);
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

        if (hookedBlock != null && d > 1.0E-6) {
            Vec3 n = r.scale(1.0 / d);
            double inward = -v.dot(n);
            double allowed = Math.min(reel, Math.max(0.0, d - ropeTarget));
            if (inward > allowed) {
                v = v.add(n.scale(inward - allowed));
            }
        }

        if (player.isFallFlying()) {
            double speed = v.length();
            double boosted = Math.min(
                    speed + Config.GRAPPLE_ELYTRA_BOOST.get() * armorMult,
                    Config.GRAPPLE_ELYTRA_MAX_SPEED.get() * armorMult
            );
            if (boosted > speed) {
                Vec3 heading = speed > 0.1 ? v.scale(1.0 / speed) : anchor.subtract(center(player)).normalize();
                v = heading.scale(boosted);
            }
        }

        v = limitSpin(player, capVelocity(player, v, armorMult));
        player.setDeltaMovement(v.add(anchorCarry));
        turnWithRope(player);
    }

    /**
     * Stops circling around the anchor from building up speed. A real rope can't add spin around
     * the vertical axis (radius * sideways speed), so that value may shrink but never grow.
     * Back and forth swings pass under the anchor, have no spin, and can still be pumped.
     */
    private static Vec3 limitSpin(LocalPlayer player, Vec3 v) {
        if (player.onGround() || player.isInWater()) {
            lastSpin = -1.0;
            return v;
        }
        Vec3 r = center(player).subtract(anchor);
        double radius = r.horizontalDistance();
        if (radius < 1.0E-3) {
            return v;
        }
        double tx = -r.z / radius;
        double tz = r.x / radius;
        double sideways = v.x * tx + v.z * tz;
        if (lastSpin >= 0) {
            double allowed = Math.max(lastSpin / radius, FREE_SPIN_SPEED);
            if (Math.abs(sideways) > allowed) {
                double excess = sideways - Math.copySign(allowed, sideways);
                v = v.subtract(tx * excess, 0, tz * excess);
                sideways -= excess;
            }
        }
        lastSpin = Math.abs(sideways) * radius;
        return v;
    }

    private static void skipGroundFriction(LocalPlayer player, GrappleStyle style, boolean pulling) {
        if (!player.onGround() || player.isInWater() || player.isFallFlying()) {
            return;
        }
        if (!pulling && player.getDeltaMovement().horizontalDistance() < SWING_SPEED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();

        if (style == GrappleStyle.KATANA && mc.screen == null && mc.options.keyJump.isDown()) {
            player.jumpFromGround();
        }

        player.setOnGround(false);
    }

    private static void pull(LocalPlayer player, GrappleStyle style) {
        Minecraft mc = Minecraft.getInstance();
        boolean jumpDown = mc.screen == null && mc.options.keyJump.isDown();
        boolean jumpPressed = jumpDown && !previousJumpDown;
        previousJumpDown = jumpDown;

        Vec3 toAnchor = anchor.subtract(center(player));

        if (style == GrappleStyle.TF2) {
            if (jumpPressed) {
                release(player);
                Vec3 v = player.getDeltaMovement();
                v = new Vec3(v.x, Math.max(v.y, GrappleStyle.TF2_JUMP_OFF), v.z);
                player.setDeltaMovement(v);
                SlideClient.carryMomentum(v);
                return;
            }

            player.setDeltaMovement(GrappleStyle.tf2Velocity(toAnchor).add(anchorCarry));
            return;
        }

        boolean visible = hookedEntity != null || hookedBlock != null
                || clearLine(player.level(), player, player.getEyePosition(), anchorRaw);
        hiddenTicks = visible ? 0 : hiddenTicks + 1;
        double d = toAnchor.length();
        if (d < 1.5 || hiddenTicks > 5 || (player.horizontalCollision && d < 2.5)) {
            release(player);
            return;
        }

        Vec3 v = GrappleStyle.titanfallVelocity(player,
                player.getDeltaMovement().subtract(anchorCarry), toAnchor);
        if (jumpPressed && !jumpBoostUsed) {
            jumpBoostUsed = true;
            v = new Vec3(v.x, Math.max(v.y, 0) + GrappleStyle.TF_JUMP_BOOST, v.z);
        }
        player.setDeltaMovement(v.add(anchorCarry));
    }

    private static void turnWithRope(LocalPlayer player) {
        double d = center(player).distanceTo(anchor);
        Vec3 v = player.getDeltaMovement();
        double flat = v.horizontalDistance();
        float yawTurn = 0;
        float pitchTurn = 0;

        if (player.isFallFlying() && d >= ropeLimit - 0.75 && flat > 0.3) {
            float heading = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
            yawTurn = Mth.clamp(Mth.wrapDegrees(heading - player.getYRot()) * VIEW_FOLLOW,
                    -MAX_VIEW_TURN, MAX_VIEW_TURN);

            double share = clientConfigLoaded() ? ClientConfig.ROPE_VIEW_PITCH.get() : 0.3;
            if (share > 0) {
                float climb = (float) -Math.toDegrees(Math.atan2(v.y, flat));
                float wanted = Math.max((float) (climb * share), -MAX_VIEW_UP);
                pitchTurn = (wanted - player.getXRot()) * VIEW_FOLLOW * 0.5F;
            }
        }

        viewYawRate += (yawTurn - viewYawRate) * 0.35F;
        viewPitchRate += (pitchTurn - viewPitchRate) * 0.35F;
    }

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (!hooked || player == null || mc.isPaused() || !player.isFallFlying()
                || (clientConfigLoaded() && !ClientConfig.ROPE_TURNS_VIEW.get())) {
            return;
        }

        float ticks = event.getPartialTick().getGameTimeDeltaTicks();
        player.turn(viewYawRate * ticks / 0.15, viewPitchRate * ticks / 0.15);
    }

    private static double effectiveMaxSpeed(double armorMult) {
        return Config.GRAPPLE_MAX_SPEED.get() * Config.GRAPPLE_SPEED_SCALE.get() * MAX_SPEED_MULT * armorMult;
    }

    private static Vec3 capVelocity(LocalPlayer player, Vec3 v, double armorMult) {
        double max = player.isFallFlying()
                ? Math.max(GLIDE_MAX_SPEED * armorMult, effectiveMaxSpeed(armorMult))
                : effectiveMaxSpeed(armorMult);
        double speed = v.length();
        return speed > max && speed > 1.0E-6 ? v.scale(max / speed) : v;
    }

    private static Vec3 center(LocalPlayer player) {
        return player.position().add(0, player.getBbHeight() * 0.5, 0);
    }

    private static Target findTarget(LocalPlayer player, Vec3 eye, Vec3 look) {
        Level level = player.level();
        double range = effectiveRange();
        double rangeSq = range * range;
        boolean aimingDown = look.y < AIMING_DOWN_THRESHOLD;

        var blockHit = level.clip(new ClipContext(
                eye, eye.add(look.scale(range)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double blockDistSq = blockHit.getType() == HitResult.Type.BLOCK
                ? SableCompat.toWorld(level, blockHit.getLocation()).distanceToSqr(eye)
                : rangeSq;

        if (Config.GRAPPLE_MOB_ENABLED.get() || Config.GRAPPLE_PLAYER_ENABLED.get()) {
            Entity entityTarget = findEntityTarget(level, player, eye, look, range, blockDistSq);
            if (entityTarget != null) {
                lockedPreview = null;
                return new Target(entityAnchor(entityTarget), entityTarget, null);
            }
        }

        if (GrappleStyle.current() != GrappleStyle.KATANA) {
            lockedPreview = null;
            return blockHit.getType() == HitResult.Type.BLOCK
                    && !isNoHookBlock(level.getBlockState(blockHit.getBlockPos()))
                    ? new Target(blockHit.getLocation(), null, null) : null;
        }

        BlockPos block = findSnapBlock(player, eye, look, range);
        if (block != null) {
            lockedPreview = null;
            return new Target(snapAnchor(level, block), null, block);
        }

        if (blockHit.getType() == HitResult.Type.BLOCK) {
            if (isNoHookBlock(level.getBlockState(blockHit.getBlockPos()))) {
                lockedPreview = nearestHookable(level, player, eye, blockHit.getLocation(), range);
                return lockedPreview != null ? pointTarget(player, lockedPreview) : null;
            }
            lockedPreview = blockHit.getLocation();
            return pointTarget(player, lockedPreview);
        }

        double radius = Config.GRAPPLE_SNAP_RADIUS.get();
        if (radius <= 0) {
            lockedPreview = null;
            return null;
        }

        Vec3 bestCandidate = null;
        double bestScore = Double.MAX_VALUE;

        AABB searchArea = new AABB(eye, eye.add(look.scale(range))).inflate(radius + 1.0);

        for (SableCompat.Space space : SableCompat.spaces(level, searchArea)) {
            Vec3 localEye = space.point(eye);
            Vec3 localLook = space.direction(look);

            for (double t = 2.0; t <= range; t += 1.0) {
                Vec3 rayPoint = localEye.add(localLook.scale(t));
                Vec3 candidate = nearestSurfaceForRay(level, eye, look, localEye, localLook, rayPoint, radius, range, aimingDown);

                if (candidate == null) {
                    continue;
                }

                double score = rayScore(eye, look, SableCompat.toWorld(level, candidate));
                if (score < bestScore && clearLine(level, player, eye, candidate)) {
                    bestScore = score;
                    bestCandidate = candidate;
                }
            }
        }

        lockedPreview = bestCandidate;
        return bestCandidate != null ? pointTarget(player, bestCandidate) : null;
    }

    private static Target pointTarget(LocalPlayer player, Vec3 point) {
        Level level = player.level();
        double range = effectiveRange();

        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(point.x - 1.0E-4, point.y - 1.0E-4, point.z - 1.0E-4),
                BlockPos.containing(point.x + 1.0E-4, point.y + 1.0E-4, point.z + 1.0E-4))) {
            if (!isSnapBlock(level, pos)) {
                continue;
            }
            Vec3 center = snapAnchor(level, pos);
            if (SableCompat.toWorld(level, center).distanceToSqr(player.getEyePosition()) <= range * range
                    && canSeeBlock(player, pos)) {
                return new Target(center, null, pos.immutable());
            }
        }
        return new Target(point, null, null);
    }

    private static Entity findEntityTarget(Level level, LocalPlayer player, Vec3 eye, Vec3 look,
                                           double range, double blockDistSq) {
        double snapRadius = Math.min(Config.GRAPPLE_MOB_SNAP_RADIUS.get(), MOB_MAX_SNAP_RADIUS);

        double fullSpeed = Config.GRAPPLE_MOB_SNAP_FULL_SPEED.get();
        double speedBonus = Config.GRAPPLE_MOB_SNAP_SPEED_BONUS.get() * Mth.clamp(
                (currentSpeed(player) - MOB_SNAP_BONUS_START_SPEED) / (fullSpeed - MOB_SNAP_BONUS_START_SPEED),
                0.0, 1.0);
        snapRadius += speedBonus;
        if (GrappleStyle.current() != GrappleStyle.KATANA) {
            snapRadius = 0;
            speedBonus = 0;
        }

        double maxBehindBlock = Math.sqrt(blockDistSq + 0.25) + speedBonus;
        double maxBehindSq = maxBehindBlock * maxBehindBlock;
        double rangeSq = range * range;
        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(range)).inflate(snapRadius + 0.5);

        Entity best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(player, searchBox, e -> canTargetEntity(player, e))) {
            Vec3 anchorPos = entityAnchor(entity);
            double distSq = eye.distanceToSqr(anchorPos);
            if (distSq > rangeSq || distSq > maxBehindSq) {
                continue;
            }

            boolean unseen = entity.isInvisibleTo(player) && !entity.isCurrentlyGlowing();
            AABB inflated = unseen ? entity.getBoundingBox() : entity.getBoundingBox().inflate(snapRadius);
            Optional<Vec3> clip = inflated.clip(eye, eye.add(look.scale(range)));
            if (clip.isEmpty() && !inflated.contains(eye)) {
                continue;
            }

            if (unseen && clip.isPresent() && clip.get().distanceToSqr(eye) > blockDistSq) {
                continue;
            }

            double score = rayScore(eye, look, anchorPos);
            if (score < bestScore && clearLine(level, player, eye, anchorPos)) {
                bestScore = score;
                best = entity;
            }
        }

        return best;
    }

    private static final Map<Block, Boolean> NO_HOOK_CACHE = new HashMap<>();
    private static List<?> noHookListCached = null;

    private static boolean isNoHookBlock(BlockState state) {
        List<?> ids = Config.GRAPPLE_NO_HOOK_BLOCKS.get();
        if (ids != noHookListCached) {
            noHookListCached = ids;
            NO_HOOK_CACHE.clear();
        }
        return NO_HOOK_CACHE.computeIfAbsent(state.getBlock(),
                block -> ids.contains(BuiltInRegistries.BLOCK.getKey(block).toString()));
    }

    private static Vec3 nearestHookable(Level level, LocalPlayer player, Vec3 eye, Vec3 aimed, double range) {
        double radius = Config.GRAPPLE_NO_HOOK_SEARCH_RADIUS.get();
        int reach = (int) Math.ceil(radius);
        BlockPos origin = BlockPos.containing(aimed);
        Vec3 best = null;
        double bestDistSq = radius * radius;

        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-reach, -reach, -reach), origin.offset(reach, reach, reach))) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || isNoHookBlock(state)) {
                continue;
            }

            for (AABB local : state.getCollisionShape(level, pos).toAabbs()) {
                AABB box = local.move(pos);

                Vec3 inside = new Vec3(
                        insideRange(aimed.x, box.minX, box.maxX),
                        insideRange(aimed.y, box.minY, box.maxY),
                        insideRange(aimed.z, box.minZ, box.maxZ));
                double distSq = inside.distanceToSqr(aimed);
                if (distSq >= bestDistSq) {
                    continue;
                }

                var seen = level.clip(new ClipContext(
                        eye, inside, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                if (seen.getType() != HitResult.Type.BLOCK || !seen.getBlockPos().equals(pos)
                        || SableCompat.toWorld(level, seen.getLocation()).distanceToSqr(eye) > range * range) {
                    continue;
                }

                bestDistSq = distSq;
                best = seen.getLocation();
            }
        }

        return best;
    }

    private static double insideRange(double value, double min, double max) {
        double inset = Math.min(0.1, (max - min) * 0.5);
        return Mth.clamp(value, min + inset, max - inset);
    }

    private static boolean isSnapBlock(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()
                || (state.hasProperty(BlockStateProperties.HANGING) && !state.getValue(BlockStateProperties.HANGING))) {
            return false;
        }
        List<?> ids = Config.GRAPPLE_SNAP_BLOCKS.get();
        if (ids != snapListCached) {
            snapListCached = ids;
            SNAP_CACHE.clear();
        }
        return SNAP_CACHE.computeIfAbsent(state.getBlock(),
                block -> ids.contains(BuiltInRegistries.BLOCK.getKey(block).toString()));
    }

    private static final Map<Block, Boolean> SNAP_CACHE = new HashMap<>();
    private static List<?> snapListCached = null;

    private static AABB snapBounds(Level level, BlockPos pos) {
        VoxelShape shape = level.getBlockState(pos).getShape(level, pos);
        return shape.isEmpty() ? new AABB(pos).deflate(0.3) : shape.bounds().move(pos);
    }

    private static Vec3 snapAnchor(Level level, BlockPos pos) {
        return snapBounds(level, pos).getCenter();
    }

    private static boolean canSeeBlock(LocalPlayer player, BlockPos block) {
        var hit = player.level().clip(new ClipContext(player.getEyePosition(), snapAnchor(player.level(), block),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(block);
    }

    private static BlockPos findSnapBlock(LocalPlayer player, Vec3 eye, Vec3 look, double range) {
        if (Config.GRAPPLE_SNAP_BLOCKS.get().isEmpty()) {
            return null;
        }
        Vec3 end = eye.add(look.scale(range));
        double radius = Config.GRAPPLE_BLOCK_SNAP_RADIUS.get();
        int reach = (int) Math.ceil(radius) + 1;
        double rangeSq = range * range;
        double bestScore = Double.MAX_VALUE;
        BlockPos best = null;

        AABB searchArea = new AABB(eye, end).inflate(reach);

        for (SableCompat.Space space : SableCompat.spaces(player.level(), searchArea)) {
            Vec3 localEye = space.point(eye);
            Vec3 localLook = space.direction(look);
            Vec3 localEnd = space.point(end);
            LongOpenHashSet visited = new LongOpenHashSet();

            for (double t = 0.0; t <= range; t += 1.0) {
                BlockPos origin = BlockPos.containing(localEye.add(localLook.scale(t)));

                for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-reach, -reach, -reach), origin.offset(reach, reach, reach))) {
                    if (!visited.add(pos.asLong()) || !isSnapBlock(player.level(), pos)) {
                        continue;
                    }

                    Vec3 point = snapAnchor(player.level(), pos);
                    double score = rayScore(localEye, localLook, point);
                    if (score >= bestScore || point.distanceToSqr(localEye) > rangeSq) {
                        continue;
                    }

                    AABB box = snapBounds(player.level(), pos).inflate(radius);
                    if ((box.clip(localEye, localEnd).isEmpty() && !box.contains(localEye)) || !canSeeBlock(player, pos)) {
                        continue;
                    }

                    bestScore = score;
                    best = pos.immutable();
                }
            }
        }

        return best;
    }

    private static Vec3 nearestSurfaceForRay(Level level, Vec3 eye, Vec3 look, Vec3 localEye, Vec3 localLook,
                                             Vec3 rayPoint, double radius, double range, boolean aimingDown) {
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
                    if (state.isAir() || isNoHookBlock(state)) {
                        continue;
                    }

                    VoxelShape shape = state.getCollisionShape(level, pos);
                    if (shape.isEmpty()) {
                        continue;
                    }

                    for (AABB box : shape.toAabbs()) {
                        // Walk to the closest pair of points on the ray and the box, so the
                        // result slides with the aim instead of stepping between ray samples
                        Vec3 onRay = rayPoint;
                        double cx = 0, cy = 0, cz = 0;
                        for (int i = 0; i < 24; i++) {
                            cx = Mth.clamp(onRay.x, pos.getX() + box.minX, pos.getX() + box.maxX);
                            cy = Mth.clamp(onRay.y, pos.getY() + box.minY, pos.getY() + box.maxY);
                            cz = Mth.clamp(onRay.z, pos.getZ() + box.minZ, pos.getZ() + box.maxZ);
                            double t = (cx - localEye.x) * localLook.x + (cy - localEye.y) * localLook.y
                                    + (cz - localEye.z) * localLook.z;
                            onRay = localEye.add(localLook.scale(Mth.clamp(t, 2.0, range)));
                        }

                        if (onRay.distanceToSqr(cx, cy, cz) > maxDistSq) {
                            continue;
                        }

                        Vec3 candidate = new Vec3(cx, cy, cz);
                        Vec3 world = SableCompat.toWorld(level, candidate);
                        if (!aimingDown && (isUnwantedSideOrFloor(world, eye, look)
                                || isFarBelowAim(world, eye, look))) {
                            continue;
                        }

                        double score = rayScore(eye, look, world);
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
        if (dir.dot(look) < 0.72 && dist < 8.0) {
            return true;
        }

        return point.y < eye.y - 1.25 && dir.y < -0.25 && look.y >= AIMING_DOWN_THRESHOLD;
    }

    private static boolean isFarBelowAim(Vec3 point, Vec3 eye, Vec3 look) {
        double proj = point.subtract(eye).dot(look);
        if (proj <= 0) {
            return false;
        }
        return point.y < eye.add(look.scale(proj)).y - MAX_SNAP_BELOW_AIM;
    }

    private static double rayScore(Vec3 eye, Vec3 look, Vec3 point) {
        Vec3 toPoint = point.subtract(eye);
        double proj = toPoint.dot(look);
        if (proj <= 1.0) {
            return Double.MAX_VALUE;
        }
        double perpSq = point.distanceToSqr(eye.add(look.scale(proj)));
        return perpSq * 2.5 + proj * 0.02;
    }

    private static boolean clearLine(Level level, LocalPlayer player, Vec3 eye, Vec3 point) {
        var hit = level.clip(new ClipContext(
                eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS
                || SableCompat.toWorld(level, hit.getLocation()).distanceToSqr(eye)
                >= SableCompat.toWorld(level, point).distanceToSqr(eye) - 0.04;
    }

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

        skipSwapAnimation(mc, player);

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float entityPartial = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        updatePreview(mc, player, camera, entityPartial);

        Target targeted = hooked
                ? (hookedEntity != null || hookedBlock != null ? new Target(anchorRaw, hookedEntity, hookedBlock) : null)
                : (preview != null && preview.isMarked() ? preview : null);

        boolean indicatorEnabled = !clientConfigLoaded() || ClientConfig.MOB_INDICATOR_ENABLED.get();
        updateMobIndicator(indicatorEnabled ? targeted : null);
        boolean showIndicator = indicatorEnabled && mark != null && markAlpha > 0.0F;

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f matrix = poseStack.last().pose();

        for (Player owner : player.level().players()) {
            if (!owner.isAlive() || owner.isRemoved()) {
                continue;
            }

            RopeVisuals.Rope rope = RopeVisuals.update(owner, partial);
            if (rope == null) {
                continue;
            }

            Vec3 from = owner == player
                    ? handPosition(mc, player, camera, cam, partial, rope.end())
                    : ropeHand(owner, partial, rope.end());

            Vec3 tip = from.lerp(rope.end(), rope.extent());
            ribbon(consumer, matrix, from, tip, cam, RopeStyle.current(owner));
        }

        if (showIndicator) {
            boolean locked = hooked && mark.sameAs(targeted);
            boolean readyToSlice = locked && mark.isEntity() && canSlice(player, mark.entity());
            Vec3 center = mark.isEntity()
                    ? entityAnchor(mark.entity(), entityPartial)
                    : SableCompat.toRender(player.level(), mark.point(), entityPartial);
            float width = mark.isEntity() ? mark.entity().getBbWidth()
                    : (float) snapBounds(player.level(), mark.block()).getXsize();
            drawRotatingMobSquare(consumer, matrix, camera, cam, center, width, locked, readyToSlice);
        }

        buffers.endBatch(RenderType.debugQuads());
    }

    private static void renderAimDot(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || hooked || preview == null
                || (clientConfigLoaded() && !ClientConfig.DOT_ENABLED.get())) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        float entityPartial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        Vec3 dotPoint = preview.isEntity()
                ? entityAnchor(preview.entity(), entityPartial)
                : SableCompat.toRender(mc.player.level(), preview.point(), entityPartial);

        drawDot(buffers.getBuffer(OverlayTypes.DOT_ON_TOP), poseStack.last().pose(), camera, cam, dotPoint);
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
        Vec3 drawCenter = center.add(toCamera.scale((width * 0.5 + 0.12) / dist)).subtract(cam);

        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        boolean loaded = clientConfigLoaded();
        float minSize = loaded ? (float) ClientConfig.MOB_INDICATOR_MIN_SIZE.get() : 0.45F;
        float widthScale = loaded ? (float) ClientConfig.MOB_INDICATOR_WIDTH_SCALE.get() : 0.72F;
        float thicknessScale = loaded ? (float) ClientConfig.MOB_INDICATOR_THICKNESS_SCALE.get() : 0.18F;
        double spinSeconds = loaded ? ClientConfig.MOB_INDICATOR_SPIN_SECONDS.get() : 2.618;

        float baseSize = Math.max(minSize, width * widthScale);
        float thickness = Math.max(0.02F, baseSize * thicknessScale);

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
            rgb = parseHexRgb(loaded ? ClientConfig.MOB_INDICATOR_AIM_COLOR.get() : "#FFFFFF", 0xFFFFFF);
            a = loaded ? ClientConfig.MOB_INDICATOR_AIM_ALPHA.get() : 235;
        } else if (readyToSlice) {
            rgb = parseHexRgb(loaded ? ClientConfig.MOB_INDICATOR_SLICE_COLOR.get() : "#FF4B4B", 0xFF4B4B);
            a = loaded ? ClientConfig.MOB_INDICATOR_SLICE_ALPHA.get() : 235;
        } else {
            rgb = parseHexRgb(loaded ? ClientConfig.MOB_INDICATOR_HOOKED_COLOR.get() : "#EBC337", 0xEBC337);
            a = loaded ? ClientConfig.MOB_INDICATOR_HOOKED_ALPHA.get() : 175;
        }
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        a = Math.round(a * markAlpha);

        float ease = markScale * markScale * (3.0F - 2.0F * markScale);
        float h = baseSize * ease;
        float t = thickness * ease;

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

        vertex(consumer, matrix, cx + rx * u0 + ux * v0, cy + ry * u0 + uy * v0, cz + rz * u0 + uz * v0, r, g, b, a);
        vertex(consumer, matrix, cx + rx * u1 + ux * v0, cy + ry * u1 + uy * v0, cz + rz * u1 + uz * v0, r, g, b, a);
        vertex(consumer, matrix, cx + rx * u1 + ux * v1, cy + ry * u1 + uy * v1, cz + rz * u1 + uz * v1, r, g, b, a);
        vertex(consumer, matrix, cx + rx * u0 + ux * v1, cy + ry * u0 + uy * v1, cz + rz * u0 + uz * v1, r, g, b, a);
    }

    private static void drawDot(VertexConsumer consumer, Matrix4f matrix, Camera camera, Vec3 cam, Vec3 point) {
        Vec3 toCamera = cam.subtract(point).normalize();
        Vec3 center = point.add(toCamera.scale(0.03)).subtract(cam);

        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        boolean loaded = clientConfigLoaded();
        float radius = loaded ? (float) ClientConfig.DOT_SIZE.get() : 0.1F;
        int sides = loaded ? ClientConfig.DOT_SIDES.get() : 12;
        int rgb = Rainbow.color(parseHexRgb(loaded ? ClientConfig.DOT_COLOR.get() : "#EB1E1E", 0xEB1E1E), 0.5F);
        int a = loaded ? ClientConfig.DOT_ALPHA.get() : 255;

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

    private record RopeStyle(float halfWidth, int r, int g, int b, int a) {
        static RopeStyle current(Player owner) {
            boolean loaded = clientConfigLoaded();
            float halfWidth = loaded ? (float) ClientConfig.ROPE_HALF_WIDTH.get() : 0.022F;
            int rgb = Rainbow.on(owner) ? Rainbow.hue(0)
                    : parseHexRgb(loaded ? ClientConfig.ROPE_COLOR.get() : "#000000", 0x000000);
            int a = loaded ? ClientConfig.ROPE_ALPHA.get() : 255;
            return new RopeStyle(halfWidth, (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, a);
        }
    }

    private static void ribbon(VertexConsumer consumer, Matrix4f matrix, Vec3 from, Vec3 to, Vec3 cam,
                               RopeStyle style) {
        Vec3 a = from.subtract(cam);
        Vec3 b = to.subtract(cam);
        Vec3 direction = b.subtract(a);
        Vec3 side = direction.cross(a.add(b));
        if (side.lengthSqr() < 1.0E-12) {
            return;
        }
        side = side.normalize().scale(style.halfWidth());
        quad(consumer, matrix, a, b, side, style);
        quad(consumer, matrix, a, b, direction.cross(side).normalize().scale(style.halfWidth() * 0.65), style);
    }

    private static void quad(VertexConsumer consumer, Matrix4f matrix, Vec3 a, Vec3 b, Vec3 side,
                             RopeStyle s) {
        vertex(consumer, matrix, (float) (a.x + side.x), (float) (a.y + side.y), (float) (a.z + side.z), s.r(), s.g(), s.b(), s.a());
        vertex(consumer, matrix, (float) (a.x - side.x), (float) (a.y - side.y), (float) (a.z - side.z), s.r(), s.g(), s.b(), s.a());
        vertex(consumer, matrix, (float) (b.x - side.x), (float) (b.y - side.y), (float) (b.z - side.z), s.r(), s.g(), s.b(), s.a());
        vertex(consumer, matrix, (float) (b.x + side.x), (float) (b.y + side.y), (float) (b.z + side.z), s.r(), s.g(), s.b(), s.a());
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix,
                               float x, float y, float z, int r, int g, int b, int a) {
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, a);
    }

    private static Vec3 handPosition(Minecraft mc, LocalPlayer player, Camera camera, Vec3 cam, float partial, Vec3 end) {
        if (mc.options.getCameraType().isFirstPerson()) {
            Vec3 look = player.getViewVector(partial);
            Vector3f left = camera.getLeftVector();
            double side = ropeArm(player) == HumanoidArm.LEFT ? 1.0 : -1.0;

            return cam
                    .add(look.scale(0.55))
                    .add(left.x * side * 0.3, left.y * side * 0.3 - 0.28, left.z * side * 0.3);
        }

        return ropeHand(player, partial, end);
    }

    public static Vec3 ropeEnd(Player player, float partial) {
        Level level = player.level();
        Entity target;
        Vec3 point;
        if (player == Minecraft.getInstance().player) {
            if (!hooked) {
                return null;
            }
            target = hookedEntity;
            point = anchorRaw;
        } else {
            RemoteRope rope = REMOTE_ROPES.get(player.getId());
            if (rope == null) {
                return null;
            }
            target = rope.targetEntityId() == -1 ? null : level.getEntity(rope.targetEntityId());
            point = rope.anchor();
        }
        return target != null && target.isAlive()
                ? entityAnchor(target, partial)
                : SableCompat.toRender(level, point, partial);
    }

    public static Vec3 shoulder(Player player, float partial) {
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        double side = ropeArm(player) == HumanoidArm.LEFT ? -0.31 : 0.31;
        double height = player.isCrouching() ? 1.1 : 1.3;
        // Gliding, vanilla turns the whole model around the feet instead of the hips
        float glide = glideAmount(player, partial);
        double pivot = 0.7 * (1.0 - glide);
        float pitch = SlideAnimation.bodyPitch(player) + glideTilt(player, partial);
        double up = (height - pivot) * Mth.cos(pitch);
        double forward = (height - pivot) * Mth.sin(pitch);
        return player.getPosition(partial).add(
                -Mth.cos(yaw) * side - Mth.sin(yaw) * forward,
                pivot + up,
                -Mth.sin(yaw) * side + Mth.cos(yaw) * forward);
    }

    /** How far into the elytra pose the model is, from 0 to 1, as vanilla's renderer eases it. */
    private static float glideAmount(Player player, float partial) {
        if (!player.isFallFlying()) {
            return 0.0F;
        }
        float ticks = player.getFallFlyingTicks() + partial;
        return Mth.clamp(ticks * ticks / 100.0F, 0.0F, 1.0F);
    }

    /** How far the elytra pose tips the model forward, in radians. */
    public static float glideTilt(Player player, float partial) {
        return glideAmount(player, partial) * (90.0F + player.getViewXRot(partial)) * Mth.DEG_TO_RAD;
    }

    private static Vec3 ropeHand(Player player, float partial, Vec3 end) {
        Vec3 shoulder = shoulder(player, partial);
        return shoulder.add(end.subtract(shoulder).normalize().scale(0.6));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        hooked = false;
        hookedEntity = null;
        hookedBlock = null;
        initialAttachSpeed = 0.0;
        ropeLimit = 0;
        ropeTarget = 0;
        anchorCarry = Vec3.ZERO;
        REMOTE_ROPES.clear();
        preview = null;
        lockedPreview = null;
        previousUseDown = false;
        bufferedSliceUntilMillis = 0L;
        attackLockedUntilRelease = false;
        wasSliceReady = false;
        lastSliceReadySoundMs = 0L;
        swapCooldownTicks = 0;
        outOfRangeTicks = 0;
        refireTicks = 0;
        charges = GrappleStyle.TF_CHARGES;
        rechargeTicks = 0;
        resetMobIndicator();
        markLastMs = 0L;
        clearPending();
    }
}