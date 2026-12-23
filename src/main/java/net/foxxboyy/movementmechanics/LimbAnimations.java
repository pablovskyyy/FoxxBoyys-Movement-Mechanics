package net.foxxboyy.movementmechanics;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

public final class LimbAnimations {
    public enum Limb { HEAD, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    public record Offset(float right, float up, float forward) {}

    public record Animation(float start, int ticks, Function<Float, Offset> curve,
                            Vec3 target, float maxStretch) {
        public float progress(float age) {
            float t = (age - start) / ticks;
            return t >= 0.0F && t <= 1.0F ? t : -1.0F;
        }

        public static float outAndBack(float t) {
            return Mth.sin(t * Mth.PI);
        }
    }

    private static final Map<Player, Map<Limb, Animation>> ACTIVE = new WeakHashMap<>();

    private LimbAnimations() {}

    public static void play(Player player, Limb limb, int ticks, Function<Float, Offset> curve) {
        put(player, limb, new Animation(player.tickCount, Math.max(1, ticks), curve, null, 0.0F));
    }

    public static void reach(Player player, Limb limb, Vec3 target, int ticks, float maxStretch) {
        put(player, limb, new Animation(player.tickCount, Math.max(1, ticks), null, target, maxStretch));
    }

    public static void stop(Player player, Limb limb) {
        Map<Limb, Animation> limbs = ACTIVE.get(player);
        if (limbs != null) {
            limbs.remove(limb);
        }
    }

    public static Map<Limb, Animation> active(Player player) {
        return ACTIVE.getOrDefault(player, Map.of());
    }

    private static void put(Player player, Limb limb, Animation animation) {
        ACTIVE.computeIfAbsent(player, p -> new EnumMap<>(Limb.class)).put(limb, animation);
    }
}
