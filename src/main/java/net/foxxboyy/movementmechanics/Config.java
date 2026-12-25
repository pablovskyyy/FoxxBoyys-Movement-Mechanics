package net.foxxboyy.movementmechanics;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.resources.ResourceLocation;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final class DoubleSetting {
        private final ModConfigSpec.DoubleValue[] values;
        private final BoolSetting toggle;
        private final double offValue;

        private DoubleSetting(ModConfigSpec.DoubleValue[] values, BoolSetting toggle, double offValue) {
            this.values = values;
            this.toggle = toggle;
            this.offValue = offValue;
        }

        private DoubleSetting gatedBy(BoolSetting toggle, double offValue) {
            return new DoubleSetting(values, toggle, offValue);
        }

        public double get() {
            return toggle == null || toggle.get() ? values[profile()].get() : offValue;
        }
    }

    public static final class IntSetting {
        private final ModConfigSpec.IntValue[] values;

        private IntSetting(ModConfigSpec.IntValue[] values) {
            this.values = values;
        }

        public int get() {
            return values[profile()].get();
        }
    }

    public static final class BoolSetting {
        private final ModConfigSpec.BooleanValue[] values;

        private BoolSetting(ModConfigSpec.BooleanValue[] values) {
            this.values = values;
        }

        private boolean grapple;

        private BoolSetting allowedInTeamFortress() {
            grapple = true;
            return this;
        }

        public boolean get() {
            if (grapple && mode() == MovementMode.TEAM_FORTRESS && TEAM_FORTRESS_GRAPPLE.get()) {
                return true;
            }
            return values[profile()].get();
        }
    }

    public static final class ListSetting {
        private final ModConfigSpec.ConfigValue<List<? extends String>> value;
        private final BoolSetting toggle;

        private ListSetting(ModConfigSpec.ConfigValue<List<? extends String>> value, BoolSetting toggle) {
            this.value = value;
            this.toggle = toggle;
        }

        public List<? extends String> get() {
            return toggle.get() ? value.get() : List.of();
        }
    }

    private record Profile(MovementMode mode, PlayerClasses.TF2Class tfClass) {
        int index() {
            return tfClass == null ? mode.ordinal() : MovementMode.values().length + tfClass.ordinal();
        }

        Object preset(String name, Object def) {
            return tfClass == null ? ModePresets.get(mode, name, def) : ModePresets.get(tfClass, name, def);
        }
    }

    /** A preset's own value first, then in Team Fortress each class's. */
    static List<ModConfigSpec.BooleanValue> profiles(BoolSetting setting, MovementMode mode) {
        List<ModConfigSpec.BooleanValue> found = new ArrayList<>();
        found.add(setting.values[mode.ordinal()]);
        if (mode == MovementMode.TEAM_FORTRESS) {
            for (int i = MovementMode.values().length; i < setting.values.length; i++) {
                found.add(setting.values[i]);
            }
        }
        return found;
    }

    private static final int PROFILES = MovementMode.values().length + PlayerClasses.TF2Class.values().length;

    private static int profile() {
        MovementMode mode = mode();
        PlayerClasses.TF2Class tfClass = mode == MovementMode.TEAM_FORTRESS ? PlayerClasses.current() : null;
        return new Profile(mode, tfClass).index();
    }

    private record Definition(String section, Consumer<Profile> define) {}

    private static final List<Definition> DEFINITIONS = new ArrayList<>();
    private static String section;

    private static DoubleSetting dbl(String name, String comment, double min, double max, double def) {
        ModConfigSpec.DoubleValue[] values = new ModConfigSpec.DoubleValue[PROFILES];
        DEFINITIONS.add(new Definition(section, p -> values[p.index()] = BUILDER.comment(comment)
                .defineInRange(name, ((Number) p.preset(name, def)).doubleValue(), min, max)));
        return new DoubleSetting(values, null, 0.0);
    }

    private static IntSetting num(String name, String comment, int min, int max, int def) {
        ModConfigSpec.IntValue[] values = new ModConfigSpec.IntValue[PROFILES];
        DEFINITIONS.add(new Definition(section, p -> values[p.index()] = BUILDER.comment(comment)
                .defineInRange(name, ((Number) p.preset(name, def)).intValue(), min, max)));
        return new IntSetting(values);
    }

    private static BoolSetting bool(String name, String comment, boolean def) {
        ModConfigSpec.BooleanValue[] values = new ModConfigSpec.BooleanValue[PROFILES];
        DEFINITIONS.add(new Definition(section, p -> values[p.index()] = BUILDER.comment(comment)
                .define(name, ((Boolean) p.preset(name, def)).booleanValue())));
        return new BoolSetting(values);
    }

    public static final ModConfigSpec.EnumValue<MovementMode> MOVEMENT_MODE;

    public static MovementMode mode() {
        if (!SPEC.isLoaded()) {
            return MovementMode.VANILLA;
        }

        MovementMode synced = PlayerClasses.syncedMode();
        return synced != null ? synced : MOVEMENT_MODE.get();
    }

    public static final ModConfigSpec.BooleanValue ENABLED_BY_DEFAULT;
    public static final ModConfigSpec.BooleanValue ALLOW_PLAYER_TOGGLE;
    public static final ModConfigSpec.BooleanValue TEAM_FORTRESS_GRAPPLE;
    public static final ModConfigSpec.DoubleValue PLAYER_WEIGHT;
    public static final BoolSetting AUTO_SPRINT;

    public static final ModConfigSpec.BooleanValue PLAYERS_CAN_PICK_CLASS;
    public static final Map<PlayerClasses.TF2Class, ModConfigSpec.ConfigValue<List<? extends String>>> CLASS_PLAYERS =
            new EnumMap<>(PlayerClasses.TF2Class.class);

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

    public static final DoubleSetting JUMP_MIN_FRACTION;
    public static final DoubleSetting JUMP_ADD;
    public static final DoubleSetting JUMP_HEIGHT;
    public static final DoubleSetting MAX_SPEED;
    public static final DoubleSetting NORMAL_JUMP_HEIGHT;
    public static final BoolSetting BUNNY_HOP;
    public static final BoolSetting NORMAL_JUMP_ADDS_SPEED;

    public static final DoubleSetting AIR_DRAG;
    public static final DoubleSetting AIR_STEER;
    public static final DoubleSetting AIR_STEER_MIN_SPEED;
    public static final BoolSetting AIR_CONTROL_NORMAL_JUMPS;
    public static final BoolSetting STRAFE_GAIN_ENABLED;
    public static final DoubleSetting STRAFE_GAIN;

    public static final BoolSetting WALLS_ENABLED;
    public static final DoubleSetting WALL_MIN_SIZE;
    public static final DoubleSetting WALL_CHECK_DISTANCE;
    public static final DoubleSetting WALL_MIN_HEIGHT;
    public static final BoolSetting WALL_RUN_REQUIRES_FORWARD;
    public static final BoolSetting WALL_GRAB_ENABLED;
    public static final BoolSetting PICK_CLIMB_ENABLED;
    public static final IntSetting PICK_CLIMB_MAX_SECONDS;
    public static final DoubleSetting WALL_RUN_VELOCITY_TRANSFER;
    public static final DoubleSetting WALL_RUN_MIN_SPEED;
    public static final DoubleSetting WALL_RUN_SPEED_MULTIPLIER;
    public static final DoubleSetting WALL_RUN_FRICTION;
    public static final DoubleSetting WALL_RUN_GRAVITY;
    public static final IntSetting WALL_RUN_MAX_TICKS;
    public static final IntSetting WALL_COOLDOWN_TICKS;

    public static final BoolSetting WALL_JUMPS_ENABLED;
    public static final DoubleSetting WALL_JUMP_HEIGHT;
    public static final DoubleSetting WALL_JUMP_PUSH;
    public static final DoubleSetting WALL_JUMP_KEEP_SPEED;

    public static final DoubleSetting GRAVITY_SCALE;
    public static final DoubleSetting FALL_ACCELERATION;
    public static final DoubleSetting FALL_MAX_SPEED;

    public static final BoolSetting SLOW_MO_ENABLED;
    public static final DoubleSetting SLOW_MO_SPEED;
    public static final DoubleSetting SLOW_MO_THRESHOLD;
    public static final DoubleSetting SLOW_MO_SECONDS;
    public static final DoubleSetting SLOW_MO_COOLDOWN_SECONDS;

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
    public static final DoubleSetting GRAPPLE_SLICE_COOLDOWN_SECONDS;
    public static final ListSetting GRAPPLE_SNAP_BLOCKS;
    public static final DoubleSetting GRAPPLE_BLOCK_SNAP_RADIUS;
    public static final DoubleSetting GRAPPLE_BLOCK_PULL_SPEED;
    public static final DoubleSetting GRAPPLE_BLOCK_STOP_DISTANCE;
    public static final DoubleSetting GRAPPLE_MOB_SNAP_SPEED_BONUS;
    public static final DoubleSetting GRAPPLE_MOB_SNAP_FULL_SPEED;
    public static final DoubleSetting LEDGE_STEP_HEIGHT;
    public static final DoubleSetting GRAPPLE_ELYTRA_BOOST;
    public static final DoubleSetting GRAPPLE_ELYTRA_MAX_SPEED;
    public static final IntSetting SLIDE_BOOST_COOLDOWN_TICKS;
    public static final ListSetting GRAPPLE_NO_HOOK_BLOCKS;
    public static final DoubleSetting GRAPPLE_NO_HOOK_SEARCH_RADIUS;
    public static final BoolSetting SLIDE_ENABLED;
    public static final BoolSetting SLIDE_BOOST_ENABLED;
    public static final BoolSetting SLIDE_JUMP_ENABLED;
    public static final BoolSetting SLIDE_TACKLE_ENABLED;
    public static final BoolSetting STAIR_SLIDE_ENABLED;
    public static final BoolSetting AIR_STEER_ENABLED;
    public static final BoolSetting CUSTOM_JUMP_HEIGHT_ENABLED;
    public static final BoolSetting CUSTOM_GRAVITY_ENABLED;
    public static final BoolSetting FALL_ACCELERATION_ENABLED;
    public static final BoolSetting LEDGE_STEP_ENABLED;
    public static final BoolSetting GRAPPLE_SNAP_ENABLED;
    public static final BoolSetting GRAPPLE_SNAP_BLOCKS_ENABLED;
    public static final BoolSetting GRAPPLE_NO_HOOK_BLOCKS_ENABLED;
    public static final BoolSetting GRAPPLE_SLICE_ENABLED;
    public static final BoolSetting GRAPPLE_ELYTRA_ENABLED;
    public static final BoolSetting PRONE_ENABLED;
    public static final DoubleSetting CRAWL_SPEED;
    public static final BoolSetting MANTLE_ENABLED;
    public static final BoolSetting PARACHUTE_ENABLED;
    public static final BoolSetting DOUBLE_JUMP_ENABLED;
    public static final BoolSetting STRAFE_NEEDS_FORWARD;
    public static final BoolSetting BUNNY_HOP_NEEDS_TIMING;
    public static final DoubleSetting GROUND_SPEED_MULTIPLIER;
    public static final IntSetting AIR_JUMPS;
    public static final DoubleSetting AIR_JUMP_HEIGHT;
    public static final DoubleSetting MANTLE_HEIGHT;
    public static final DoubleSetting PARACHUTE_MIN_FALL;
    public static final DoubleSetting PARACHUTE_FALL_SPEED;
    public static final DoubleSetting HAMMER_SPEED;
    public static final DoubleSetting BACKWARD_FRACTION;
    public static final DoubleSetting CROUCHED_FRACTION;
    public static final DoubleSetting SWIMMING_FRACTION;
    public static final ModConfigSpec SPEC;

    static final double HU_PER_SECOND = 0.0254 / 20.0;

    private static final double TF2_HOP_CAP = 1.2;

    static double runSpeed() {
        return HAMMER_SPEED.get() * HU_PER_SECOND;
    }

    static double maxSpeed() {
        return mode() == MovementMode.TEAM_FORTRESS ? runSpeed() * TF2_HOP_CAP : MAX_SPEED.get();
    }

    static double groundLimit() {
        return mode() == MovementMode.TEAM_FORTRESS ? runSpeed() : 0.28 * GROUND_SPEED_MULTIPLIER.get();
    }

    static boolean doubleJump() {
        return mode() == MovementMode.TEAM_FORTRESS
                ? PlayerClasses.current() == PlayerClasses.TF2Class.SCOUT
                : DOUBLE_JUMP_ENABLED.get();
    }

    static {
        BUILDER.push("general");

        MOVEMENT_MODE = BUILDER
                .comment("Which movement style everyone on the server uses. Each one has its own section below")
                .defineEnum("movementMode", MovementMode.BALANCED);

        TEAM_FORTRESS_GRAPPLE = BUILDER
                .comment("Allow the katana grapple in the Team Fortress 2 preset, for every class")
                .define("teamFortressGrapple", true);

        PLAYER_WEIGHT = BUILDER
                .comment("How heavy a player is to Sable ships (a normal block is about 1). "
                        + "Applies when standing on one or hanging from one. 0 = weightless")
                .defineInRange("playerWeight", 1.0, 0.0, 100.0);

        ENABLED_BY_DEFAULT = BUILDER
                .comment("Whether the movement mechanics are on when the game starts (the keybind toggles them)")
                .define("enabledByDefault", true);

        ALLOW_PLAYER_TOGGLE = BUILDER
                .comment("Let players switch the mechanics off with the keybind. "
                        + "Set to false so everyone on the server has exactly the same movement "
                        + "(enabledByDefault is then the server-wide switch)")
                .define("allowPlayerToggle", true);

        BUILDER.pop();

        BUILDER.comment("Team Fortress 2 classes (only used when movementMode is TEAM_FORTRESS). "
                + "List player names for each class. A player can only be in one")
                .push("teamFortressPlayers");

        PLAYERS_CAN_PICK_CLASS = BUILDER
                .comment("Let players choose their own class with /tf2class join")
                .define("playersCanPickClass", true);

        for (PlayerClasses.TF2Class c : PlayerClasses.TF2Class.values()) {
            CLASS_PLAYERS.put(c, BUILDER.defineListAllowEmpty(c.key,
                    List.of(), () -> "PlayerName", entry -> entry instanceof String));
        }

        BUILDER.pop();

        section = "features";

        SLIDE_ENABLED = bool("slideEnabled",
                "Sliding",
                true);

        SLIDE_REQUIRES_GROUND = bool("slideRequiresGround",
                "Require the player to be on the ground to start a slide (true = no mid-air slides)",
                false);

        SLIDE_BOOST_ENABLED = bool("slideBoostEnabled",
                "Speed boost when a slide starts",
                true);

        SLIDE_JUMP_ENABLED = bool("slideJumpEnabled",
                "Slide jumping (off = jumping ends the slide and you do a normal jump)",
                true);

        SLIDE_TACKLE_ENABLED = bool("slideTackleEnabled",
                "Damaging mobs by sliding into them",
                true);

        STAIR_SLIDE_ENABLED = bool("stairSlideEnabled",
                "Extra speed from landing on stairs while sliding",
                true);

        WALLS_ENABLED = bool("wallsEnabled",
                "Enable wall running (and jumping off the wall you run on)",
                true);

        WALL_JUMPS_ENABLED = bool("wallJumpsEnabled",
                "Jump off the wall you are running on",
                true);

        BUNNY_HOP = bool("bunnyHop",
                "Keep your speed when you land and jump again while holding jump",
                true);

        STRAFE_GAIN_ENABLED = bool("strafeGainEnabled",
                "Strafe jumping: holding left/right (A/D) in the air on a normal jump or bunny hop adds speed, "
                        + "like Karlson's air force. Holding only forward/back never adds speed",
                true);

        AIR_STEER_ENABLED = bool("airSteerEnabled",
                "Turning your momentum with the movement keys in the air",
                true);

        AIR_CONTROL_NORMAL_JUMPS = bool("airControlNormalJumps",
                "Also allow air steering on normal jumps",
                true);

        NORMAL_JUMP_ADDS_SPEED = bool("normalJumpAddsSpeed",
                "Jumping while not sliding adds speed (the vanilla sprint-jump boost). "
                        + "Off = a jump keeps exactly the speed you had; only slide jumps add speed",
                false);

        CUSTOM_JUMP_HEIGHT_ENABLED = bool("customJumpHeightEnabled",
                "Use normalJumpHeight for normal jumps (off = vanilla height)",
                true);

        CUSTOM_GRAVITY_ENABLED = bool("customGravityEnabled",
                "Use gravityScale (off = vanilla gravity)",
                true);

        FALL_ACCELERATION_ENABLED = bool("fallAccelerationEnabled",
                "Falls keep speeding up",
                true);

        LEDGE_STEP_ENABLED = bool("ledgeStepEnabled",
                "Popping up over low ledges while moving fast",
                true);

        AUTO_SPRINT = bool("autoSprint",
                "Automatically sprint while holding forward (never while flying)",
                true);

        GRAPPLE_ENABLED = bool("grappleEnabled",
                "Allow the grappling hook item to be used",
                true).allowedInTeamFortress();

        GRAPPLE_MOB_ENABLED = bool("grappleMobEnabled",
                "Allow the grappling hook to attach to mobs and follow them",
                true).allowedInTeamFortress();

        GRAPPLE_PLAYER_ENABLED = bool("grapplePlayerEnabled",
                "Allow the grappling hook to attach to and slice other players",
                true).allowedInTeamFortress();

        GRAPPLE_SNAP_ENABLED = bool("grappleSnapEnabled",
                "Hook snapping to walls and mobs near your aim",
                true);

        GRAPPLE_SNAP_BLOCKS_ENABLED = bool("grappleSnapBlocksEnabled",
                "Hook snapping to the blocks in snapBlocks",
                true);

        GRAPPLE_NO_HOOK_BLOCKS_ENABLED = bool("grappleNoHookBlocksEnabled",
                "Refusing to hook the blocks in noHookBlocks",
                true);

        GRAPPLE_SLICE_ENABLED = bool("grappleSliceEnabled",
                "Katana slice while grappling",
                true);

        GRAPPLE_ELYTRA_ENABLED = bool("grappleElytraEnabled",
                "Hook speed boost while gliding with an elytra",
                true);

        SLOW_MO_ENABLED = bool("slowMoEnabled",
                "Slow time down when there is a lot of action. Singleplayer only (off once the world is opened to LAN)",
                false);

        section = "slowMo";

        SLOW_MO_SPEED = dbl("slowMoSpeed",
                "Game speed during slow motion (0.4 = 40% of normal speed)",
                0.1, 0.9, 0.4);

        SLOW_MO_THRESHOLD = dbl("slowMoThreshold",
                "How much action starts slow motion. A mob targeting you nearby = 1, an incoming projectile = 2, "
                        + "a recent hit = 1.5, an explosion = 4. Higher = rarer",
                1.0, 100.0, 6.0);

        SLOW_MO_SECONDS = dbl("slowMoSeconds",
                "Longest a slow motion lasts, in real seconds",
                0.5, 60.0, 4.0);

        SLOW_MO_COOLDOWN_SECONDS = dbl("slowMoCooldownSeconds",
                "Real seconds after a slow motion before the next one can start",
                0.0, 300.0, 8.0);

        section = "general";

        LEDGE_STEP_HEIGHT = dbl("ledgeStepHeight",
                "While sliding, wall running, grappling or airborne, pop up over ledges up to this high (blocks) "
                        + "instead of catching on them. 0 = off",
                0.0, 1.5, 1.0)
                .gatedBy(LEDGE_STEP_ENABLED, 0.0);

        section = "slide";

        SLIDE_REQUIRES_HOLD = bool("slideRequiresHold",
                "The slide ends as soon as the crouch (sneak) key is released",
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
                0.0, 5.0, 1.0)
                .gatedBy(SLIDE_BOOST_ENABLED, 1.0);

        SLIDE_BOOST_ADD = dbl("boostAdd",
                "Flat speed (blocks per tick) added when the slide starts. Karlson's crouch kick is a fixed push "
                        + "(400 N for one physics step), not a multiplier: 0.36 here = Karlson scaled to Minecraft",
                0.0, 2.0, 0.36)
                .gatedBy(SLIDE_BOOST_ENABLED, 0.0);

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

        section = "slideJump";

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
                0.0, 10.0, 1.3)
                .gatedBy(CUSTOM_JUMP_HEIGHT_ENABLED, 0.0);

        section = "airControl";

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

        STRAFE_GAIN = dbl("strafeGain",
                "Speed (blocks per tick) added per tick of ideal strafing, applied sideways to your velocity "
                        + "(speed grows as sqrt(v^2 + gain^2), so it is fast at low speed and slows near the cap). "
                        + "0.064 matches Karlson; stops at maxSpeed",
                0.0, 0.5, 0.064);

        section = "wallRun";

        WALL_MIN_SIZE = dbl("wallMinSize",
                "Minimum height (blocks) of a wall for wall running, sliding on it and wall jumping",
                0.5, 10.0, 1.5);

        WALL_GRAB_ENABLED = bool("wallGrabEnabled",
                "Look at a wall while airborne to hang on it",
                false);

        PICK_CLIMB_ENABLED = bool("pickClimbEnabled",
                "Climb walls with an iron or better pickaxe in each hand",
                false);

        PICK_CLIMB_MAX_SECONDS = num("pickClimbMaxSeconds",
                "How long you can pickaxe climb before you have to touch the ground again",
                1, 3600, 15);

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
                0.05, 1.0, 0.45);

        WALL_MIN_HEIGHT = dbl("wallMinHeight",
                "A wall run can only start when you are at least this many blocks above the ground",
                0.0, 5.0, 0.3);

        WALL_RUN_MIN_SPEED = dbl("wallRunMinSpeed",
                "Minimum speed (blocks per tick) along the wall needed to start a wall run",
                0.0, 2.0, 0.05);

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

        section = "wallJump";

        WALL_JUMP_HEIGHT = dbl("wallJumpHeight",
                "Wall jump height in blocks (a vanilla jump is about 1.25)",
                0.0, 10.0, 2.69);

        WALL_JUMP_PUSH = dbl("wallJumpPush",
                "Speed (blocks per tick) a wall jump pushes you away from the wall",
                0.0, 2.0, 0.3);

        WALL_JUMP_KEEP_SPEED = dbl("wallJumpKeepSpeed",
                "Fraction of your speed along the wall that a wall jump keeps",
                0.0, 2.0, 1.0);

        section = "gravity";

        GRAVITY_SCALE = dbl("gravityScale",
                "Strength of gravity in the air compared to vanilla (1.0). Lower = floatier jumps. "
                        + "Jump heights stay the same, they just take longer. Karlson is much snappier than vanilla "
                        + "(its jumps are 2.7 blocks high but last only ~0.6 s), hence 2.12",
                0.1, 4.0, 1)
                .gatedBy(CUSTOM_GRAVITY_ENABLED, 1.0);

        FALL_ACCELERATION = dbl("fallAcceleration",
                "While falling, the extra downward pull grows by this much (blocks per tick, per tick) every tick, "
                        + "so the fall keeps speeding up the longer it lasts. 0 = constant fall speed",
                0.0, 0.05, 0.003)
                .gatedBy(FALL_ACCELERATION_ENABLED, 0.0);

        FALL_MAX_SPEED = dbl("fallMaxSpeed",
                "The fall acceleration never pushes you faster than this (blocks per tick)",
                0.5, 10.0, 6.0);

        section = "grapple";

        GRAPPLE_RANGE = dbl("grappleRange",
                "How far (blocks) the hook can reach",
                5.0, 200.0, 50.0);

        GRAPPLE_SNAP_RADIUS = dbl("grappleSnapRadius",
                "When you are not aiming exactly at a block, the hook looks for a wall this close (blocks) to your "
                        + "aim and attaches to the nearest point on it. 0 = only attach where you point exactly",
                0.0, 8.0, 3.0)
                .gatedBy(GRAPPLE_SNAP_ENABLED, 0.0);

        GRAPPLE_MOB_SNAP_RADIUS = dbl("grappleMobSnapRadius",
                "How close (blocks) to your aim ray a mob can be to snap-target. 0 = require a direct hit",
                0.0, 6.0, 2.5)
                .gatedBy(GRAPPLE_SNAP_ENABLED, 0.0);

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
                0.0, 4.0, 0.35)
                .gatedBy(GRAPPLE_SLICE_ENABLED, Double.MAX_VALUE);

        GRAPPLE_SLICE_BASE_DAMAGE = dbl("grappleSliceBaseDamage",
                "Base damage dealt by a grapple-katana slice before speed scaling",
                0.0, 100.0, 5.0);

        GRAPPLE_SLICE_DAMAGE_PER_SPEED = dbl("grappleSliceDamagePerSpeed",
                "Additional damage dealt per block/tick of player speed",
                0.0, 100.0, 10.0);

        GRAPPLE_SLICE_MAX_DAMAGE = dbl("grappleSliceMaxDamage",
                "Maximum damage dealt by a grapple-katana slice",
                1.0, 500.0, 50.0);

        GRAPPLE_SLICE_COOLDOWN_SECONDS = dbl("grappleSliceCooldownSeconds",
                "Seconds before the same mob or player can be sliced again by the same player. 0 = off",
                0.0, 60.0, 2.0);

        BUILDER.push("blocks");
        GRAPPLE_SNAP_BLOCKS = new ListSetting(BUILDER
                .comment("Blocks the hook snaps to like mobs, as block ids (\"modid:block_name\"). "
                        + "Blocks that can hang, such as lanterns, only count while hanging. "
                        + "Ids from mods that aren't installed are ignored. Empty list = off")
                .defineListAllowEmpty("snapBlocks",
                        List.of("minecraft:lantern", "minecraft:soul_lantern"),
                        () -> "minecraft:lantern",
                        entry -> entry instanceof String id && ResourceLocation.tryParse(id) != null),
                GRAPPLE_SNAP_BLOCKS_ENABLED);
        BUILDER.pop();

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
                0.0, 5.0, 1.0)
                .gatedBy(GRAPPLE_SNAP_ENABLED, 0.0);

        GRAPPLE_MOB_SNAP_FULL_SPEED = dbl("mobSnapFullSpeed",
                "Speed (blocks per tick) at which the full mobSnapSpeedBonus applies",
                0.4, 6.0, 1.2);

        GRAPPLE_ELYTRA_BOOST = dbl("elytraGrappleBoost",
                "Speed (blocks per tick) the hook adds every tick while you glide with an elytra. 0 = off",
                0.0, 0.5, 0.08)
                .gatedBy(GRAPPLE_ELYTRA_ENABLED, 0.0);

        GRAPPLE_ELYTRA_MAX_SPEED = dbl("elytraGrappleMaxSpeed",
                "The elytra boost stops at this speed (blocks per tick). Dives can still go faster",
                0.5, 4.0, 2.5);

        BUILDER.push("blocks");
        GRAPPLE_NO_HOOK_BLOCKS = new ListSetting(BUILDER
                .comment("Blocks the hook can't attach to, as block ids (\"modid:block_name\"). Aiming at one "
                        + "moves the hook to the nearest block it can attach to. Empty list = off")
                .defineListAllowEmpty("noHookBlocks",
                        List.of("minecraft:slime_block", "minecraft:honey_block"),
                        () -> "minecraft:slime_block",
                        entry -> entry instanceof String id && ResourceLocation.tryParse(id) != null),
                GRAPPLE_NO_HOOK_BLOCKS_ENABLED);
        BUILDER.pop();

        GRAPPLE_NO_HOOK_SEARCH_RADIUS = dbl("noHookSearchRadius",
                "How far (blocks) from the aimed point on a noHookBlocks block to look for a block to hook instead",
                0.0, 8.0, 4.0);

        section = "features";
        PRONE_ENABLED = bool("proneEnabled",
                "Lying down with the prone key",
                false);

        CRAWL_SPEED = dbl("crawlSpeed",
                "Crawling speed as a share of the normal crawl (1 = unchanged)",
                0.1, 1.0, 0.5);

        MANTLE_ENABLED = bool("mantleEnabled",
                "Vaulting and climbing ledges (hold forward and jump)",
                false);

        PARACHUTE_ENABLED = bool("parachuteEnabled",
                "Press jump during a long fall to open a parachute",
                false);

        DOUBLE_JUMP_ENABLED = bool("doubleJumpEnabled",
                "Jumping again in mid-air",
                false);

        STRAFE_NEEDS_FORWARD = bool("strafeNeedsForward",
                "Strafe gain needs forward held as well as left/right",
                true);

        BUNNY_HOP_NEEDS_TIMING = bool("bunnyHopNeedsTiming",
                "Bunny hopping only keeps speed if jump is pressed just before landing",
                false);

        section = "movement";
        GROUND_SPEED_MULTIPLIER = dbl("groundSpeedMultiplier",
                "Walking and sprinting speed compared to vanilla",
                0.1, 3.0, 1.0);

        AIR_JUMPS = num("airJumps",
                "Mid-air jumps before landing",
                1, 5, 1);

        AIR_JUMP_HEIGHT = dbl("airJumpHeight",
                "Height of a mid-air jump in blocks",
                0.1, 10.0, 1.5);

        MANTLE_HEIGHT = dbl("mantleHeight",
                "Highest ledge you can vault or climb, in blocks",
                0.75, 3.0, 1.9);

        PARACHUTE_MIN_FALL = dbl("parachuteMinFall",
                "Blocks you must have fallen before the parachute can open",
                3.0, 100.0, 8.0);

        PARACHUTE_FALL_SPEED = dbl("parachuteFallSpeed",
                "Sinking speed under a parachute (blocks per tick)",
                0.05, 1.0, 0.25);

        HAMMER_SPEED = dbl("hammerSpeed",
                "Team Fortress mode: running speed in Hammer units per second (300 = 100%)",
                50.0, 1000.0, 300.0);

        BACKWARD_FRACTION = dbl("backwardFraction",
                "Team Fortress mode: backward speed as a share of running speed",
                0.1, 1.0, 0.9);

        CROUCHED_FRACTION = dbl("crouchedFraction",
                "Team Fortress mode: crouched speed as a share of running speed",
                0.1, 1.0, 1.0 / 3.0);

        SWIMMING_FRACTION = dbl("swimmingFraction",
                "Team Fortress mode: swimming speed as a share of running speed",
                0.1, 2.0, 0.8);

        for (MovementMode mode : MovementMode.values()) {
            BUILDER.push(mode.key);
            defineProfile(new Profile(mode, null));
            BUILDER.pop();
        }

        BUILDER.push("teamFortressClasses");
        for (PlayerClasses.TF2Class c : PlayerClasses.TF2Class.values()) {
            BUILDER.push(c.key);
            defineProfile(new Profile(MovementMode.TEAM_FORTRESS, c));
            BUILDER.pop();
        }
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private static void defineProfile(Profile profile) {
        for (String name : DEFINITIONS.stream().map(Definition::section).distinct().toList()) {
            BUILDER.push(name);
            DEFINITIONS.stream().filter(d -> d.section().equals(name)).forEach(d -> d.define().accept(profile));
            BUILDER.pop();
        }
    }
}