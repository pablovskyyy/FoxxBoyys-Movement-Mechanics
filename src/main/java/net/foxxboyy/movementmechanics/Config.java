package net.foxxboyy.movementmechanics;

import java.util.List;

import net.minecraft.resources.ResourceLocation;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * SERVER config: register it with ModConfig.Type.SERVER in the main mod class.
 * NeoForge syncs it to every client that joins, so all players on a server share
 * the same values. Check Config.SPEC.isLoaded() before reading values from
 * code that can run when no world/server is joined.
 */
public class Config {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final class DoubleSetting {
        private final ModConfigSpec.DoubleValue value;

        private DoubleSetting(ModConfigSpec.DoubleValue value) {
            this.value = value;
        }

        public double get() {
            return value.get();
        }
    }

    public static final class IntSetting {
        private final ModConfigSpec.IntValue value;

        private IntSetting(ModConfigSpec.IntValue value) {
            this.value = value;
        }

        public int get() {
            return value.get();
        }
    }

    public static final class BoolSetting {
        private final ModConfigSpec.BooleanValue value;

        private BoolSetting(ModConfigSpec.BooleanValue value) {
            this.value = value;
        }

        public boolean get() {
            return value.get();
        }
    }

    private static DoubleSetting dbl(String name, String comment, double min, double max,
                                     double def) {
        return new DoubleSetting(
                BUILDER.comment(comment).defineInRange(name, def, min, max));
    }

    private static IntSetting num(String name, String comment, int min, int max,
                                  int def) {
        return new IntSetting(
                BUILDER.comment(comment).defineInRange(name, def, min, max));
    }

    private static BoolSetting bool(String name, String comment, boolean def) {
        return new BoolSetting(
                BUILDER.comment(comment).define(name, def));
    }

    // General
    public static final ModConfigSpec.BooleanValue ENABLED_BY_DEFAULT;
    public static final ModConfigSpec.BooleanValue ALLOW_PLAYER_TOGGLE;
    public static final ModConfigSpec.BooleanValue AUTO_SPRINT;

    // Slide
    public static final BoolSetting SLIDE_REQUIRES_GROUND;
    public static final BoolSetting SLIDE_REQUIRES_HOLD;
    public static final DoubleSetting START_SPEED;
    public static final DoubleSetting MIN_SPEED;
    public static final DoubleSetting BOOST;
    public static final DoubleSetting FRICTION;
    public static final DoubleSetting SLIDE_HITBOX_HEIGHT;
    public static final DoubleSetting STAIR_SLIDE_TRANSFER;
    public static final DoubleSetting SLIDE_BOOST_ADD;
    public static final DoubleSetting SLIDE_DECEL;
    public static final IntSetting MAX_SLIDE_TICKS;

    // Jumping
    public static final DoubleSetting JUMP_MIN_FRACTION;
    public static final DoubleSetting JUMP_ADD;
    public static final DoubleSetting JUMP_HEIGHT;
    public static final DoubleSetting MAX_SPEED;
    public static final DoubleSetting NORMAL_JUMP_HEIGHT;
    public static final BoolSetting BUNNY_HOP;
    public static final BoolSetting NORMAL_JUMP_ADDS_SPEED;

    // Air control
    public static final DoubleSetting AIR_DRAG;
    public static final DoubleSetting AIR_STEER;
    public static final DoubleSetting AIR_STEER_MIN_SPEED;
    public static final BoolSetting AIR_CONTROL_NORMAL_JUMPS;
    public static final BoolSetting STRAFE_GAIN_ENABLED;
    public static final DoubleSetting STRAFE_GAIN;

    // Wall run
    public static final BoolSetting WALLS_ENABLED;
    public static final DoubleSetting WALL_MIN_SIZE;
    public static final DoubleSetting WALL_CHECK_DISTANCE;
    public static final DoubleSetting WALL_MIN_HEIGHT;
    public static final BoolSetting WALL_RUN_REQUIRES_FORWARD;
    public static final DoubleSetting WALL_RUN_VELOCITY_TRANSFER;
    public static final DoubleSetting WALL_RUN_MIN_SPEED;
    public static final DoubleSetting WALL_RUN_SPEED_MULTIPLIER;
    public static final DoubleSetting WALL_RUN_FRICTION;
    public static final DoubleSetting WALL_RUN_GRAVITY;
    public static final IntSetting WALL_RUN_MAX_TICKS;
    public static final IntSetting WALL_COOLDOWN_TICKS;

