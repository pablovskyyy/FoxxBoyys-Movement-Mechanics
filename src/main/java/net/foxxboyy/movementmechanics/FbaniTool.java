package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/** Where each player's held item sits compared to normal. Client only, render thread only. */
public final class FbaniTool {

    /** The point of the hand the item turns about, in blocks from the shoulder joint. */
    private static final float GRIP_X = 1.0F / 16.0F;
    private static final float GRIP_Y = 0.625F;
    private static final float GRIP_Z = -0.125F;
    private static final float DEG = (float) (Math.PI / 180.0);

    /** Both as if right handed. */
    private static final class State {
        final Vector3f move = new Vector3f(); // right, up, forward, in pixels
        final Quaternionf turn = new Quaternionf();
    }

    private static final Map<Player, State> STATES = new WeakHashMap<>();

    private FbaniTool() {}

    private static State state(Player player) {
        return STATES.computeIfAbsent(player, p -> new State());
    }

    /** Puts the item back to normal, before this frame's animations are added. */
    static void reset(Player player) {
        State state = STATES.get(player);
        if (state != null) {
            state.move.zero();
            state.turn.identity();
        }
    }

    /** Moves toward the tool part of this pose. */
    static void blend(Player player, float[] pose, float weight) {
        State state = state(player);
        int base = FbaniAnimation.TOOL * FbaniAnimation.CHANNELS;
        state.move.lerp(new Vector3f(pose[base + 3], pose[base + 4], pose[base + 5]), weight);
        state.turn.slerp(new Quaternionf().rotationZYX(
                pose[base + 2] * DEG, pose[base + 1] * DEG, pose[base] * DEG), weight);
    }

    /** Writes the current place into seven floats, for the crossfade. */
    public static void save(Player player, float[] out) {
        State state = state(player);
        out[0] = state.move.x;
        out[1] = state.move.y;
        out[2] = state.move.z;
        out[3] = state.turn.x;
        out[4] = state.turn.y;
        out[5] = state.turn.z;
        out[6] = state.turn.w;
    }

    /** Part of the way (t) from a saved place to the current one. */
    public static void fade(Player player, float[] from, float t) {
        State state = state(player);
        state.move.set(from[0] + (state.move.x - from[0]) * t,
                from[1] + (state.move.y - from[1]) * t,
                from[2] + (state.move.z - from[2]) * t);
        state.turn.set(new Quaternionf(from[3], from[4], from[5], from[6]).slerp(state.turn, t));
    }

    /** Call with the stack at the hand, as translateToHand leaves it. */
    public static void apply(Player player, boolean leftHand, PoseStack stack) {
        State state = STATES.get(player);
        if (state != null) {
            transform(stack, leftHand, state.move, state.turn);
        }
    }

    /** The same, straight from a pose. Used by the editor, which shows the right hand. */
    static void apply(float[] pose, PoseStack stack) {
        int base = FbaniAnimation.TOOL * FbaniAnimation.CHANNELS;
        transform(stack, false, new Vector3f(pose[base + 3], pose[base + 4], pose[base + 5]),
                new Quaternionf().rotationZYX(pose[base + 2] * DEG, pose[base + 1] * DEG, pose[base] * DEG));
    }

    private static void transform(PoseStack stack, boolean leftHand, Vector3f move, Quaternionf turn) {
        float side = leftHand ? -1.0F : 1.0F;
        float gripX = -GRIP_X * side;
        // Model space is y down and faces -z, and the player's right is -x
        stack.translate(gripX - side * move.x / 16.0F, GRIP_Y - move.y / 16.0F, GRIP_Z - move.z / 16.0F);
        // Mirrored for the left hand
        stack.mulPose(leftHand ? new Quaternionf(turn.x, -turn.y, -turn.z, turn.w) : turn);
        stack.translate(-gripX, -GRIP_Y, -GRIP_Z);
    }
}
