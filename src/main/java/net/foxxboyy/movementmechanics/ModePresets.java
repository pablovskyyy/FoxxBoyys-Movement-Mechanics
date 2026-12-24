package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;

final class ModePresets {
    private static final Map<MovementMode, Map<String, Object>> VALUES = new HashMap<>();

    private static void put(MovementMode mode, String name, Object value) {
        VALUES.computeIfAbsent(mode, key -> new HashMap<>()).put(name, value);
    }

    private static final Map<PlayerClasses.TF2Class, Map<String, Object>> CLASS_VALUES = new HashMap<>();

    private static void put(PlayerClasses.TF2Class tfClass, String name, Object value) {
        CLASS_VALUES.computeIfAbsent(tfClass, key -> new HashMap<>()).put(name, value);
    }

    @SuppressWarnings("unchecked")
    static <T> T get(PlayerClasses.TF2Class tfClass, String name, T fallback) {
        return (T) CLASS_VALUES.getOrDefault(tfClass, Map.of())
                .getOrDefault(name, get(MovementMode.TEAM_FORTRESS, name, fallback));
    }

    static {
        put(PlayerClasses.TF2Class.SCOUT, "doubleJumpEnabled", true);
        put(PlayerClasses.TF2Class.SCOUT, "airSteer", 0.1);
        put(PlayerClasses.TF2Class.SOLDIER, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.SOLDIER, "parachuteEnabled", true);
        put(PlayerClasses.TF2Class.SOLDIER, "airSteer", 0.12);
        put(PlayerClasses.TF2Class.PYRO, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.PYRO, "airSteer", 0.1);
        put(PlayerClasses.TF2Class.DEMOMAN, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.DEMOMAN, "parachuteEnabled", true);
        put(PlayerClasses.TF2Class.DEMOMAN, "airSteer", 0.12);
        put(PlayerClasses.TF2Class.HEAVY, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.HEAVY, "bunnyHop", false);
        put(PlayerClasses.TF2Class.HEAVY, "strafeGainEnabled", false);
        put(PlayerClasses.TF2Class.HEAVY, "airSteer", 0.04);
        put(PlayerClasses.TF2Class.HEAVY, "normalJumpHeight", 1.1);
        put(PlayerClasses.TF2Class.ENGINEER, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.MEDIC, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.SNIPER, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.SNIPER, "proneEnabled", true);
        put(PlayerClasses.TF2Class.SPY, "doubleJumpEnabled", false);
        put(PlayerClasses.TF2Class.SPY, "mantleEnabled", true);
        put(PlayerClasses.TF2Class.SCOUT, "hammerSpeed", 400);
        put(PlayerClasses.TF2Class.SOLDIER, "hammerSpeed", 240);
        put(PlayerClasses.TF2Class.PYRO, "hammerSpeed", 300);
        put(PlayerClasses.TF2Class.DEMOMAN, "hammerSpeed", 280);
        put(PlayerClasses.TF2Class.HEAVY, "hammerSpeed", 230);
        put(PlayerClasses.TF2Class.ENGINEER, "hammerSpeed", 300);
        put(PlayerClasses.TF2Class.MEDIC, "hammerSpeed", 320);
        put(PlayerClasses.TF2Class.SNIPER, "hammerSpeed", 300);
        put(PlayerClasses.TF2Class.SPY, "hammerSpeed", 320);

        put(MovementMode.VANILLA, "slideEnabled", false);
        put(MovementMode.VANILLA, "slideBoostEnabled", false);
        put(MovementMode.VANILLA, "slideJumpEnabled", false);
        put(MovementMode.VANILLA, "slideTackleEnabled", false);
        put(MovementMode.VANILLA, "stairSlideEnabled", false);
        put(MovementMode.VANILLA, "wallsEnabled", false);
        put(MovementMode.VANILLA, "wallJumpsEnabled", false);
        put(MovementMode.VANILLA, "strafeGainEnabled", false);
        put(MovementMode.VANILLA, "airSteerEnabled", false);
        put(MovementMode.VANILLA, "customJumpHeightEnabled", false);
        put(MovementMode.VANILLA, "customGravityEnabled", false);
        put(MovementMode.VANILLA, "fallAccelerationEnabled", false);
        put(MovementMode.VANILLA, "ledgeStepEnabled", false);
        put(MovementMode.VANILLA, "grappleEnabled", false);
        put(MovementMode.VANILLA, "grappleMobEnabled", false);
        put(MovementMode.VANILLA, "grapplePlayerEnabled", false);
        put(MovementMode.VANILLA, "grappleSnapEnabled", false);
        put(MovementMode.VANILLA, "grappleSnapBlocksEnabled", false);
        put(MovementMode.VANILLA, "grappleNoHookBlocksEnabled", false);
        put(MovementMode.VANILLA, "grappleSliceEnabled", false);
        put(MovementMode.VANILLA, "grappleElytraEnabled", false);
        put(MovementMode.VANILLA, "slowMoEnabled", false);
        put(MovementMode.VANILLA, "proneEnabled", false);
        put(MovementMode.VANILLA, "mantleEnabled", false);
        put(MovementMode.VANILLA, "parachuteEnabled", false);
        put(MovementMode.VANILLA, "doubleJumpEnabled", false);
        put(MovementMode.VANILLA, "bunnyHop", false);
        put(MovementMode.VANILLA, "airControlNormalJumps", false);
        put(MovementMode.VANILLA, "normalJumpAddsSpeed", false);
        put(MovementMode.VANILLA, "autoSprint", false);

        for (MovementMode mode : new MovementMode[]{MovementMode.SPIDERMAN,
                MovementMode.CUSTOM_1, MovementMode.CUSTOM_2, MovementMode.CUSTOM_3, MovementMode.BALANCED}) {
            put(mode, "wallGrabEnabled", true);
            if (mode != MovementMode.SPIDERMAN) {
                put(mode, "pickClimbEnabled", true);
            }
        }

        // Custom defaults plus vaulting and crawling, with numbers leaning towards realistic
        put(MovementMode.BALANCED, "mantleEnabled", true);
        put(MovementMode.BALANCED, "autoSprint", false);
        put(MovementMode.BALANCED, "grappleSliceEnabled", false);
        put(MovementMode.BALANCED, "proneEnabled", true);
        put(MovementMode.BALANCED, "startSpeed", 0.165);
        put(MovementMode.BALANCED, "boostAdd", 0.19);
        put(MovementMode.BALANCED, "slideDecel", 0.027);
        put(MovementMode.BALANCED, "slideBoostCooldownTicks", 33);
        put(MovementMode.BALANCED, "maxSpeed", 0.64);
        put(MovementMode.BALANCED, "normalJumpHeight", 1.27);
        put(MovementMode.BALANCED, "airSteer", 0.035);
        put(MovementMode.BALANCED, "strafeGain", 0.022);
        put(MovementMode.BALANCED, "fallAcceleration", 0.001);
        put(MovementMode.BALANCED, "fovSpeedBoost", 7.0);
        put(MovementMode.BALANCED, "cameraFallLag", 0.21);
        put(MovementMode.BALANCED, "cameraLandDip", 0.5);
        put(MovementMode.BALANCED, "landPitch", 7.3);
        put(MovementMode.BALANCED, "shakeStrength", 0.74);
        put(MovementMode.BALANCED, "explosionShakeStrength", 6.25);
        put(MovementMode.BALANCED, "explosionShakeRange", 29.0);

        put(MovementMode.SPIDERMAN, "proneEnabled", true);
        put(MovementMode.SPIDERMAN, "mantleEnabled", true);
        put(MovementMode.SPIDERMAN, "parachuteEnabled", true);
        put(MovementMode.SPIDERMAN, "mantleHeight", 1.6);

        put(MovementMode.REALISTIC, "autoSprint", false);
        put(MovementMode.REALISTIC, "slideJumpEnabled", false);
        put(MovementMode.REALISTIC, "slideTackleEnabled", false);
        put(MovementMode.REALISTIC, "stairSlideEnabled", false);
        put(MovementMode.REALISTIC, "wallsEnabled", false);
        put(MovementMode.REALISTIC, "wallJumpsEnabled", false);
        put(MovementMode.REALISTIC, "bunnyHop", false);
        put(MovementMode.REALISTIC, "strafeGainEnabled", false);
        put(MovementMode.REALISTIC, "airSteerEnabled", false);
        put(MovementMode.REALISTIC, "airControlNormalJumps", false);
        put(MovementMode.REALISTIC, "customJumpHeightEnabled", false);
        put(MovementMode.REALISTIC, "customGravityEnabled", false);
        put(MovementMode.REALISTIC, "fallAccelerationEnabled", false);
        put(MovementMode.REALISTIC, "ledgeStepEnabled", false);
        put(MovementMode.REALISTIC, "grappleEnabled", false);
        put(MovementMode.REALISTIC, "grappleMobEnabled", false);
        put(MovementMode.REALISTIC, "grapplePlayerEnabled", false);
        put(MovementMode.REALISTIC, "slideRequiresGround", true);
        put(MovementMode.REALISTIC, "proneEnabled", true);
        put(MovementMode.REALISTIC, "mantleEnabled", true);
        put(MovementMode.REALISTIC, "parachuteEnabled", true);
        put(MovementMode.REALISTIC, "mantleHeight", 1.6);
        put(MovementMode.REALISTIC, "startSpeed", 0.2);
        put(MovementMode.REALISTIC, "boostAdd", 0.1);
        put(MovementMode.REALISTIC, "slideDecel", 0.02);
        put(MovementMode.REALISTIC, "slideBoostCooldownTicks", 40);
        put(MovementMode.REALISTIC, "maxSpeed", 0.5);
        put(MovementMode.TITANFALL, "doubleJumpEnabled", true);
        put(MovementMode.TITANFALL, "mantleEnabled", true);
        put(MovementMode.TITANFALL, "strafeNeedsForward", false);
        put(MovementMode.TITANFALL, "wallRunRequiresForward", true);
        put(MovementMode.TITANFALL, "fallAccelerationEnabled", false);
        put(MovementMode.TITANFALL, "groundSpeedMultiplier", 1.15);
        put(MovementMode.TITANFALL, "startSpeed", 0.2);
        put(MovementMode.TITANFALL, "boostAdd", 0.2);
        put(MovementMode.TITANFALL, "slideDecel", 0.012);
        put(MovementMode.TITANFALL, "slideBoostCooldownTicks", 40);
        put(MovementMode.TITANFALL, "jumpAdd", 0.04);
        put(MovementMode.TITANFALL, "maxSpeed", 1.1);
        put(MovementMode.TITANFALL, "strafeGain", 0.02);
        put(MovementMode.TITANFALL, "airSteer", 0.06);
        put(MovementMode.TITANFALL, "wallRunMaxTicks", 35);
        put(MovementMode.TITANFALL, "wallRunSpeedMultiplier", 1.15);
        put(MovementMode.TITANFALL, "wallRunGravity", 0.008);
        put(MovementMode.TITANFALL, "wallJumpPush", 0.4);
        put(MovementMode.TITANFALL, "wallJumpHeight", 2.0);
        put(MovementMode.TITANFALL, "normalJumpHeight", 1.6);
        put(MovementMode.TITANFALL, "airJumpHeight", 1.6);
        put(MovementMode.TITANFALL, "mantleHeight", 2.0);
        put(MovementMode.TEAM_FORTRESS, "slideEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "slideTackleEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "stairSlideEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "slideJumpEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "wallsEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "wallJumpsEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "ledgeStepEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "grappleEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "grappleMobEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "grapplePlayerEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "strafeNeedsForward", false);
        put(MovementMode.TEAM_FORTRESS, "fallAccelerationEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "customGravityEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "doubleJumpEnabled", true);
        put(MovementMode.TEAM_FORTRESS, "bunnyHopNeedsTiming", true);
        put(MovementMode.TEAM_FORTRESS, "groundSpeedMultiplier", 1.55);
        put(MovementMode.TEAM_FORTRESS, "maxSpeed", 0.55);
        put(MovementMode.TEAM_FORTRESS, "strafeGain", 0.03);
        put(MovementMode.TEAM_FORTRESS, "airSteer", 0.08);
        put(MovementMode.TEAM_FORTRESS, "normalJumpHeight", 1.25);
        put(MovementMode.TEAM_FORTRESS, "airJumpHeight", 1.25);
        put(MovementMode.COUNTER_STRIKE, "slideEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "slideTackleEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "stairSlideEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "slideJumpEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "wallsEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "wallJumpsEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "ledgeStepEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "grappleEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "grappleMobEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "grapplePlayerEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "strafeNeedsForward", false);
        put(MovementMode.COUNTER_STRIKE, "fallAccelerationEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "customGravityEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "bunnyHopNeedsTiming", true);
        put(MovementMode.COUNTER_STRIKE, "groundSpeedMultiplier", 1.1);
        put(MovementMode.COUNTER_STRIKE, "maxSpeed", 0.4);
        put(MovementMode.COUNTER_STRIKE, "strafeGain", 0.015);
        put(MovementMode.COUNTER_STRIKE, "airSteer", 0.04);
        put(MovementMode.COUNTER_STRIKE, "normalJumpHeight", 1.4);

        put(MovementMode.REALISTIC, "fovSpeedBoost", 0.0);
        put(MovementMode.REALISTIC, "cameraFallLag", 0.0);
        put(MovementMode.REALISTIC, "cameraLandDip", 0.45);
        put(MovementMode.REALISTIC, "landPitch", 8.0);
        put(MovementMode.REALISTIC, "speedLinesEnabled", false);
        put(MovementMode.REALISTIC, "shakeStrength", 0.6);
        put(MovementMode.REALISTIC, "explosionShakeStrength", 8.0);
        put(MovementMode.REALISTIC, "explosionShakeRange", 32.0);
        put(MovementMode.TITANFALL, "fovSpeedBoost", 15.0);
        put(MovementMode.TITANFALL, "cameraLandDip", 0.35);
        put(MovementMode.TITANFALL, "landPitch", 3.0);
        put(MovementMode.TITANFALL, "wallRunTilt", 12.0);
        put(MovementMode.TITANFALL, "speedLinesOpacity", 0.35);
        put(MovementMode.TITANFALL, "shakeStrength", 0.5);
        put(MovementMode.TEAM_FORTRESS, "fovSpeedBoost", 0.0);
        put(MovementMode.TEAM_FORTRESS, "cameraFallLag", 0.0);
        put(MovementMode.TEAM_FORTRESS, "cameraLandDip", 0.0);
        put(MovementMode.TEAM_FORTRESS, "landPitch", 0.0);
        put(MovementMode.TEAM_FORTRESS, "wallRunTilt", 0.0);
        put(MovementMode.TEAM_FORTRESS, "speedLinesEnabled", false);
        put(MovementMode.TEAM_FORTRESS, "shakeStrength", 0.0);
        put(MovementMode.TEAM_FORTRESS, "explosionShakeStrength", 2.0);
        put(MovementMode.COUNTER_STRIKE, "fovSpeedBoost", 0.0);
        put(MovementMode.COUNTER_STRIKE, "cameraFallLag", 0.0);
        put(MovementMode.COUNTER_STRIKE, "cameraLandDip", 0.1);
        put(MovementMode.COUNTER_STRIKE, "landPitch", 0.0);
        put(MovementMode.COUNTER_STRIKE, "wallRunTilt", 0.0);
        put(MovementMode.COUNTER_STRIKE, "speedLinesEnabled", false);
        put(MovementMode.COUNTER_STRIKE, "shakeStrength", 0.0);
        put(MovementMode.COUNTER_STRIKE, "explosionShakeStrength", 1.5);
    }

    @SuppressWarnings("unchecked")
    static <T> T get(MovementMode mode, String name, T fallback) {
        return (T) VALUES.getOrDefault(mode, Map.of()).getOrDefault(name, fallback);
    }
}