    // Wall jump
    public static final BoolSetting WALL_JUMPS_ENABLED;
    public static final DoubleSetting WALL_JUMP_HEIGHT;
    public static final DoubleSetting WALL_JUMP_PUSH;
    public static final DoubleSetting WALL_JUMP_KEEP_SPEED;

    // Gravity
    public static final DoubleSetting GRAVITY_SCALE;
    public static final DoubleSetting FALL_ACCELERATION;
    public static final DoubleSetting FALL_MAX_SPEED;

    // Grappling hook / Katana
    public static final BoolSetting GRAPPLE_ENABLED;
    public static final BoolSetting GRAPPLE_MOB_ENABLED;
    public static final BoolSetting GRAPPLE_PLAYER_ENABLED;
    public static final DoubleSetting GRAPPLE_RANGE;
    public static final DoubleSetting GRAPPLE_SNAP_RADIUS;
    public static final DoubleSetting GRAPPLE_MOB_SNAP_RADIUS;
    public static final DoubleSetting GRAPPLE_ROPE_FACTOR;
    public static final DoubleSetting GRAPPLE_REEL_SPEED;
    public static final DoubleSetting GRAPPLE_SPEED_SCALE;
    public static final DoubleSetting GRAPPLE_INITIAL_VELOCITY_WEIGHT;
    public static final DoubleSetting GRAPPLE_DRAG;
    public static final DoubleSetting GRAPPLE_MAX_SPEED;
    public static final DoubleSetting GRAPPLE_SLICE_MIN_SPEED;
    public static final DoubleSetting GRAPPLE_SLICE_BASE_DAMAGE;
    public static final DoubleSetting GRAPPLE_SLICE_DAMAGE_PER_SPEED;
    public static final DoubleSetting GRAPPLE_SLICE_MAX_DAMAGE;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> GRAPPLE_SNAP_BLOCKS;
    public static final DoubleSetting GRAPPLE_BLOCK_SNAP_RADIUS;
    public static final DoubleSetting GRAPPLE_BLOCK_PULL_SPEED;
    public static final DoubleSetting GRAPPLE_BLOCK_STOP_DISTANCE;
    public static final DoubleSetting GRAPPLE_MOB_SNAP_SPEED_BONUS;
    public static final DoubleSetting GRAPPLE_MOB_SNAP_FULL_SPEED;
    public static final DoubleSetting LEDGE_STEP_HEIGHT;
    public static final DoubleSetting GRAPPLE_ELYTRA_BOOST;
    public static final DoubleSetting GRAPPLE_ELYTRA_MAX_SPEED;
    public static final IntSetting SLIDE_BOOST_COOLDOWN_TICKS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> GRAPPLE_NO_HOOK_BLOCKS;
    public static final DoubleSetting GRAPPLE_NO_HOOK_SEARCH_RADIUS;
    public static final ModConfigSpec SPEC;

