package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        value = Dist.CLIENT
)
public class SlideClient {

    // Vanilla values used to work out jump heights
    private static final double VANILLA_JUMP_VELOCITY = 0.42;
    private static final double GRAVITY = 0.08;
    private static final double VERTICAL_DRAG = 0.98;

    // Wall running
    private static final double WALL_RUN_MAX_FALL = 0.4; // fastest sink speed
    private static final double WALL_PRESS = 0.05;       // small push into the wall to stay attached

    // Slower than this (e.g. edging up to a block) never steps over ledges
    private static final double LEDGE_STEP_MIN_SPEED = 0.15;

    // Bunny hop
    private static final double BHOP_MIN_SPEED = 0.12;

    // Ground ticks after landing during which speed is kept, so a slightly late jump loses nothing
    private static final int LANDING_GRACE_TICKS = 5;

    // Slide tackle cooldown
    private static final long SLIDE_HIT_COOLDOWN_MS = 450L;

    // Wall height sampling (see wallAt)
    private static final double WALL_SAMPLE_STEP = 0.125;
    private static final double WALL_SAMPLE_HEIGHT = 0.1;

    // Directions pointing from the player toward a possible wall
    private static final Vec3[] DIRS = {
            new Vec3(1, 0, 0),
            new Vec3(-1, 0, 0),
            new Vec3(0, 0, 1),
            new Vec3(0, 0, -1)
    };

    private static boolean enabled = true;
    private static boolean enabledInitialised = false;
    private static boolean toldDisabled = false;

    // Slide
    private static boolean sliding = false;
    private static boolean slidingFromVault = false; // crouch doesn't have to be held
    private static boolean airborne = false;
    private static boolean previousSlideDown = false;
    private static boolean previousOnGround = false;
    private static Vec3 slideVelocity = Vec3.ZERO;
    private static double startSpeed = 0;
    private static int boostCooldown = 0; // ticks until a new slide gets the start boost again
    private static final Map<Integer, Long> slideHitCooldownMs = new HashMap<>();

    // Walls
    private static boolean previousJumpDown = false;
    private static boolean wallRunning = false;
    private static Vec3 wallDir = Vec3.ZERO;   // from the player into the wall
    private static Vec3 runDir = Vec3.ZERO;    // unit vector along the wall
    private static double runSpeed = 0;
    private static double runVy = 0;
    private static int runTicks = 0;
    private static int wallCooldown = 0;

    // Air momentum after a wall run, wall jump, double jump or bunny hop
    private static boolean momentumActive = false;
    private static Vec3 momentum = Vec3.ZERO;

    // True from a normal jump until the player lands (or another trick takes over).
    // Only then may strafing (A/D in the air) add speed.
    private static boolean strafeJump = false;
    private static int groundTicks = 0;
    private static int airJumpsUsed = 0;
    private static int ticksSinceJumpPress = 1000;

    // How close to landing jump has to be pressed when bunny hops need timing
    private static final int HOP_TIMING_TICKS = 3;

    // Distance moved during the previous tick, plus a few ticks before it.
    // Vanilla zeroes the part of the velocity that hits a wall, so the history
    // is what lets a wall run inherit the speed we had *before* the impact.
    private static Vec3 lastMove = Vec3.ZERO;
    private static final Vec3[] moveHistory = {Vec3.ZERO, Vec3.ZERO, Vec3.ZERO};

    private record WallEntry(Vec3 runDir, double speed) {}

    // Falling
    private static int fallTicks = 0;
    private static double impactVy = 0; // vertical speed of the latest move, used on landing

    // Config can't be read before it loads, so read the default lazily
    private static void initEnabled() {
        if (!enabledInitialised) {
            enabled = Config.ENABLED_BY_DEFAULT.get();
            enabledInitialised = true;
        }
    }

    private static boolean canMove(LocalPlayer player) {
        return player.isAlive() && !player.isInWater() && !player.isPassenger();
    }

    /**
     * If this tick's horizontal movement would hit a low ledge, lifts the player just enough to
     * clear it. Does nothing against taller walls or when there is no headroom.
     */
    private static void stepOverLedge(LocalPlayer player, Vec3 velocity) {

        if (velocity.horizontalDistance() < LEDGE_STEP_MIN_SPEED) {
            return;
        }

        AABB box = player.getBoundingBox();
        AABB ahead = box.move(velocity.x, 0, velocity.z);

        if (SableCompat.noCollision(player, ahead)) {
            return;
        }

        double max = Config.LEDGE_STEP_HEIGHT.get();

        // One pixel (1/16 block) at a time, so you end up right on top of the ledge
        for (double up = 0.0625; up <= max; up += 0.0625) {

            double lift = up + 0.001;

            if (SableCompat.noCollision(player, box.move(0, lift, 0))
                    && SableCompat.noCollision(player, ahead.move(0, lift, 0))) {
                player.setPos(player.getX(), player.getY() + lift, player.getZ());
                return;
            }
        }
    }

