package net.foxxboyy.movementmechanics;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

enum GrappleStyle {
    KATANA, TF2, TITANFALL;

    static final double TF2_PULL = 750 * Config.HU_PER_SECOND;
    static final double TF2_HOOK_SPEED = 1500 * Config.HU_PER_SECOND;
    static final double TF2_JUMP_OFF = 375 * Config.HU_PER_SECOND;
    static final int TF2_REFIRE_TICKS = 10;
    static final double TF2_RANGE = 64.0;

    static final int TF_CHARGES = 2;
    static final int TF_RECHARGE_TICKS = 160;
    static final double TF_HOOK_SPEED = 3.0;
    static final double TF_JUMP_BOOST = 0.5;
    private static final double TF_PULL_ACCEL = 0.14;
    private static final double TF_PULL_SPEED = 1.25;
    private static final double TF_MAX_SPEED = 1.8;
    private static final double TF_GRAVITY_HELP = 0.05;
    private static final double TF_LOOK_STEER = 0.035;

    static GrappleStyle current() {
        return switch (Config.mode()) {
            case TEAM_FORTRESS -> TF2;
            case TITANFALL -> TITANFALL;
            default -> KATANA;
        };
    }

    static Vec3 tf2Velocity(Vec3 toAnchor) {
        double d = toAnchor.length();
        return d < 1.0E-6 ? Vec3.ZERO : toAnchor.scale(Math.min(TF2_PULL, d) / d);
    }

    static Vec3 titanfallVelocity(LocalPlayer player, Vec3 v, Vec3 toAnchor) {
        if (!player.onGround() && !player.isInWater()) {
            v = new Vec3(v.x / 0.91, v.y / 0.98 + TF_GRAVITY_HELP, v.z / 0.91);
        }
        Vec3 n = toAnchor.normalize();
        double along = v.dot(n);
        if (along < TF_PULL_SPEED) {
            v = v.add(n.scale(Math.min(TF_PULL_ACCEL, TF_PULL_SPEED - along)));
        }
        Vec3 look = player.getLookAngle();
        v = v.add(look.x * TF_LOOK_STEER, look.y * TF_LOOK_STEER, look.z * TF_LOOK_STEER);
        if (player.onGround() && n.y > 0.15) {
            v = new Vec3(v.x, Math.max(v.y, 0.35), v.z);
        }
        double speed = v.length();
        return speed > TF_MAX_SPEED ? v.scale(TF_MAX_SPEED / speed) : v;
    }
}
