package net.foxxboyy.movementmechanics;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CLIENT config: register it with ModConfig.Type.CLIENT in the main mod class.
 * Each player keeps their own visual and camera preferences locally.
 */
public class ClientConfig {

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

    public static final class StringSetting {
        private final ModConfigSpec.ConfigValue<String> value;

        private StringSetting(ModConfigSpec.ConfigValue<String> value) {
            this.value = value;
        }

        public String get() {
            return value.get();
        }
    }

    private static DoubleSetting dbl(String name, String comment, double min, double max, double def) {
        return new DoubleSetting(BUILDER.comment(comment).defineInRange(name, def, min, max));
    }

    private static IntSetting num(String name, String comment, int min, int max, int def) {
        return new IntSetting(BUILDER.comment(comment).defineInRange(name, def, min, max));
    }

    private static BoolSetting bool(String name, String comment, boolean def) {
        return new BoolSetting(BUILDER.comment(comment).define(name, def));
    }

    private static StringSetting str(String name, String comment, String def) {
        return new StringSetting(BUILDER.comment(comment).define(name, def));
    }

    // Camera
    public static final DoubleSetting FOV_SPEED_BOOST;
    public static final DoubleSetting FOV_BOOST_START_SPEED;
    public static final DoubleSetting CAMERA_FALL_LAG;
    public static final DoubleSetting CAMERA_LAND_DIP;
    public static final DoubleSetting LAND_PITCH;
    public static final DoubleSetting WALL_RUN_TILT;
    public static final BoolSetting SPEED_LINES_ENABLED;
    public static final DoubleSetting SPEED_LINES_START_SPEED;
    public static final DoubleSetting SPEED_LINES_OPACITY;
    public static final DoubleSetting SHAKE_STRENGTH;
    public static final DoubleSetting SHAKE_START_SPEED;
    public static final DoubleSetting SHAKE_FULL_SPEED;
    public static final DoubleSetting EXPLOSION_SHAKE_STRENGTH;
    public static final DoubleSetting EXPLOSION_SHAKE_RANGE;

    // Rope
    public static final DoubleSetting ROPE_HALF_WIDTH;
    public static final StringSetting ROPE_COLOR;
    public static final IntSetting ROPE_ALPHA;
    public static final BoolSetting ROPE_TURNS_VIEW;
    public static final DoubleSetting ROPE_VIEW_PITCH;

    // Aim dot
    public static final BoolSetting DOT_ENABLED;
    public static final DoubleSetting DOT_SIZE;
    public static final IntSetting DOT_SIDES;
    public static final DoubleSetting DOT_SMOOTH_RATE;
    public static final StringSetting DOT_COLOR;
    public static final IntSetting DOT_ALPHA;

    // Mob indicator
    public static final BoolSetting MOB_INDICATOR_ENABLED;
    public static final DoubleSetting MOB_INDICATOR_MIN_SIZE;
    public static final DoubleSetting MOB_INDICATOR_WIDTH_SCALE;
    public static final DoubleSetting MOB_INDICATOR_THICKNESS_SCALE;
    public static final DoubleSetting MOB_INDICATOR_SPIN_SECONDS;
    public static final DoubleSetting MOB_INDICATOR_GROW_SECONDS;
    public static final DoubleSetting MOB_INDICATOR_FADE_IN_SECONDS;
    public static final DoubleSetting MOB_INDICATOR_FADE_OUT_SECONDS;
    public static final StringSetting MOB_INDICATOR_AIM_COLOR;
    public static final IntSetting MOB_INDICATOR_AIM_ALPHA;
    public static final StringSetting MOB_INDICATOR_HOOKED_COLOR;
    public static final IntSetting MOB_INDICATOR_HOOKED_ALPHA;
    public static final StringSetting MOB_INDICATOR_SLICE_COLOR;
    public static final IntSetting MOB_INDICATOR_SLICE_ALPHA;

    public static final ModConfigSpec SPEC;