    // Holding crouch to slide must not also sneak, which would stop you at edges and block wall runs
    @SubscribeEvent
    public static void onSlideInput(MovementInputUpdateEvent event) {
        if (sliding && event.getEntity() instanceof LocalPlayer) {
            event.getInput().shiftKeyDown = false;
        }
    }

    // Toggle keybind
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {

        while (KeyBinds.TOGGLE.consumeClick()) {

            if (!Config.SPEC.isLoaded()) {
                continue;
            }

            if (!Config.ALLOW_PLAYER_TOGGLE.get()) {
                Minecraft lockedMc = Minecraft.getInstance();

                if (lockedMc.player != null) {
                    lockedMc.player.displayClientMessage(
                            Component.translatable("message.foxxboyysmovementmechanics.server_controlled"),
                            true
                    );
                }
                continue;
            }

            initEnabled();
            enabled = !enabled;

            if (!enabled) {
                if (sliding) {
                    stop();
                }
                resetWallState();
            }

            Minecraft mc = Minecraft.getInstance();

            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.translatable(enabled
                                ? "message.foxxboyysmovementmechanics.enabled"
                                : "message.foxxboyysmovementmechanics.disabled"),
                        true
                );
            }
        }
    }

    // Before vanilla movement: wall jump, wall run, slide velocity, air steering, auto-sprint
    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {

        if (!(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }

        // Server config isn't available until it has been synced from the server
        if (!Config.SPEC.isLoaded()) {
            return;
        }

        initEnabled();

        // The server decides whether players may turn the mechanics off
        if (!Config.ALLOW_PLAYER_TOGGLE.get()) {
            enabled = Config.ENABLED_BY_DEFAULT.get();
        }

        Minecraft mc = Minecraft.getInstance();

        if (CoverClient.active()) {
            return; // no sliding, wall running or jumping from cover
        }

        // Say so once per join, otherwise "off" just looks like the mod is broken
        if (!enabled && !toldDisabled) {
            toldDisabled = true;
            player.displayClientMessage(
                    Component.translatable("message.foxxboyysmovementmechanics.disabled")
                            .append(" [")
                            .append(KeyBinds.TOGGLE.getTranslatedKeyMessage())
                            .append("]"),
                    false
            );
        }

        // Jump key (tracked even while disabled so it never goes stale)
        boolean jumpDown = mc.screen == null && mc.options.keyJump.isDown();
        boolean jumpPressed = jumpDown && !previousJumpDown;
        previousJumpDown = jumpDown;
        ticksSinceJumpPress = jumpPressed ? 0 : Math.min(1000, ticksSinceJumpPress + 1);

        if (!enabled) {
            impactVy = player.getDeltaMovement().y; // for the landing camera effects
            return;
        }

        // No movement tricks (and no auto-sprint) while flying or gliding
        if (player.getAbilities().flying || player.isFallFlying()) {
            if (sliding) {
                stop();
            }
            resetWallState();
            impactVy = player.getDeltaMovement().y;
            return;
        }

        boolean airOk = mc.screen == null
                && canMove(player)
                && !player.onClimbable();

        boolean wallsAllowed = airOk && Config.WALLS_ENABLED.get();
        double armorMult = ArmorMomentum.buildUpMultiplier(player);

        // ---- Grappling hook: the rope handles the movement, the other tricks wait ----
        if (GrappleClient.isHooked()) {

            if (sliding) {
                stop();
            }

            resetWallState();
            fallTicks = 0;

            // Only the katana rope swings with custom gravity; the other hooks do their own
            double lift = GrappleStyle.current() == GrappleStyle.KATANA ? lift() : 0;

            if (lift != 0 && !player.onGround()) {
                Vec3 d = player.getDeltaMovement();
                player.setDeltaMovement(d.x, d.y + lift, d.z);
            }

            stepOverLedge(player, player.getDeltaMovement());
            impactVy = player.getDeltaMovement().y;
            return;
        }

        // ---- Vaulting and climbing ----
        if (airOk && !wallRunning && !sliding && ModeMovement.mantle(player, mc, jumpDown)) {
            momentumActive = false;
            fallTicks = 0;
            impactVy = player.getDeltaMovement().y;
            return;
        }

        if (player.onGround() || wallRunning) {
            airJumpsUsed = 0;
        }

        // ---- Gravity: Karlson is floatier on the way up, but a fall keeps speeding up ----
        boolean gravityApplies = airOk
                && !wallRunning
                && !player.onGround()
                && !player.hasEffect(MobEffects.SLOW_FALLING)
                && !player.hasEffect(MobEffects.LEVITATION);

        if (gravityApplies) {

            Vec3 d = player.getDeltaMovement();
            double vy = d.y;

            vy += lift();

            if (vy < 0) {

                fallTicks++;

                double maxFall = Config.FALL_MAX_SPEED.get();
                double extra = Config.FALL_ACCELERATION.get() * fallTicks;

                if (extra > 0 && vy > -maxFall) {
                    vy = Math.max(vy - extra, -maxFall);
                }

            } else {
                fallTicks = 0;
            }

            if (vy != d.y) {
                player.setDeltaMovement(d.x, vy, d.z);
            }

        } else {
            fallTicks = 0;
        }

        ModeMovement.parachute(player, jumpPressed, airOk);

        impactVy = player.getDeltaMovement().y;

        // ---- Wall jump: only off the wall you are currently running on ----
        if (wallsAllowed
                && wallRunning
                && Config.WALL_JUMPS_ENABLED.get()
                && jumpPressed
                && !player.onGround()) {

            Vec3 normal = wallDir.scale(-1);

            Vec3 base = runDir.scale(runSpeed);
            base = base.subtract(normal.scale(base.dot(normal)));

            Vec3 launch = base
                    .scale(Config.WALL_JUMP_KEEP_SPEED.get())
                    .add(normal.scale(Config.WALL_JUMP_PUSH.get() * armorMult));

            launch = capSpeed(launch);

            if (sliding) {
                stop();
            }

            endWallRun(false);
            momentum = launch;
            momentumActive = true;
            strafeJump = false;

            player.setDeltaMovement(
                    launch.x,
                    velocityForHeight(Config.WALL_JUMP_HEIGHT.get()),
                    launch.z
            );
            player.fallDistance = 0;
            return;
        }

        // ---- Double jump ----
        if (Config.doubleJump()
                && airOk
                && jumpPressed
                && !wallRunning
                && !player.onGround()
                && airJumpsUsed < Config.AIR_JUMPS.get()) {

            airJumpsUsed++;

            Vec3 d = player.getDeltaMovement();
            Vec3 flat = sliding ? slideVelocity : momentumActive ? momentum : new Vec3(d.x, 0, d.z);
            Vec3 wish = wishDirection(player, mc);

            // A held direction redirects the jump
            if (wish != null) {
                flat = wish.scale(Math.max(flat.horizontalDistance(), 0.2));
            }

            if (sliding) {
                slideVelocity = flat;
            } else {
                momentum = flat;
                momentumActive = true;
            }

            player.setDeltaMovement(flat.x, velocityForHeight(Config.AIR_JUMP_HEIGHT.get()), flat.z);
            player.fallDistance = 0;
            fallTicks = 0;
            ModeMovement.sendFallReset();
            return;
        }

        // ---- Start a wall run ----
        if (wallsAllowed
                && !wallRunning
                && wallCooldown == 0
                && !player.onGround()
                && forwardOk(mc)
                && !player.isShiftKeyDown()
                && SableCompat.noCollision(
                player,
                player.getBoundingBox().move(0, -Config.WALL_MIN_HEIGHT.get(), 0))) {

            Vec3 entry = entryVelocity();

            Vec3 bestDir = null;
            WallEntry best = null;

            for (Vec3 dir : DIRS) {

                if (!wallAt(player, dir)) {
                    continue;
                }

                WallEntry candidate = wallEntry(player, dir, entry);

                if (candidate != null && (best == null || candidate.speed() > best.speed())) {
                    best = candidate;
                    bestDir = dir;
                }
            }

            if (best != null && best.speed() >= Config.WALL_RUN_MIN_SPEED.get()) {

                if (sliding) {
                    stop();
                }

                wallRunning = true;
                momentumActive = false;
                wallDir = bestDir;
                runDir = best.runDir();
                runSpeed = Math.min(
                        best.speed() * Config.WALL_RUN_SPEED_MULTIPLIER.get() * armorMult,
                        Config.maxSpeed()
                );
                runVy = Math.max(0.0, Math.min(player.getDeltaMovement().y, 0.15));
                runTicks = 0;
            }
        }

        // ---- Wall running ----
        if (wallRunning) {

            player.setDeltaMovement(
                    runDir.x * runSpeed + wallDir.x * WALL_PRESS,
                    runVy,
                    runDir.z * runSpeed + wallDir.z * WALL_PRESS
            );
            stepOverLedge(player, runDir.scale(runSpeed));
            player.fallDistance = 0;
            return;
        }

        // ---- Sliding ----
        if (sliding) {

            if (airborne && mc.screen == null) {
                slideVelocity = steer(slideVelocity, player, mc, false, armorMult);
            }

            player.setDeltaMovement(
                    slideVelocity.x,
                    player.getDeltaMovement().y,
                    slideVelocity.z
            );
            stepOverLedge(player, slideVelocity);
            return;
        }

        // ---- Momentum after a wall run / wall jump / double jump / bunny hop ----
        if (momentumActive) {

            if (mc.screen == null) {
                momentum = steer(momentum, player, mc, strafeJump && !player.onGround(), armorMult);
            }

            player.setDeltaMovement(
                    momentum.x,
                    player.getDeltaMovement().y,
                    momentum.z
            );
            stepOverLedge(player, momentum);
            return;
        }

        // Air strafing on normal jumps
        if (Config.AIR_CONTROL_NORMAL_JUMPS.get()
                && mc.screen == null
                && !player.onGround()) {

            Vec3 d = player.getDeltaMovement();
            Vec3 steered = steer(new Vec3(d.x, 0, d.z), player, mc, strafeJump, armorMult);

            player.setDeltaMovement(steered.x, d.y, steered.z);
        }

        if (!player.onGround() && canMove(player)) {
            stepOverLedge(player, player.getDeltaMovement());
        }

        // Auto-sprint while holding forward
        if (Config.AUTO_SPRINT.get()
                && mc.screen == null
                && mc.options.keyUp.isDown()
                && !player.isSprinting()
                && !ModeMovement.isProne()
                && !player.isShiftKeyDown()
                && !player.isUsingItem()
                && !player.isInWater()
                && !player.horizontalCollision
                && (player.getFoodData().getFoodLevel() > 6
                || player.getAbilities().mayfly)) {

            player.setSprinting(true);
        }
    }

    // After vanilla movement: upkeep, jump detection, slide start/stop, tackle damage and pose
    @SubscribeEvent
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {

        if (!(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }

        if (!Config.SPEC.isLoaded()) {
            return;
        }

        initEnabled();

        Minecraft mc = Minecraft.getInstance();

        boolean slideDown = mc.options.keyShift.isDown(); // slides use the crouch key
        boolean pressed = slideDown && !previousSlideDown;
        previousSlideDown = slideDown;

        boolean onGround = player.onGround();
        boolean wasOnGround = previousOnGround;
        previousOnGround = onGround;

        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        double moved = Math.sqrt(dx * dx + dz * dz);
        Vec3 prevMove = lastMove;
        lastMove = new Vec3(dx, 0, dz);

        System.arraycopy(moveHistory, 0, moveHistory, 1, moveHistory.length - 1);
        moveHistory[0] = prevMove;

        boolean landedNow = !wasOnGround
                && onGround
                && !player.getAbilities().flying
                && !player.isInWater()
                && !player.isPassenger();

        CameraEffects.tick(player, landedNow, -impactVy, onGround);

        if (landedNow) {
            strafeJump = false;
        }

        groundTicks = onGround ? groundTicks + 1 : 0;

        if (!enabled) {
            return;
        }

        if (wallCooldown > 0) {
            wallCooldown--;
        }
        if (boostCooldown > 0) {
            boostCooldown--;
        }

        double armorMult = ArmorMomentum.buildUpMultiplier(player);
        boolean jumpHeld = mc.screen == null && mc.options.keyJump.isDown();

        // ---- Wall run upkeep ----
        if (wallRunning) {

            runTicks++;
            runSpeed *= Config.WALL_RUN_FRICTION.get();
            runVy = Math.max(runVy - Config.WALL_RUN_GRAVITY.get(), -WALL_RUN_MAX_FALL);
            player.fallDistance = 0;

            boolean endRun = !Config.WALLS_ENABLED.get()
                    || mc.screen != null
                    || onGround
                    || !canMove(player)
                    || !forwardOk(mc)
                    || runTicks >= Config.WALL_RUN_MAX_TICKS.get()
                    || runSpeed < Config.MIN_SPEED.get()
                    || (runTicks > 2 && moved < 0.05)
                    || !wallAt(player, wallDir);

            if (endRun) {
                endWallRun(!onGround && canMove(player));
            }

        } else if (momentumActive) {

            boolean inGrace = groundTicks <= LANDING_GRACE_TICKS;

            if (!onGround || !inGrace) {
                momentum = momentum.scale(Config.AIR_DRAG.get());
            }

            boolean keepForHop = Config.BUNNY_HOP.get()
                    && onGround
                    && (Config.BUNNY_HOP_NEEDS_TIMING.get()
                    ? ticksSinceJumpPress <= HOP_TIMING_TICKS
                    : jumpHeld || (inGrace && wishDirection(player, mc) != null));

            if ((onGround && !keepForHop)
                    || !player.isAlive()
                    || player.isInWater()
                    || player.horizontalCollision) {
                momentumActive = false;
                momentum = Vec3.ZERO;
            }
        }

        // ---- Normal jump from the ground ----
        boolean leftGroundUp = wasOnGround && !onGround && player.getDeltaMovement().y > 0;

        // With slide jumping off, a jump ends the slide and is handled as a normal jump
        if (sliding && !airborne && leftGroundUp && !Config.SLIDE_JUMP_ENABLED.get()) {
            stop();
        }

        if (!sliding
                && !wallRunning
                && !ModeMovement.isVaulting()
                && leftGroundUp
                && !player.getAbilities().flying
                && !player.isPassenger()) {

            strafeJump = true;

            boolean addsSpeed = Config.NORMAL_JUMP_ADDS_SPEED.get();

            // A badly timed hop drops you back to running speed
            if (Config.BUNNY_HOP_NEEDS_TIMING.get() && ticksSinceJumpPress > HOP_TIMING_TICKS) {
                double limit = Config.groundLimit();
                if (prevMove.horizontalDistance() > limit) {
                    prevMove = prevMove.scale(limit / prevMove.horizontalDistance());
                }
            }

            if (!addsSpeed) {
                Vec3 d0 = player.getDeltaMovement();
                player.setDeltaMovement(prevMove.x, d0.y, prevMove.z);
            }

            double height = Config.NORMAL_JUMP_HEIGHT.get();

            if (height > 0) {
                Vec3 d = player.getDeltaMovement();
                player.setDeltaMovement(d.x, velocityAfterFirstTick(height), d.z);
            }

            if (Config.BUNNY_HOP.get() && !momentumActive) {

                Vec3 best = !addsSpeed
                        ? prevMove
                        : (lastMove.length() > prevMove.length() ? lastMove : prevMove);

                if (best.length() >= BHOP_MIN_SPEED) {
                    momentum = capSpeed(best);
                    momentumActive = true;
                }
            }
        }

        // ---- Slide ----
        if (sliding && !Config.SLIDE_ENABLED.get()) {
            stop();
            return;
        }

        Vec3 vaultSlide = sliding ? null : ModeMovement.takeVaultSlide(onGround);

        if (vaultSlide != null
                && Config.SLIDE_ENABLED.get()
                && !ModeMovement.isProne()
                && !wallRunning
                && canMove(player)
                && !player.getAbilities().flying) {
            slideVelocity = vaultSlide;
            startSpeed = slideVelocity.horizontalDistance();
            strafeJump = false;
            airborne = false;
            sliding = true;
            slidingFromVault = true;
            momentumActive = false;
            SlidePacket.send(true);
            return;
        }

        if (!sliding) {

            if (pressed
                    && Config.SLIDE_ENABLED.get()
                    && !ModeMovement.isProne()
                    && !wallRunning
                    && mc.screen == null
                    && moved >= Config.START_SPEED.get()
                    && (onGround || !Config.SLIDE_REQUIRES_GROUND.get())
                    && canMove(player)
                    && !player.getAbilities().flying) {

                slideVelocity = new Vec3(dx, 0, dz);

                // No boost right after another slide, so tapping the key can't build up speed
                if (boostCooldown == 0) {
                    double current = slideVelocity.horizontalDistance();
                    double boostScale = 1.0 + (Config.BOOST.get() - 1.0) * armorMult;
                    double boosted = current * boostScale + Config.SLIDE_BOOST_ADD.get() * armorMult;
                    // The boost can't take you past maxSpeed, but never slows you down either
                    boosted = Math.max(current, Math.min(boosted, Config.maxSpeed()));

                    if (current > 1.0E-6) {
                        slideVelocity = slideVelocity.scale(boosted / current);
                    }
                }

                startSpeed = slideVelocity.horizontalDistance();
                strafeJump = false;
                airborne = !onGround;
                sliding = true;
                momentumActive = false;
                SlidePacket.send(true);
            }
            return;
        }

        if (Config.SLIDE_REQUIRES_HOLD.get() && !slideDown && !slidingFromVault) {
            stop(true);
            return;
        }

        // Slide jump
        if (!airborne && leftGroundUp) {

            double current = slideVelocity.horizontalDistance();

            if (current > 1.0E-6
                    && current >= startSpeed * Config.JUMP_MIN_FRACTION.get()) {

                double boosted = Math.min(
                        current + Config.JUMP_ADD.get() * armorMult,
                        Config.maxSpeed()
                );
                slideVelocity = slideVelocity.scale(boosted / current);
                airborne = true;

                Vec3 d = player.getDeltaMovement();
                player.setDeltaMovement(
                        d.x,
                        velocityAfterFirstTick(Config.JUMP_HEIGHT.get()),
                        d.z
                );

            } else {
                stop();
                return;
            }
        }

        slideVelocity = slideVelocity.scale(
                airborne ? Config.AIR_DRAG.get() : Config.FRICTION.get()
        );

        double decel = Config.SLIDE_DECEL.get();
        double slideLen = slideVelocity.horizontalDistance();
        if (!airborne && decel > 0 && slideLen > 1.0E-6) {
            slideVelocity = slideVelocity.scale(Math.max(0.0, slideLen - decel) / slideLen);
        }

        if (airborne && onGround) {

            double transfer = Config.STAIR_SLIDE_TRANSFER.get() * armorMult;

            if (Config.STAIR_SLIDE_ENABLED.get() && transfer != 0 && !wasOnGround && impactVy < -0.1) {

                BlockState state = player.level().getBlockState(player.getOnPos());

                if (state.getBlock() instanceof StairBlock && state.hasProperty(StairBlock.FACING)) {

                    Direction downhill = state.getValue(StairBlock.FACING).getOpposite();

                    Vec3 push = new Vec3(downhill.getStepX(), 0, downhill.getStepZ())
                            .scale(-impactVy * transfer);

                    slideVelocity = capSpeed(slideVelocity.add(push));
                }
            }

            airborne = false;

            if (!slideDown && !slidingFromVault) {
                stop();
                return;
            }
        }

        if (!airborne && !onGround && !leftGroundUp && Config.STAIR_SLIDE_TRANSFER.get() != 0) {
            airborne = true;
        }

        boolean shouldStop =
                slideVelocity.horizontalDistance() < Config.MIN_SPEED.get()
                        || (!airborne && !onGround)
                        || !canMove(player)
                        || player.horizontalCollision;

        if (shouldStop) {
            stop();
            return;
        }

        player.setPose(Pose.SWIMMING);

        checkSlideMobDamage(player);
    }

    private static void checkSlideMobDamage(LocalPlayer player) {
        if (!Config.SLIDE_TACKLE_ENABLED.get() || GrappleClient.getHookedMob() != null) {
            return;
        }

        double speed = Math.max(slideVelocity.horizontalDistance(), lastMove.horizontalDistance());
        if (speed < SlideMechanic.SLIDE_DAMAGE_MIN_SPEED) {
            return;
        }

        long now = System.currentTimeMillis();
        slideHitCooldownMs.entrySet().removeIf(entry -> entry.getValue() <= now);

        AABB box = player.getBoundingBox().inflate(0.25, 0.1, 0.25);
        var hits = player.level().getEntities(
                player,
                box,
                entity -> entity instanceof LivingEntity
                        && !(entity instanceof Player)
                        && entity.isAlive()
                        && !entity.isSpectator()
        );

        for (Entity entity : hits) {
            Long cooldownUntil = slideHitCooldownMs.get(entity.getId());
            if (cooldownUntil != null && cooldownUntil > now) {
                continue;
            }
            slideHitCooldownMs.put(entity.getId(), now + SLIDE_HIT_COOLDOWN_MS);
            SlidePacket.TacklePacket.send(entity.getId(), speed);
        }
    }

    static void carryMomentum(Vec3 velocity) {

        Vec3 horizontal = new Vec3(velocity.x, 0, velocity.z);

        if (enabled && horizontal.horizontalDistance() >= BHOP_MIN_SPEED) {
            momentum = horizontal;
            momentumActive = true;
            strafeJump = false;
        }
    }

    static boolean isEnabled() {
        return enabled;
    }

    static boolean isWallRunning() {
        return wallRunning;
    }

    static boolean isSliding() {
        return sliding;
    }

    static Vec3 wallDirection() {
        return wallDir;
    }

    static Vec3 lastMovement() {
        return lastMove;
    }

    private static Vec3 entryVelocity() {

        Vec3 best = lastMove;

        for (Vec3 v : moveHistory) {
            if (v.lengthSqr() > best.lengthSqr()) {
                best = v;
            }
        }

        return best;
    }

    private static boolean forwardOk(Minecraft mc) {
        return !Config.WALL_RUN_REQUIRES_FORWARD.get() || mc.options.keyUp.isDown();
    }

    private static WallEntry wallEntry(LocalPlayer player, Vec3 dir, Vec3 velocity) {

        double into = velocity.dot(dir);

        if (into < -0.05) {
            return null;
        }

        Vec3 along = velocity.subtract(dir.scale(into));
        double alongLen = along.length();

        double speed = alongLen + Math.max(0.0, into) * Config.WALL_RUN_VELOCITY_TRANSFER.get();

        Vec3 alongDir;

        if (alongLen > 0.02) {
            alongDir = along.scale(1.0 / alongLen);
        } else if (Config.WALL_RUN_VELOCITY_TRANSFER.get() <= 0.0) {
            return null;
        } else {
            double yaw = Math.toRadians(player.getYRot());
            Vec3 look = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            Vec3 lookAlong = look.subtract(dir.scale(look.dot(dir)));
            double len = lookAlong.length();

            if (len < 0.1) {
                return null;
            }

            alongDir = lookAlong.scale(1.0 / len);
        }

        return new WallEntry(alongDir, speed);
    }

    private static boolean wallAt(LocalPlayer player, Vec3 dir) {

        double dist = Config.WALL_CHECK_DISTANCE.get();
        double minSize = Config.WALL_MIN_SIZE.get();

        AABB box = player.getBoundingBox();

        double lo = box.minY - minSize;
        double hi = box.maxY + minSize;
        int steps = (int) Math.ceil((hi - lo) / WALL_SAMPLE_STEP);

        double runStart = 0;
        double runTop = 0;
        int run = 0;

        for (int i = 0; i <= steps + 1; i++) {

            boolean blocked = false;
            double y = lo + i * WALL_SAMPLE_STEP;

            if (i <= steps) {
                AABB slice = new AABB(
                        box.minX, y, box.minZ,
                        box.maxX, y + WALL_SAMPLE_HEIGHT, box.maxZ
                );

                blocked = !SableCompat.noCollision(player, slice.move(dir.x * dist, 0, dir.z * dist))
                        && SableCompat.noCollision(player, slice);
            }

            if (blocked) {

                if (run == 0) {
                    runStart = y;
                }

                runTop = y + WALL_SAMPLE_HEIGHT;
                run++;

            } else if (run > 0) {

                boolean touchesBody = runTop > box.minY && runStart < box.maxY;
                boolean tallEnough = (runTop - runStart) + 2.0 * WALL_SAMPLE_STEP >= minSize;

                if (touchesBody && tallEnough) {
                    return true;
                }

                run = 0;
            }
        }

        return false;
    }

    private static void endWallRun(boolean keepMomentum) {

        if (keepMomentum) {
            momentum = runDir.scale(runSpeed);
            momentumActive = true;
            strafeJump = false;
        }

        wallRunning = false;
        runSpeed = 0;
        runVy = 0;
        runTicks = 0;
        wallCooldown = Config.WALL_COOLDOWN_TICKS.get();
    }

    private static void resetWallState() {
        strafeJump = false;
        wallRunning = false;
        momentumActive = false;
        momentum = Vec3.ZERO;
        runSpeed = 0;
        runVy = 0;
        runTicks = 0;
        wallCooldown = 0;
        java.util.Arrays.fill(moveHistory, Vec3.ZERO);
    }

    private static Vec3 capSpeed(Vec3 v) {

        double length = v.horizontalDistance();
        double cap = Config.maxSpeed();

        if (length > cap && length > 1.0E-6) {
            return new Vec3(v.x * cap / length, 0, v.z * cap / length);
        }

        return new Vec3(v.x, 0, v.z);
    }

    private static double lift() {
        return GRAVITY * (1.0 - Config.GRAVITY_SCALE.get());
    }

    private static double riseFrom(double y, double v) {

        double lift = lift();

        for (v += lift; v > 0; v += lift) {
            y += v;
            v = (v - GRAVITY) * VERTICAL_DRAG;
        }

        return y;
    }

    private static double solveVelocity(DoubleUnaryOperator heightOf, double height) {

        double lo = 0;
        double hi = 4;

        for (int i = 0; i < 40; i++) {
            double mid = (lo + hi) / 2;

            if (heightOf.applyAsDouble(mid) < height) {
                lo = mid;
            } else {
                hi = mid;
            }
        }

        return (lo + hi) / 2;
    }

    private static double velocityAfterFirstTick(double height) {
        return solveVelocity(v -> riseFrom(VANILLA_JUMP_VELOCITY, v), height);
    }

    private static double velocityForHeight(double height) {
        return solveVelocity(v -> v <= 0 ? 0 : riseFrom(v, (v - GRAVITY) * VERTICAL_DRAG), height);
    }

    private static Vec3 wishDirection(LocalPlayer player, Minecraft mc) {

        double forward = (mc.options.keyUp.isDown() ? 1 : 0)
                - (mc.options.keyDown.isDown() ? 1 : 0);
        double left = (mc.options.keyLeft.isDown() ? 1 : 0)
                - (mc.options.keyRight.isDown() ? 1 : 0);

        if (forward == 0 && left == 0) {
            return null;
        }

        double yaw = Math.toRadians(player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);

        double wishX = -sin * forward + cos * left;
        double wishZ = cos * forward + sin * left;

        double length = Math.sqrt(wishX * wishX + wishZ * wishZ);

        return new Vec3(wishX / length, 0, wishZ / length);
    }

    private static Vec3 steer(Vec3 velocity, LocalPlayer player, Minecraft mc, boolean strafeGain, double armorMult) {

        double speed = velocity.horizontalDistance();

        if (speed < Config.AIR_STEER_MIN_SPEED.get()) {
            return velocity;
        }

        Vec3 wish = wishDirection(player, mc);

        if (wish == null) {
            return velocity;
        }

        double steer = Config.AIR_STEER_ENABLED.get() ? Config.AIR_STEER.get() : 0.0;

        double newX = velocity.x + wish.x * steer;
        double newZ = velocity.z + wish.z * steer;

        double newLength = Math.sqrt(newX * newX + newZ * newZ);

        if (newLength < 1.0E-6) {
            return velocity;
        }

        Vec3 steered = new Vec3(newX / newLength * speed, 0, newZ / newLength * speed);

        boolean forwardAndSide = (mc.options.keyUp.isDown() || !Config.STRAFE_NEEDS_FORWARD.get())
                && !mc.options.keyDown.isDown()
                && mc.options.keyLeft.isDown() != mc.options.keyRight.isDown();

        if (!strafeGain || !Config.STRAFE_GAIN_ENABLED.get() || !forwardAndSide) {
            return steered;
        }

        double cap = Config.maxSpeed();

        if (speed >= cap) {
            return steered;
        }

        Vec3 heading = new Vec3(steered.x / speed, 0, steered.z / speed);
        double along = wish.x * heading.x + wish.z * heading.z;
        Vec3 side = new Vec3(wish.x - heading.x * along, 0, wish.z - heading.z * along);

        Vec3 grown = steered.add(side.scale(Config.STRAFE_GAIN.get() * armorMult));
        double grownLength = grown.horizontalDistance();

        if (grownLength > cap && grownLength > 1.0E-6) {
            grown = grown.scale(cap / grownLength);
        }

        return grown;
    }

    private static void stop() {
        stop(false);
    }

    private static void stop(boolean carryMomentum) {

        if (carryMomentum && sliding && airborne) {
            momentum = slideVelocity;
            momentumActive = true;
            strafeJump = false;
        }

        sliding = false;
        slidingFromVault = false;
        airborne = false;
        slideVelocity = Vec3.ZERO;
        boostCooldown = Config.SLIDE_BOOST_COOLDOWN_TICKS.get();
        SlidePacket.send(false);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        // Read the next world's default again instead of keeping this one's on/off state
        enabled = true;
        enabledInitialised = false;
        toldDisabled = false;
        sliding = false;
        slidingFromVault = false;
        airborne = false;
        slideVelocity = Vec3.ZERO;
        slideHitCooldownMs.clear();
        boostCooldown = 0;
        previousSlideDown = false;
        previousOnGround = false;
        previousJumpDown = false;
        lastMove = Vec3.ZERO;
        fallTicks = 0;
        impactVy = 0;
        strafeJump = false;
        airJumpsUsed = 0;
        ticksSinceJumpPress = 1000;
        resetWallState();
    }
}
