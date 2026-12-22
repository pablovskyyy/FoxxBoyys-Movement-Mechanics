package net.foxxboyy.movementmechanics;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Animations that can move limbs away from the body. Client side only: call it on every
 * client that should see the animation.
 *
 * <pre>
 * // Right arm floats 6 pixels forward and back again over one second (16 pixels = 1 block)
 * LimbAnimations.play(player, Limb.RIGHT_ARM, 20,
 *         t -> new Offset(0, 0, 6 * Mth.sin(t * Mth.PI)));
 *
 * // Right arm stretches up to 2 blocks toward a point, then returns
 * LimbAnimations.reach(player, Limb.RIGHT_ARM, target, 20, 2.0F);
 * </pre>
 */
public final class LimbAnimations {

    public enum Limb { HEAD, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    /** How far a limb sits from its socket, in pixels, relative to the way the body faces. */
    public record Offset(float right, float up, float forward) {}

    /** Either a curve of offsets over progress 0..1, or a world point to reach for. */
    public record Animation(float start, int ticks, Function<Float, Offset> curve,
                            Vec3 target, float maxStretch) {
        /** Progress from 0 to 1, or -1 when not running. */
        public float progress(float age) {
            float t = (age - start) / ticks;
            return t >= 0.0F && t <= 1.0F ? t : -1.0F;
        }

        /** 0 at the ends, 1 in the middle, eased. */
        public static float outAndBack(float t) {
            return Mth.sin(t * Mth.PI);
        }
    }

    /**
     * A movement that repeats with the walk cycle. curve takes the phase in radians; weight says how
     * much of it to show, 0 to 1. It must not hold on to the player, so use something like a static method.
     */
    public record Cycle(Function<Float, Offset> curve, Function<Player, Float> weight) {}

    private static final Map<Player, Map<Limb, Cycle>> CYCLES = new WeakHashMap<>();
    private static final Map<Player, Map<Limb, Animation>> ACTIVE = new WeakHashMap<>();

    private LimbAnimations() {}

    public static void play(Player player, Limb limb, int ticks, Function<Float, Offset> curve) {
        put(player, limb, new Animation(player.tickCount, Math.max(1, ticks), curve, null, 0.0F));
    }

    /** The limb turns toward the point and leaves its socket by up to maxStretch blocks. */
    public static void reach(Player player, Limb limb, Vec3 target, int ticks, float maxStretch) {
        put(player, limb, new Animation(player.tickCount, Math.max(1, ticks), null, target, maxStretch));
    }

    /** Stays on until replaced. play and reach go on top of it. */
    public static void cycle(Player player, Limb limb, Cycle cycle) {
        CYCLES.computeIfAbsent(player, p -> new EnumMap<>(Limb.class)).put(limb, cycle);
    }

    public static Map<Limb, Cycle> cycles(Player player) {
        return CYCLES.getOrDefault(player, Map.of());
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
