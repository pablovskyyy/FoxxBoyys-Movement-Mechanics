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
    private static final double VANILLA_JUMP_VELOCITY = 0.42;
    private static final double GRAVITY = 0.08;
    private static final double VERTICAL_DRAG = 0.98;

    private static final double WALL_RUN_MAX_FALL = 0.4;
    private static final double WALL_PRESS = 0.05;

    private static final double LEDGE_STEP_MIN_SPEED = 0.15;

    private static final double BHOP_MIN_SPEED = 0.12;

    private static final int LANDING_GRACE_TICKS = 5;

    private static final long SLIDE_HIT_COOLDOWN_MS = 450L;

    private static final double WALL_SAMPLE_STEP = 0.125;
    private static final double WALL_SAMPLE_HEIGHT = 0.1;

    private static final Vec3[] DIRS = {
            new Vec3(1, 0, 0),
            new Vec3(-1, 0, 0),
            new Vec3(0, 0, 1),
            new Vec3(0, 0, -1)
    };

    private static boolean enabled = true;
    private static boolean enabledInitialised = false;

    private static boolean sliding = false;
    private static boolean slidingFromVault = false;
    private static boolean airborne = false;
    private static boolean previousSlideDown = false;
    private static boolean previousOnGround = false;
    private static Vec3 slideVelocity = Vec3.ZERO;
    private static double startSpeed = 0;
    private static int boostCooldown = 0;
    private static final Map<Integer, Long> slideHitCooldownMs = new HashMap<>();

    private static boolean previousJumpDown = false;
    private static boolean wallRunning = false;
    private static Vec3 wallDir = Vec3.ZERO;
    private static Vec3 runDir = Vec3.ZERO;
    private static double runSpeed = 0;
    private static double runVy = 0;
    private static int runTicks = 0;
    private static int wallCooldown = 0;

    private static boolean momentumActive = false;
    private static Vec3 momentum = Vec3.ZERO;

    private static boolean strafeJump = false;
    private static int groundTicks = 0;
    private static int airJumpsUsed = 0;
    private static int ticksSinceJumpPress = 1000;

    private static final int HOP_TIMING_TICKS = 3;

    private static Vec3 lastMove = Vec3.ZERO;
    private static final Vec3[] moveHistory = {Vec3.ZERO, Vec3.ZERO, Vec3.ZERO};

    private record WallEntry(Vec3 runDir, double speed) {}

    private static int fallTicks = 0;
    private static double impactVy = 0;
    private static double fallPeak = 0;
    private static boolean grabbing = false;
    private static boolean grabUsed = false;
    private static int bounceTicks = 0;
    private static boolean pickClimbing = false;
    private static double pickClimbY = 0;
    private static double pickClimbed = 0;
    private static final double PICK_CLIMB_SPEED = 0.06; // about half a ladder
    private static final double PICK_STRAFE_SPEED = 0.1;
    private static int pickClimbTicks = 0;
    private static final double AIR_LEDGE_STEP = 0.2;
    // Height of the last footing, for the Balanced wall run limit
    private static double takeoffY = 0;
    // Set by a real fall, so pickaxes can't catch you until you land. A jump stays under this height
    private static boolean pickFallBlocked = false;
    private static final double PICK_FALL_BLOCKS = 3.0;
    // Extra sinking per tick while grabbing in the heaviest armor
    private static final double GRAB_ARMOR_GRAVITY = 0.012;
    private static int wallLostTicks = 0;
    private static final int WALL_GAP_TICKS = 5;

    private static void initEnabled() {
        if (!enabledInitialised) {
            enabled = Config.ENABLED_BY_DEFAULT.get();
            enabledInitialised = true;
        }
    }

    private static boolean canMove(LocalPlayer player) {
        return player.isAlive() && !player.isInWater() && !player.isPassenger();
    }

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
        // In the air only clip over a small lip, or a jump short of the top snaps you onto the wall
        if (!player.onGround() && !GrappleClient.isHooked()) {
            max = Math.min(max, AIR_LEDGE_STEP);
        }

        for (double up = 0.0625; up <= max; up += 0.0625) {
            double lift = up + 0.001;

            if (SableCompat.noCollision(player, box.move(0, lift, 0))
                    && SableCompat.noCollision(player, ahead.move(0, lift, 0))) {
                player.setPos(player.getX(), player.getY() + lift, player.getZ());
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onSlideInput(MovementInputUpdateEvent event) {
        if (sliding && event.getEntity() instanceof LocalPlayer) {
            event.getInput().shiftKeyDown = false;
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        while (Keys.TOGGLE.consumeClick()) {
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

    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }

        if (!Config.SPEC.isLoaded()) {
            return;
        }

        initEnabled();

        if (!Config.ALLOW_PLAYER_TOGGLE.get()) {
            enabled = Config.ENABLED_BY_DEFAULT.get();
        }

        Minecraft mc = Minecraft.getInstance();

        if (CoverClient.active()) {
            return;
        }

        boolean jumpDown = mc.screen == null && mc.options.keyJump.isDown();
        boolean jumpPressed = jumpDown && !previousJumpDown;
        previousJumpDown = jumpDown;
        ticksSinceJumpPress = jumpPressed ? 0 : Math.min(1000, ticksSinceJumpPress + 1);

        if (!enabled) {
            impactVy = player.getDeltaMovement().y;
            return;
        }

        if (player.getAbilities().flying || player.isFallFlying()) {
            if (sliding) {
                stop();
            }
            resetWallState();
            impactVy = player.getDeltaMovement().y;
            return;
        }

        boolean wasPickClimbing = pickClimbing;
        pickClimbing = false;

        boolean airOk = mc.screen == null
                && canMove(player)
                && !player.onClimbable();

        boolean wallsAllowed = airOk && Config.WALLS_ENABLED.get();
        double armorMult = ArmorMomentum.buildUpMultiplier(player);

        if (GrappleClient.isHooked()) {
            if (sliding) {
                stop();
            }

            resetWallState();
            fallTicks = 0;

            double lift = GrappleStyle.current() == GrappleStyle.KATANA ? lift() : 0;

            if (lift != 0 && !player.onGround()) {
                Vec3 d = player.getDeltaMovement();
                player.setDeltaMovement(d.x, d.y + lift, d.z);
            }

            stepOverLedge(player, player.getDeltaMovement());
            impactVy = player.getDeltaMovement().y;
            return;
        }

        // Climbing with a pickaxe in each hand: up and sideways (sneak to hang), for a limited time
        if (player.onGround() || player.isInWater()) {
            pickClimbTicks = 0;
            pickFallBlocked = false;
        } else if (fallPeak - player.getY() > PICK_FALL_BLOCKS) {
            pickFallBlocked = true;
        }

        // Nearly at the top of a pickaxe climb: vault onto the block
        if (wasPickClimbing && airOk && !player.isShiftKeyDown() && mc.options.keyUp.isDown()
                && ModeMovement.vaultFromClimb(player, wallDirPick)) {
            momentumActive = false;
            fallTicks = 0;
            player.fallDistance = 0;
            impactVy = 0;
            return;
        }

        if (airOk && !sliding && !ModeMovement.isVaulting() && !player.isInWater() && !player.getAbilities().flying && !player.isPassenger()
                && !player.isFallFlying() && ClimbPacket.canClimb(player)
                && !pickFallBlocked
                && pickClimbTicks < Config.PICK_CLIMB_MAX_SECONDS.get() * 20
                && (mc.options.keyUp.isDown() || (wasPickClimbing && (player.isShiftKeyDown()
                || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown())))
                && pickWall(player)
                && (wasPickClimbing || tallEnoughToClimb(player, wallDirPick))) {
            if (wallRunning) {
                endWallRun(false);
            }

            if (!wasPickClimbing) {
                ClimbPacket.send(false);
            } else {
                pickClimbed += Math.max(0.0, player.getY() - pickClimbY);
            }

            while (pickClimbed >= 1.0) {
                pickClimbed -= 1.0;
                ClimbPacket.send(true);
            }

            pickClimbing = true;
            pickClimbY = player.getY();
            momentumActive = false;
            fallTicks = 0;
            player.fallDistance = 0;
            pickClimbTicks++;
            // 1 is left and -1 right, along the wall
            int side = (mc.options.keyLeft.isDown() ? 1 : 0) - (mc.options.keyRight.isDown() ? 1 : 0);
            double strafe = side * PICK_STRAFE_SPEED;
            boolean up = mc.options.keyUp.isDown() && !player.isShiftKeyDown();
            player.setDeltaMovement(wallDirPick.x * WALL_PRESS + wallDirPick.z * strafe,
                    up ? PICK_CLIMB_SPEED : 0, wallDirPick.z * WALL_PRESS - wallDirPick.x * strafe);
            impactVy = 0;
            return;
        }

        if (airOk && !wallRunning && !sliding && ModeMovement.mantle(player, mc, jumpDown)) {
            momentumActive = false;
            fallTicks = 0;
            impactVy = player.getDeltaMovement().y;
            return;
        }

        if (player.onGround() || wallRunning) {
            airJumpsUsed = 0;
        }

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


        impactVy = player.getDeltaMovement().y;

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
            grabUsed = false;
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
                if (!runnableWallAt(player, dir)) {
                    continue;
                }

                WallEntry candidate = wallEntry(player, dir, entry);

                if (candidate != null && (best == null || candidate.speed() > best.speed())) {
                    best = candidate;
                    bestDir = dir;
                }
            }

            if (best != null && best.speed() >= Config.WALL_RUN_MIN_SPEED.get()
                    && player.getY() <= wallRunCeiling() + 0.1) {
                if (sliding) {
                    stop();
                }

                wallRunning = true;
                grabbing = false;
                wallLostTicks = 0;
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

        // Grab: a wall run with no speed, on the wall being looked at
        if (wallsAllowed && Config.WALL_GRAB_ENABLED.get() && !wallRunning && !sliding && !grabUsed && wallCooldown == 0
                && !player.onGround() && !player.isShiftKeyDown() && !player.isFallFlying()
                && player.getDeltaMovement().y <= 0.1 && Math.abs(player.getXRot()) < 60
                && SableCompat.noCollision(player,
                player.getBoundingBox().move(0, -Config.WALL_MIN_HEIGHT.get(), 0))) {
            double yaw = Math.toRadians(player.getYRot());
            Vec3 look = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));

            for (Vec3 dir : DIRS) {
                if (look.dot(dir) > 0.75 && wallAt(player, dir)) {
                    wallRunning = true;
                    grabbing = true;
                    grabUsed = true;
                    wallLostTicks = 0;
                    momentumActive = false;
                    wallDir = dir;
                    runDir = Vec3.ZERO;
                    runSpeed = 0;
                    runVy = 0;
                    runTicks = 0;
                    break;
                }
            }
        }

        if (wallRunning) {
            boolean onHoney = touches(player, wallDir.x, wallDir.z, Config.WALL_CHECK_DISTANCE.get() + 0.07, net.minecraft.world.level.block.Blocks.HONEY_BLOCK);
            double speed = onHoney ? runSpeed * 0.4 : runSpeed;
            if (!grabbing) {
                runVy = Math.min(runVy, Math.max(0.0, wallRunCeiling() - player.getY()));
            }
            stepAroundEdge(player, runDir.scale(speed));
            // No pull into the wall over a gap, so the far edge doesn't catch
            double press = wallLostTicks > 0 ? 0 : WALL_PRESS;
            player.setDeltaMovement(
                    runDir.x * speed + wallDir.x * press,
                    onHoney ? -0.03 : runVy,
                    runDir.z * speed + wallDir.z * press
            );
            stepOverLedge(player, runDir.scale(speed));
            player.fallDistance = 0;
            return;
        }

        if (sliding) {
            if (airborne && mc.screen == null && bounceTicks == 0) {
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

        if (momentumActive) {
            if (mc.screen == null && bounceTicks == 0) {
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

        // Point Blank is closed source, so sprinting just stops while its trigger or sights are held
        boolean pointBlankBusy = Config.mode().karlsonLike() && mc.screen == null
                && (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown())
                && GunCompat.isPointBlankGun(player.getMainHandItem());
        if (pointBlankBusy) {
            player.setSprinting(false);
        }

        if (Config.AUTO_SPRINT.get() && !pointBlankBusy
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

        boolean slideDown = mc.options.keyShift.isDown();
        boolean pressed = slideDown && !previousSlideDown;
        previousSlideDown = slideDown;

        boolean onGround = player.onGround();
        boolean resetPeak = onGround || wallRunning || player.isInWater() || player.onClimbable()
                || player.isFallFlying() || player.getAbilities().flying;
        if (onGround || player.isInWater() || player.onClimbable() || player.getAbilities().flying) {
            takeoffY = player.getY();
        }
        double fallHeight = fallPeak - player.getY();
        fallPeak = resetPeak ? player.getY() : Math.max(fallPeak, player.getY());
        boolean wasOnGround = previousOnGround;
        previousOnGround = onGround;

        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        double moved = Math.sqrt(dx * dx + dz * dz);
        Vec3 prevMove = lastMove;
        lastMove = new Vec3(dx, 0, dz);

        System.arraycopy(moveHistory, 0, moveHistory, 1, moveHistory.length - 1);
        moveHistory[0] = prevMove;

        // Keeps the body square to the wall instead of turning into the sideways movement
        if (pickClimbing) {
            float wallYaw = (float) Math.toDegrees(Math.atan2(-wallDirPick.x, wallDirPick.z));
            player.yBodyRot = net.minecraft.util.Mth.approachDegrees(player.yBodyRotO, wallYaw, 35.0F);
        }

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

        // Slime bounce by fall height, as the fall speed cap makes the vanilla one always the same
        if (!wasOnGround && onGround && !player.isSuppressingBounce() && fallHeight > 0.4
                && player.level().getBlockState(player.mainSupportingBlockPos.orElse(
                        net.minecraft.core.BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ())))
                .is(net.minecraft.world.level.block.Blocks.SLIME_BLOCK)) {
            Vec3 d = player.getDeltaMovement();
            double kept = Config.mode() == MovementMode.KARLSON ? 0.9 : 0.75;
            player.setDeltaMovement(d.x, velocityForHeight(fallHeight * kept), d.z);
            // Not a jump: otherwise the normal jump height overwrites the bounce next tick
            player.setOnGround(false);
            onGround = false;
            previousOnGround = false;
        }

        // Running or sliding into slime throws you back with half the energy (90% of it in Karlson)
        if (player.horizontalCollision && !wallRunning && (sliding || !player.isSuppressingBounce())) {
            boolean hitX = touches(player, Math.signum(prevMove.x), 0, 0.1, net.minecraft.world.level.block.Blocks.SLIME_BLOCK) && Math.abs(prevMove.x) > 0.1;
            boolean hitZ = touches(player, 0, Math.signum(prevMove.z), 0.1, net.minecraft.world.level.block.Blocks.SLIME_BLOCK) && Math.abs(prevMove.z) > 0.1;

            if (hitX || hitZ) {
                // Keeping a share of the energy means keeping its square root of the speed
                Vec3 v = new Vec3(hitX ? -prevMove.x : prevMove.x, 0, hitZ ? -prevMove.z : prevMove.z)
                        .scale(Math.sqrt(Config.mode() == MovementMode.KARLSON ? 0.9 : 0.5));
                double vy = player.getDeltaMovement().y;

                if (sliding) {
                    slideVelocity = v;
                } else {
                    momentum = v;
                    momentumActive = true;
                    strafeJump = false;

                    if (onGround) {
                        // A small hop, or ground friction eats the bounce at once
                        vy = 0.25;
                        player.setOnGround(false);
                        onGround = false;
                        previousOnGround = false;
                    }
                }

                player.setDeltaMovement(v.x, vy, v.z);
                player.horizontalCollision = false;
                bounceTicks = 8;
                wallCooldown = Config.WALL_COOLDOWN_TICKS.get();
            }
        }

        if (player.onGround()) {
            grabUsed = false;
        }

        if (bounceTicks > 0) {
            bounceTicks--;
        }

        if (wallCooldown > 0) {
            wallCooldown--;
        }
        if (boostCooldown > 0) {
            boostCooldown--;
        }

        double armorMult = ArmorMomentum.buildUpMultiplier(player);
        boolean jumpHeld = mc.screen == null && mc.options.keyJump.isDown();

        if (wallRunning) {
            runTicks++;
            runSpeed *= Config.WALL_RUN_FRICTION.get();
            // Honey lets you sink, but only slowly
            boolean onHoney = touches(player, wallDir.x, wallDir.z, Config.WALL_CHECK_DISTANCE.get() + 0.07, net.minecraft.world.level.block.Blocks.HONEY_BLOCK);
            double gravity = Config.WALL_RUN_GRAVITY.get();
            if (grabbing) {
                // 0 with no armor (or leather and chain) up to 1 in full netherite
                double weight = Math.min(1.0, (1.0 - ArmorMomentum.buildUpMultiplier(player)) / 0.45);
                gravity += GRAB_ARMOR_GRAVITY * weight;
            }
            runVy = onHoney ? -0.03 : Math.max(runVy - gravity, -WALL_RUN_MAX_FALL);
            player.fallDistance = 0;

            // Small gaps and lower blocks don't end the run straight away
            wallLostTicks = (grabbing ? wallAt(player, wallDir) : runnableWallAt(player, wallDir)) ? 0 : wallLostTicks + 1;
            boolean lostWall = wallLostTicks > (grabbing ? 0 : WALL_GAP_TICKS)
                    || touches(player, wallDir.x, wallDir.z, Config.WALL_CHECK_DISTANCE.get() + 0.07,
                    net.minecraft.world.level.block.Blocks.SLIME_BLOCK);

            // Turning more than 120 degrees from the wall drops a grab; grabUsed blocks another until landing
            double yaw = Math.toRadians(player.getYRot());
            boolean turnedAway = grabbing
                    && -Math.sin(yaw) * wallDir.x + Math.cos(yaw) * wallDir.z < -0.5;

            boolean endRun = !Config.WALLS_ENABLED.get()
                    || mc.screen != null
                    || onGround
                    || !canMove(player)
                    || (!grabbing && !forwardOk(mc))
                    || (grabbing && (player.isShiftKeyDown() || !Config.WALL_GRAB_ENABLED.get()))
                    || runTicks >= Config.WALL_RUN_MAX_TICKS.get()
                    || (!grabbing && runSpeed < Config.MIN_SPEED.get())
                    || (!grabbing && runTicks > 2 && moved < (onHoney ? 0.02 : 0.05))
                    || lostWall
                    || turnedAway;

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

        boolean leftGroundUp = wasOnGround && !onGround && player.getDeltaMovement().y > 0;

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
            MovementPackets.SlidePacket.send(true);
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

                if (boostCooldown == 0) {
                    double current = slideVelocity.horizontalDistance();
                    double boostScale = 1.0 + (Config.BOOST.get() - 1.0) * armorMult;
                    double boosted = current * boostScale + Config.SLIDE_BOOST_ADD.get() * armorMult;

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
                MovementPackets.SlidePacket.send(true);
            }
            return;
        }

        if (Config.SLIDE_REQUIRES_HOLD.get() && !slideDown && !slidingFromVault) {
            stop(true);
            return;
        }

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
            MovementPackets.SlidePacket.TacklePacket.send(entity.getId(), speed);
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

    /** While grabbing: 1 looking straight at the wall, down to 0 looking along it. 0 otherwise. */
    public static float grabFacing(net.minecraft.world.entity.player.Player player) {
        if (!grabbing || player != Minecraft.getInstance().player) {
            return 0.0F;
        }

        double yaw = Math.toRadians(player.getYRot());
        double dot = -Math.sin(yaw) * wallDir.x + Math.cos(yaw) * wallDir.z;
        return (float) Math.max(0.0, 1.0 - Math.acos(Math.max(-1.0, Math.min(1.0, dot))) / (Math.PI / 2));
    }

    public static boolean isGrabbing(net.minecraft.world.entity.player.Player player) {
        return grabbing && player == Minecraft.getInstance().player;
    }

    private static boolean touches(LocalPlayer player, double x, double z, double distance,
                                   net.minecraft.world.level.block.Block block) {
        return (x != 0 || z != 0) && player.level()
                .getBlockStates(player.getBoundingBox().deflate(0.001, 0.01, 0.001).move(x * distance, 0, z * distance))
                .anyMatch(state -> state.is(block));
    }

    /** Moves slightly out from the wall when a block sticking out a bit further is in the way. */
    private static void stepAroundEdge(LocalPlayer player, Vec3 step) {
        AABB ahead = player.getBoundingBox().deflate(0, 0.01, 0).move(step.x, 0, step.z);

        if (step.lengthSqr() < 1.0E-4 || SableCompat.noCollision(player, ahead)) {
            return;
        }

        for (double out = 0.0625; out <= 0.25; out += 0.0625) {
            double x = -wallDir.x * out;
            double z = -wallDir.z * out;

            if (SableCompat.noCollision(player, ahead.move(x, 0, z))
                    && SableCompat.noCollision(player, player.getBoundingBox().deflate(0, 0.01, 0).move(x, 0, z))) {
                player.setPos(player.getX() + x, player.getY(), player.getZ() + z);
                return;
            }
        }
    }

    private static Vec3 wallDirPick = Vec3.ZERO;

    /** Whether there is a wall right in front, and remembers which way it is. */
    private static boolean pickWall(LocalPlayer player) {
        double yaw = Math.toRadians(player.getYRot());
        Vec3 look = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));

        for (Vec3 dir : DIRS) {
            if (look.dot(dir) > 0.7
                    && !SableCompat.noCollision(player, player.getBoundingBox().move(dir.x * 0.1, 0, dir.z * 0.1))
                    && !touches(player, dir.x, dir.z, 0.1, net.minecraft.world.level.block.Blocks.SLIME_BLOCK)) {
                wallDirPick = dir;
                return true;
            }
        }

        return false;
    }

    /** Share of the pickaxe climbing time left: 1 when untouched, 0 when used up. */
    /** Whether the wall being faced is at least 2 blocks tall, counted from its foot. */
    private static boolean tallEnoughToClimb(LocalPlayer player, Vec3 wall) {
        final double step = 0.125;
        int solid = 0;
        for (double y = step / 2; y < 2.0 && solidAt(player, wall, 0.45, y); y += step) {
            solid++;
        }
        // Down the wall too, as far as there is open air on the player's side, for a mid-jump start
        for (double y = -step / 2; y > -2.0 && !solidAt(player, wall, 0.0, y)
                && solidAt(player, wall, 0.45, y); y -= step) {
            solid++;
        }
        return solid * step >= 2.0;
    }

    private static boolean solidAt(LocalPlayer player, Vec3 wall, double ahead, double up) {
        Vec3 probe = player.position().add(wall.x * ahead, up, wall.z * ahead);
        return !SableCompat.noCollision(player, net.minecraft.world.phys.AABB.ofSize(probe, 0.1, 0.05, 0.1));
    }

    static float pickClimbLeft() {
        int max = Config.PICK_CLIMB_MAX_SECONDS.get() * 20;
        return Math.max(0.0F, 1.0F - (float) pickClimbTicks / max);
    }

    public static boolean isPickClimbing(net.minecraft.world.entity.player.Player player) {
        if (player != Minecraft.getInstance().player) {
            return PickClimbPacket.CLIENT.containsKey(player.getId());
        }
        return pickClimbing;
    }

    /** The way the body faces while pick climbing: towards the wall. */
    static float pickWallYaw() {
        return (float) Math.toDegrees(Math.atan2(-wallDirPick.x, wallDirPick.z));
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

        if (into < -0.15) {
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

    /** In Balanced a wall run can't take you above the top of a normal jump. */
    private static double wallRunCeiling() {
        if (Config.mode() != MovementMode.BALANCED) {
            return Double.MAX_VALUE;
        }
        double jump = Config.NORMAL_JUMP_HEIGHT.get();
        return takeoffY + (jump > 0 ? jump : 1.25);
    }

    private static boolean wallAt(LocalPlayer player, Vec3 dir) {
        return wallAt(player, dir, Config.WALL_MIN_SIZE.get(), 0.0);
    }

    /** Running needs two blocks of wall beside you, up to head height, so you can't run along the top edge. */
    private static boolean runnableWallAt(LocalPlayer player, Vec3 dir) {
        return wallAt(player, dir, Math.max(2.0, Config.WALL_MIN_SIZE.get()), 1.5);
    }

    /** A wall at least minSize tall that reaches at least minReach above the feet. */
    private static boolean wallAt(LocalPlayer player, Vec3 dir, double minSize, double minReach) {
        double dist = Config.WALL_CHECK_DISTANCE.get();

        if (touches(player, dir.x, dir.z, dist + 0.07, net.minecraft.world.level.block.Blocks.SLIME_BLOCK)) {
            return false;
        }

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

                if (touchesBody && tallEnough && runTop >= box.minY + minReach) {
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
        MovementPackets.SlidePacket.send(false);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        enabled = true;
        enabledInitialised = false;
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