    static {
        BUILDER.push("general");

        ENABLED_BY_DEFAULT = BUILDER
                .comment("Whether the movement mechanics are on when the game starts (the keybind toggles them)")
                .define("enabledByDefault", true);

        ALLOW_PLAYER_TOGGLE = BUILDER
                .comment("Let players switch the mechanics off with the keybind. "
                        + "Set to false so everyone on the server has exactly the same movement "
                        + "(enabledByDefault is then the server-wide switch)")
                .define("allowPlayerToggle", true);

        AUTO_SPRINT = BUILDER
                .comment("Automatically sprint while holding forward (never while flying)")
                .define("autoSprint", true);

        LEDGE_STEP_HEIGHT = dbl("ledgeStepHeight",
                "While sliding, wall running, grappling or airborne, pop up over ledges up to this high (blocks) "
                        + "instead of catching on them. 0 = off",
                0.0, 1.5, 1.0);

        BUILDER.pop();

        BUILDER.push("slide");

        SLIDE_REQUIRES_GROUND = bool("slideRequiresGround",
                "Require the player to be on the ground to start a slide",
                false);

        SLIDE_REQUIRES_HOLD = bool("slideRequiresHold",
                "The slide ends as soon as the sprint key is released",
                true);

        START_SPEED = dbl("startSpeed",
                "Minimum speed (blocks per tick) needed to start a slide. Walking is about 0.22, sprinting about 0.28. "
                        + "Karlson needs 0.5 m/s = 0.02 here",
                0.0, 2.0, 0.1);

        MIN_SPEED = dbl("minSpeed",
                "The slide ends when it slows below this speed (blocks per tick)",
                0.0, 2.0, 0.02);

        BOOST = dbl("boost",
                "Speed multiplier applied when the slide starts (Karlson-style slides use boostAdd instead, so 1.0)",
                0.0, 5.0, 1.0);

        SLIDE_BOOST_ADD = dbl("boostAdd",
                "Flat speed (blocks per tick) added when the slide starts. Karlson's crouch kick is a fixed push "
                        + "(400 N for one physics step), not a multiplier: 0.36 here = Karlson scaled to Minecraft",
                0.0, 2.0, 0.36);

        SLIDE_BOOST_COOLDOWN_TICKS = num("slideBoostCooldownTicks",
                "Ticks after a slide ends before a new slide gets the start boost again (20 ticks = 1 second)",
                0, 200, 20);

        SLIDE_DECEL = dbl("slideDecel",
                "Flat speed (blocks per tick) lost every tick while sliding on the ground. Karlson's slide "
                        + "friction is a constant braking force, so the slide slows in a straight line",
                0.0, 0.5, 0.0405);

        FRICTION = dbl("friction",
                "Per-tick speed multiplier while sliding on the ground, applied on top of slideDecel. "
                        + "1.0 = off (Karlson only has the flat slideDecel). Lower = the slide stops sooner",
                0.0, 1.0, 1.0);

        SLIDE_HITBOX_HEIGHT = dbl("slideHitboxHeight",
                "Hitbox height while sliding (blocks)",
                0.2, 1.8, 0.7);

        MAX_SLIDE_TICKS = num("maxSlideTicks",
                "Server-side safety limit: a slide is force-ended after this many ticks",
                1, 10000, 400);

        STAIR_SLIDE_TRANSFER = dbl("stairSlideTransfer",
                "Landing on a stair while sliding turns this fraction of your downward speed into speed "
                        + "toward the downhill side of the stair. 0 = off (a ground slide then also ends when "
                        + "you slide off an edge). Negative values push uphill instead",
                -2.0, 2.0, 0.5);

        BUILDER.pop();

        BUILDER.push("slideJump");

        JUMP_MIN_FRACTION = dbl("jumpMinFraction",
                "Jumping only boosts the slide if speed is at least this fraction of the starting speed (0 = always)",
                0.0, 1.0, 0.0);

        JUMP_ADD = dbl("jumpAdd",
                "Speed (blocks per tick) added by a slide jump (Karlson has no slide-jump bonus)",
                0.0, 2.0, 0.0);

        JUMP_HEIGHT = dbl("jumpHeight",
                "Slide jump height in blocks (a vanilla jump is about 1.25). Karlson: ~2.7 blocks",
                0.0, 10.0, 1.6);

        MAX_SPEED = dbl("maxSpeed",
                "Speed cap (blocks per tick) for jumps, wall runs, wall jumps and strafe gain. "
                        + "Karlson's maxSpeed is 20 m/s = 0.9 here",
                0.0, 5.0, 0.9);

        NORMAL_JUMP_HEIGHT = dbl("normalJumpHeight",
                "Height in blocks of normal jumps from the ground (0 = vanilla). Karlson: ~2.7 blocks",
                0.0, 10.0, 1.3);

        BUNNY_HOP = bool("bunnyHop",
                "Keep your speed when you land and jump again while holding jump",
                true);

        NORMAL_JUMP_ADDS_SPEED = bool("normalJumpAddsSpeed",
                "Jumping while not sliding adds speed (the vanilla sprint-jump boost). "
                        + "Off = a jump keeps exactly the speed you had; only slide jumps add speed",
                false);

        BUILDER.pop();

        BUILDER.push("airControl");

        AIR_DRAG = dbl("airDrag",
                "Per-tick speed multiplier while airborne during a slide, wall jump or bunny hop (1.0 = no drag)",
                0.0, 1.0, 1.0);

        AIR_STEER = dbl("airSteer",
                "How sharply movement keys turn your velocity in the air. Higher = sharper. "
                        + "0.10 = Karlson's air acceleration scaled to Minecraft",
                0.0, 1.0, 0.10);

        AIR_STEER_MIN_SPEED = dbl("airSteerMinSpeed",
                "No air steering below this speed (blocks per tick)",
                0.0, 2.0, 0.02);

        AIR_CONTROL_NORMAL_JUMPS = bool("airControlNormalJumps",
                "Also allow air steering on normal jumps",
                true);

        STRAFE_GAIN_ENABLED = bool("strafeGainEnabled",
                "Strafe jumping: holding left/right (A/D) in the air on a normal jump or bunny hop adds speed, "
                        + "like Karlson's air force. Holding only forward/back never adds speed",
                true);

        STRAFE_GAIN = dbl("strafeGain",
                "Speed (blocks per tick) added per tick of ideal strafing, applied sideways to your velocity "
                        + "(speed grows as sqrt(v^2 + gain^2), so it is fast at low speed and slows near the cap). "
                        + "0.064 matches Karlson; stops at maxSpeed",
                0.0, 0.5, 0.064);

        BUILDER.pop();

        BUILDER.push("wallRun");

        WALLS_ENABLED = bool("wallsEnabled",
                "Enable wall running (and jumping off the wall you run on)",
                true);

        WALL_MIN_SIZE = dbl("wallMinSize",
                "Minimum height (blocks) of a wall for wall running, sliding on it and wall jumping",
                0.5, 10.0, 2.0);

        WALL_RUN_REQUIRES_FORWARD = bool("wallRunRequiresForward",
                "Hold forward to start and keep a wall run (off = you just slide along the wall)",
                false);

        WALL_RUN_VELOCITY_TRANSFER = dbl("wallRunVelocityTransfer",
                "Share of the speed pointing INTO the wall that is redirected along it when a wall run starts. "
                        + "0 = the slide speed depends on the angle: hitting the wall side-on keeps all your speed, "
                        + "head-on or back-first gives none. 1.0 = every hit turns all your speed into a slide",
                0.0, 1.5, 0.0);

        WALL_CHECK_DISTANCE = dbl("wallCheckDistance",
                "How close (blocks) a wall must be to count as touching it",
                0.05, 1.0, 0.25);

        WALL_MIN_HEIGHT = dbl("wallMinHeight",
                "A wall run can only start when you are at least this many blocks above the ground",
                0.0, 5.0, 0.8);

        WALL_RUN_MIN_SPEED = dbl("wallRunMinSpeed",
                "Minimum speed (blocks per tick) along the wall needed to start a wall run",
                0.0, 2.0, 0.1);

        WALL_RUN_SPEED_MULTIPLIER = dbl("wallRunSpeedMultiplier",
                "Speed multiplier applied when a wall run starts",
                0.0, 5.0, 1.0);

        WALL_RUN_FRICTION = dbl("wallRunFriction",
                "Per-tick speed multiplier while wall running (1.0 = no loss)",
                0.0, 1.0, 1.0);

        WALL_RUN_GRAVITY = dbl("wallRunGravity",
                "How fast you sink while wall running (blocks per tick, per tick). 0 = you stay level",
                0.0, 0.2, 0.015);

        WALL_RUN_MAX_TICKS = num("wallRunMaxTicks",
                "A wall run ends after this many ticks (20 ticks = 1 second)",
                1, 1000, 60);

        WALL_COOLDOWN_TICKS = num("wallCooldownTicks",
                "Ticks after a wall run or wall jump before you can attach to a wall again",
                0, 100, 10);

        BUILDER.pop();

        BUILDER.push("wallJump");

        WALL_JUMPS_ENABLED = bool("wallJumpsEnabled",
                "Jump off the wall you are running on",
                true);

        WALL_JUMP_HEIGHT = dbl("wallJumpHeight",
                "Wall jump height in blocks (a vanilla jump is about 1.25)",
                0.0, 10.0, 2.69);

        WALL_JUMP_PUSH = dbl("wallJumpPush",
                "Speed (blocks per tick) a wall jump pushes you away from the wall",
                0.0, 2.0, 0.3);

        WALL_JUMP_KEEP_SPEED = dbl("wallJumpKeepSpeed",
                "Fraction of your speed along the wall that a wall jump keeps",
                0.0, 2.0, 1.0);

        BUILDER.pop();

        BUILDER.push("gravity");

        GRAVITY_SCALE = dbl("gravityScale",
                "Strength of gravity in the air compared to vanilla (1.0). Lower = floatier jumps. "
                        + "Jump heights stay the same, they just take longer. Karlson is much snappier than vanilla "
                        + "(its jumps are 2.7 blocks high but last only ~0.6 s), hence 2.12",
                0.1, 4.0, 1);

        FALL_ACCELERATION = dbl("fallAcceleration",
                "While falling, the extra downward pull grows by this much (blocks per tick, per tick) every tick, "
                        + "so the fall keeps speeding up the longer it lasts. 0 = constant fall speed",
                0.0, 0.05, 0.003);

        FALL_MAX_SPEED = dbl("fallMaxSpeed",
                "The fall acceleration never pushes you faster than this (blocks per tick)",
                0.5, 10.0, 6.0);

        BUILDER.pop();

        BUILDER.push("grapple");

        GRAPPLE_ENABLED = bool("grappleEnabled",
                "Allow the grappling hook item to be used",
                true);

        GRAPPLE_MOB_ENABLED = bool("grappleMobEnabled",
                "Allow the grappling hook to attach to mobs and follow them",
                true);

        GRAPPLE_PLAYER_ENABLED = bool("grapplePlayerEnabled",
                "Allow the grappling hook to attach to and slice other players",
                true);

        GRAPPLE_RANGE = dbl("grappleRange",
                "How far (blocks) the hook can reach",
                5.0, 200.0, 50.0);

        GRAPPLE_SNAP_RADIUS = dbl("grappleSnapRadius",
                "When you are not aiming exactly at a block, the hook looks for a wall this close (blocks) to your "
                        + "aim and attaches to the nearest point on it. 0 = only attach where you point exactly",
                0.0, 8.0, 3.0);

        GRAPPLE_MOB_SNAP_RADIUS = dbl("grappleMobSnapRadius",
                "How close (blocks) to your aim ray a mob can be to snap-target. 0 = require a direct hit",
                0.0, 6.0, 2.5);

        GRAPPLE_ROPE_FACTOR = dbl("grappleRopeFactor",
                "When the hook attaches, the rope is reeled in to this share of the distance to the attach point "
                        + "(Karlson uses 0.8). After that its length never changes. 1.0 = no reeling in",
                0.1, 1.0, 0.8);

        GRAPPLE_REEL_SPEED = dbl("grappleReelSpeed",
                "How fast (blocks per tick) the rope is reeled in right after attaching",
                0.05, 4.0, 0.7);

        GRAPPLE_SPEED_SCALE = dbl("grappleSpeedScale",
                "Overall multiplier for grappling reel and max pull speed",
                0.25, 2.5, 1.0);

        GRAPPLE_INITIAL_VELOCITY_WEIGHT = dbl("grappleInitialVelocityWeight",
                "How much your speed at hook attach boosts reel speed (0 = ignore initial velocity)",
                0.0, 4.0, 1.0);

        GRAPPLE_DRAG = dbl("grappleDrag",
                "Per-tick speed multiplier while hooked and in the air (1.0 = a swing never loses speed)",
                0.9, 1.0, 0.996);

        GRAPPLE_MAX_SPEED = dbl("grappleMaxSpeed",
                "Speed cap (blocks per tick) while hooked, so a swing can't run away",
                0.2, 6.0, 2.0);

        GRAPPLE_SLICE_MIN_SPEED = dbl("grappleSliceMinSpeed",
                "Minimum player speed (blocks per tick) required for a grapple-katana slice to trigger",
                0.0, 4.0, 0.35);

        GRAPPLE_SLICE_BASE_DAMAGE = dbl("grappleSliceBaseDamage",
                "Base damage dealt by a grapple-katana slice before speed scaling",
                0.0, 100.0, 5.0);

        GRAPPLE_SLICE_DAMAGE_PER_SPEED = dbl("grappleSliceDamagePerSpeed",
                "Additional damage dealt per block/tick of player speed",
                0.0, 100.0, 10.0);

        GRAPPLE_SLICE_MAX_DAMAGE = dbl("grappleSliceMaxDamage",
                "Maximum damage dealt by a grapple-katana slice",
                1.0, 500.0, 50.0);

        GRAPPLE_SNAP_BLOCKS = BUILDER
                .comment("Blocks the hook snaps to like mobs, as block ids (\"modid:block_name\"). "
                        + "Blocks that can hang, such as lanterns, only count while hanging. "
                        + "Ids from mods that aren't installed are ignored. Empty list = off")
                .defineListAllowEmpty("snapBlocks",
                        List.of("minecraft:lantern", "minecraft:soul_lantern"),
                        () -> "minecraft:lantern",
                        entry -> entry instanceof String id && ResourceLocation.tryParse(id) != null);

        GRAPPLE_BLOCK_SNAP_RADIUS = dbl("blockSnapRadius",
                "How far (blocks) beyond the edges of a snapBlocks block your aim can be and still snap to it",
                0.0, 3.0, 0.8);

        GRAPPLE_BLOCK_PULL_SPEED = dbl("blockPullSpeed",
                "Reel speed toward snapBlocks blocks, as a multiplier of the normal reel speed",
                0.1, 1.5, 0.6);

        GRAPPLE_BLOCK_STOP_DISTANCE = dbl("blockStopDistance",
                "The pull toward a snapBlocks block stops this far (blocks) from it, "
                        + "measured from the middle of the player",
                0.3, 6.0, 1.6);

        GRAPPLE_MOB_SNAP_SPEED_BONUS = dbl("mobSnapSpeedBonus",
                "Extra mob snap distance (blocks) added gradually as you move faster. 0 = off",
                0.0, 5.0, 1.0);

        GRAPPLE_MOB_SNAP_FULL_SPEED = dbl("mobSnapFullSpeed",
                "Speed (blocks per tick) at which the full mobSnapSpeedBonus applies",
                0.4, 6.0, 1.2);

        GRAPPLE_ELYTRA_BOOST = dbl("elytraGrappleBoost",
                "Speed (blocks per tick) the hook adds every tick while you glide with an elytra. 0 = off",
                0.0, 0.5, 0.08);

        GRAPPLE_ELYTRA_MAX_SPEED = dbl("elytraGrappleMaxSpeed",
                "The elytra boost stops at this speed (blocks per tick). Dives can still go faster",
                0.5, 4.0, 2.5);

        GRAPPLE_NO_HOOK_BLOCKS = BUILDER
                .comment("Blocks the hook can't attach to, as block ids (\"modid:block_name\"). Aiming at one "
                        + "moves the hook to the nearest block it can attach to. Empty list = off")
                .defineListAllowEmpty("noHookBlocks",
                        List.of("minecraft:slime_block", "minecraft:honey_block"),
                        () -> "minecraft:slime_block",
                        entry -> entry instanceof String id && ResourceLocation.tryParse(id) != null);

        GRAPPLE_NO_HOOK_SEARCH_RADIUS = dbl("noHookSearchRadius",
                "How far (blocks) from the aimed point on a noHookBlocks block to look for a block to hook instead",
                0.0, 8.0, 4.0);

        BUILDER.pop();

        SPEC = BUILDER.build();
    }
}