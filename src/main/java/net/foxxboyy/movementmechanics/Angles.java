package net.foxxboyy.movementmechanics;

import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Angles {
    private Angles() {}

    public static Vector3f zyx(Quaternionf q, Vector3f out) {
        float x = q.x, y = q.y, z = q.z, w = q.w;
        float sin = 2.0F * (w * y - x * z) / (x * x + y * y + z * z + w * w);
        if (Math.abs(sin) > 0.99999F) {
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
