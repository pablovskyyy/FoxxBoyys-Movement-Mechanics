package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

public final class FbaniTool {
    private static final float GRIP_X = 1.0F / 16.0F;
    private static final float GRIP_Y = 0.625F;
    private static final float GRIP_Z = -0.125F;
    private static final float DEG = (float) (Math.PI / 180.0);

    private static final class State {
        final Vector3f move = new Vector3f();
        final Quaternionf turn = new Quaternionf();
    }

    private static final Map<Player, State> STATES = new WeakHashMap<>();

    private FbaniTool() {}

    private static final Map<Player, State> OFF_STATES = new WeakHashMap<>();

    private static State state(Map<Player, State> states, Player player) {
        return states.computeIfAbsent(player, p -> new State());
    }

    static void reset(Player player) {
        for (Map<Player, State> states : java.util.List.of(STATES, OFF_STATES)) {
            State state = states.get(player);
            if (state != null) {
                state.move.zero();
                state.turn.identity();
            }
        }
    }

    /** The layer is TOOL or OFF_TOOL. */
    static void blend(Player player, int layer, float[] pose, float weight) {
        State state = state(layer == FbaniAnimation.OFF_TOOL ? OFF_STATES : STATES, player);
        state.move.lerp(move(pose, layer), weight);
        state.turn.slerp(turn(pose, layer), weight);
    }

    private static Vector3f move(float[] pose, int layer) {
        int base = layer * FbaniAnimation.CHANNELS;
        return new Vector3f(pose[base + 3], pose[base + 4], pose[base + 5]);
    }

    private static Quaternionf turn(float[] pose, int layer) {
        int base = layer * FbaniAnimation.CHANNELS;
        return new Quaternionf().rotationZYX(pose[base + 2] * DEG, pose[base + 1] * DEG, pose[base] * DEG);
    }

    /** Fills 14 floats: the main tool, then the off one. */
    public static void save(Player player, float[] out) {
        write(state(STATES, player), out, 0);
        write(state(OFF_STATES, player), out, 7);
    }

    private static void write(State state, float[] out, int at) {
        out[at] = state.move.x;
        out[at + 1] = state.move.y;
        out[at + 2] = state.move.z;
        out[at + 3] = state.turn.x;
        out[at + 4] = state.turn.y;
        out[at + 5] = state.turn.z;
        out[at + 6] = state.turn.w;
    }

    public static void fade(Player player, float[] from, float t) {
        fade(state(STATES, player), from, 0, t);
        fade(state(OFF_STATES, player), from, 7, t);
    }

    private static void fade(State state, float[] from, int at, float t) {
        state.move.set(from[at] + (state.move.x - from[at]) * t,
                from[at + 1] + (state.move.y - from[at + 1]) * t,
                from[at + 2] + (state.move.z - from[at + 2]) * t);
        state.turn.set(new Quaternionf(from[at + 3], from[at + 4], from[at + 5], from[at + 6]).slerp(state.turn, t));
    }

    public static void apply(Player player, boolean leftHand, PoseStack stack) {
        State state = STATES.get(player);
        if (state != null) {
            transform(stack, leftHand, leftHand, state.move, state.turn);
        }
    }

    /** Off tool values are made for the left hand, so they are flipped when that hand is the right one. */
    public static void applyOff(Player player, boolean leftHand, PoseStack stack) {
        State state = OFF_STATES.get(player);
        if (state != null) {
            transform(stack, leftHand, !leftHand, state.move, state.turn);
        }
    }

    static void apply(float[] pose, PoseStack stack) {
        transform(stack, false, false, move(pose, FbaniAnimation.TOOL), turn(pose, FbaniAnimation.TOOL));
    }

    static void applyOff(float[] pose, PoseStack stack) {
        transform(stack, true, false, move(pose, FbaniAnimation.OFF_TOOL), turn(pose, FbaniAnimation.OFF_TOOL));
    }

    private static void transform(PoseStack stack, boolean leftHand, boolean mirrored,
                                  Vector3f move, Quaternionf turn) {
        float gripX = leftHand ? GRIP_X : -GRIP_X;
        float side = mirrored ? -1.0F : 1.0F;

        stack.translate(gripX - side * move.x / 16.0F, GRIP_Y - move.y / 16.0F, GRIP_Z - move.z / 16.0F);

        stack.mulPose(mirrored ? new Quaternionf(turn.x, -turn.y, -turn.z, turn.w) : turn);
        stack.translate(-gripX, -GRIP_Y, -GRIP_Z);
    }
}