    static {
        BUILDER.push("camera");

        FOV_SPEED_BOOST = dbl("fovSpeedBoost",
                "Extra field of view (degrees) at top speed. 0 = off",
                0.0, 60.0, 20.0);

        FOV_BOOST_START_SPEED = dbl("fovBoostStartSpeed",
                "The field of view starts widening above this speed (blocks per tick) and is widest at maxSpeed",
                0.0, 3.0, 0.3);

        CAMERA_FALL_LAG = dbl("cameraFallLag",
                "How far (blocks) the camera trails above you while you fall fast. 0 = off",
                0.0, 2.0, 0.6);

        CAMERA_LAND_DIP = dbl("cameraLandDip",
                "How far (blocks) the camera dips when you land hard before easing back. 0 = off",
                0.0, 2.0, 0.6);

        LAND_PITCH = dbl("landPitch",
                "Camera pitch kick (degrees, looking down) when landing hard. 0 = off",
                0.0, 30.0, 6.0);

        WALL_RUN_TILT = dbl("wallRunTilt",
                "Camera roll in degrees while wall running. Positive leans away from the wall (0 = off, negative = lean into it)",
                -45.0, 45.0, 8.0);

        SPEED_LINES_ENABLED = bool("speedLinesEnabled",
                "Flash white speed streaks on the screen when moving fast, like in Karlson",
                true);

        SPEED_LINES_START_SPEED = dbl("speedLinesStartSpeed",
                "The streaks start appearing above this speed (blocks per tick) and are strongest at maxSpeed",
                0.0, 3.0, 0.45);

        SPEED_LINES_OPACITY = dbl("speedLinesOpacity",
                "How opaque the streaks are at full strength (0 = invisible, 1 = solid white)",
                0.0, 1.0, 0.7);

        SHAKE_STRENGTH = dbl("shakeStrength",
                "Strongest camera shake (degrees). 0 = off",
                0.0, 10.0, 1.0);

        SHAKE_START_SPEED = dbl("shakeStartSpeed",
                "The camera starts shaking above this speed (blocks per tick). Sprinting is about 0.28",
                0.0, 6.0, 0.4);

        SHAKE_FULL_SPEED = dbl("shakeFullSpeed",
                "The shake reaches full strength at this speed (blocks per tick)",
                0.1, 6.0, 1.4);

        EXPLOSION_SHAKE_STRENGTH = dbl("explosionShakeStrength",
                "Camera shake (degrees) from an explosion right next to you. 0 = off",
                0.0, 20.0, 3.0);

        EXPLOSION_SHAKE_RANGE = dbl("explosionShakeRange",
                "Explosions farther away than this (blocks) don't shake the camera",
                1.0, 64.0, 24.0);

        BUILDER.pop();

        BUILDER.push("rope");

        ROPE_HALF_WIDTH = dbl("ropeHalfWidth",
                "Half-width of the grapple rope ribbon in blocks",
                0.002, 0.25, 0.022);

        ROPE_COLOR = str("ropeColor",
                "Hex RGB color for the grapple rope",
                "#000000");

        ROPE_ALPHA = num("ropeAlpha",
                "Opacity of the grapple rope (0 = invisible, 255 = solid)",
                0, 255, 255);

        ROPE_TURNS_VIEW = bool("ropeTurnsView",
                "While gliding with an elytra on a tight rope, turn your view along with the rope",
                true);

        ROPE_VIEW_PITCH = dbl("ropeViewPitch",
                "How much the turning view also tilts with your climb or dive (0 = never, 1 = fully)",
                0.0, 1.0, 0.3);

        BUILDER.pop();

        BUILDER.push("dot");

        DOT_ENABLED = bool("dotEnabled",
                "Show the aim dot when holding the grappling hook",
                true);

        DOT_SIZE = dbl("dotSize",
                "Radius of the aim dot in blocks",
                0.01, 1.0, 0.1);

        DOT_SIDES = num("dotSides",
                "Number of sides for the aim dot disc (higher = rounder)",
                4, 32, 12);

        DOT_SMOOTH_RATE = dbl("dotSmoothRate",
                "How quickly the aim dot catches up to its target per second. Higher = snappier",
                1.0, 100.0, 22.0);

        DOT_COLOR = str("dotColor",
                "Hex RGB color for the aim dot (e.g. #EB1E1E)",
                "#EB1E1E");

        DOT_ALPHA = num("dotAlpha",
                "Opacity of the aim dot (0 = invisible, 255 = solid)",
                0, 255, 255);

        BUILDER.pop();

        BUILDER.push("mobIndicator");

        MOB_INDICATOR_ENABLED = bool("mobIndicatorEnabled",
                "Show the rotating square indicator on targeted/hooked mobs",
                true);

        MOB_INDICATOR_MIN_SIZE = dbl("mobIndicatorMinSize",
                "Minimum half-size of the mob indicator square in blocks",
                0.1, 3.0, 0.45);

        MOB_INDICATOR_WIDTH_SCALE = dbl("mobIndicatorWidthScale",
                "Multiplier applied to the mob's hitbox width to size the indicator",
                0.1, 3.0, 0.72);

        MOB_INDICATOR_THICKNESS_SCALE = dbl("mobIndicatorThicknessScale",
                "Border thickness as a fraction of the indicator size",
                0.02, 0.5, 0.18);

        MOB_INDICATOR_SPIN_SECONDS = dbl("mobIndicatorSpinSeconds",
                "Seconds for one full rotation of the mob indicator (0 = no spin)",
                0.0, 30.0, 2.618);

        MOB_INDICATOR_GROW_SECONDS = dbl("mobIndicatorGrowSeconds",
                "Seconds it takes for the mob indicator to grow in when targeting a mob",
                0.01, 5.0, 0.18);

        MOB_INDICATOR_FADE_IN_SECONDS = dbl("mobIndicatorFadeInSeconds",
                "Seconds it takes for the mob indicator to fade in",
                0.01, 5.0, 0.12);

        MOB_INDICATOR_FADE_OUT_SECONDS = dbl("mobIndicatorFadeOutSeconds",
                "Seconds it takes for the mob indicator to fade out after losing target",
                0.01, 5.0, 0.25);

        MOB_INDICATOR_AIM_COLOR = str("mobIndicatorAimColor",
                "Hex RGB color when aiming at a mob",
                "#FFFFFF");

        MOB_INDICATOR_AIM_ALPHA = num("mobIndicatorAimAlpha",
                "Opacity when aiming at a mob (0-255)",
                0, 255, 235);

        MOB_INDICATOR_HOOKED_COLOR = str("mobIndicatorHookedColor",
                "Hex RGB color while hooked to a mob (not yet in slice range)",
                "#EBC337");

        MOB_INDICATOR_HOOKED_ALPHA = num("mobIndicatorHookedAlpha",
                "Opacity while hooked to a mob (0-255)",
                0, 255, 175);

        MOB_INDICATOR_SLICE_COLOR = str("mobIndicatorSliceColor",
                "Hex RGB color while hooked and ready to slice",
                "#FF4B4B");

        MOB_INDICATOR_SLICE_ALPHA = num("mobIndicatorSliceAlpha",
                "Opacity while hooked and ready to slice (0-255)",
                0, 255, 235);

        BUILDER.pop();

        SPEC = BUILDER.build();
    }
}