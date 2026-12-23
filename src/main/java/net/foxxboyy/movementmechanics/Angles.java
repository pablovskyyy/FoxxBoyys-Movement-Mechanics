package net.foxxboyy.movementmechanics;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Rotation to model part angles. Used instead of JOML's getEulerAnglesZYX, which gives a wrong x
 * angle in the older JOML that Minecraft ships, whenever the y angle isn't zero.
 */
public final class Angles {

    private Angles() {}

    /** Stores xRot, yRot, zRot in out, so that rotationZYX(z, y, x) gives q back. */
    public static Vector3f zyx(Quaternionf q, Vector3f out) {
        float x = q.x, y = q.y, z = q.z, w = q.w;
        float sin = 2.0F * (w * y - x * z) / (x * x + y * y + z * z + w * w);
        if (Math.abs(sin) > 0.99999F) {
            // Straight up or down: x and z turn about the same axis, so give it all to x
            float side = Math.signum(sin);
            return out.set((float) Math.atan2(side * 2.0F * (x * y - w * z), 2.0F * (x * z + w * y) * side),
                    side * (float) (Math.PI / 2.0), 0.0F);
        }
        return out.set(
                (float) Math.atan2(2.0F * (y * z + w * x), w * w - x * x - y * y + z * z),
                (float) Math.asin(sin),
                (float) Math.atan2(2.0F * (x * y + w * z), w * w + x * x - y * y - z * z));
    }
}
