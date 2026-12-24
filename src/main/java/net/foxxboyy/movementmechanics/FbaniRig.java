package net.foxxboyy.movementmechanics;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class FbaniRig {
    private static final int BODY = 1;
    private static final float HIPS = 12.0F;
    /** Vanilla moves every player's arms to this height, though the slim model is baked half a pixel lower. */
    private static final float ARM_HEIGHT = 2.0F;
    private static final float DEG = (float) (Math.PI / 180.0);

    private static final Quaternionf TORSO = new Quaternionf();
    private static final Quaternionf OWN = new Quaternionf();

    static final Vector3f POSITION = new Vector3f();

    static final Vector3f ANGLES = new Vector3f();

    private FbaniRig() {}

    private static final float SWAY_ANGLE = 35.0F * DEG;
    private static final Vector3f PIVOT = new Vector3f();

    static void sway(int index, float[] pose, float[] amounts, float forward, float right) {
        if (amounts[BODY] > 0.0F) {
            int body = BODY * FbaniAnimation.CHANNELS;
            float angle = amounts[BODY] * SWAY_ANGLE;

            TORSO.rotationZYX(right * angle, 0.0F, -forward * angle);
            PIVOT.set(-pose[body + 3], HIPS - pose[body + 4], -pose[body + 5]);
            TORSO.transform(POSITION.sub(PIVOT)).add(PIVOT);
            if (index == BODY) {
                OWN.rotationZYX(ANGLES.z, ANGLES.y, ANGLES.x);
                Angles.zyx(TORSO.mul(OWN), ANGLES);
                return;
            }
        }
        if (index != BODY) {
            float angle = amounts[index] * SWAY_ANGLE * (index == 0 ? -1.0F : 1.0F);
            ANGLES.x += forward * angle;
            ANGLES.z -= right * angle;
        }
    }

    static void place(ModelPart part, int index, float[] pose, float lookX, float lookY) {
        int base = index * FbaniAnimation.CHANNELS;
        int body = BODY * FbaniAnimation.CHANNELS;
        float bodyX = pose[body] * DEG;
        float bodyY = pose[body + 1] * DEG;
        float bodyZ = pose[body + 2] * DEG;
        boolean turned = bodyX != 0.0F || bodyY != 0.0F || bodyZ != 0.0F;

        PartPose rest = part.getInitialPose();
        boolean isBody = index == BODY;
        float restY = index == 2 || index == 3 ? ARM_HEIGHT : rest.y;
        POSITION.set(rest.x - (isBody ? 0.0F : pose[base + 3]),
                restY - (isBody ? 0.0F : pose[base + 4]) - HIPS,
                rest.z - (isBody ? 0.0F : pose[base + 5]));
        if (turned) {
            TORSO.rotationZYX(bodyZ, bodyY, bodyX).transform(POSITION);
        }

        POSITION.add(-pose[body + 3], HIPS - pose[body + 4], -pose[body + 5]);

        ANGLES.set(pose[base] * DEG, pose[base + 1] * DEG, pose[base + 2] * DEG);
        if (turned && !isBody) {
            OWN.rotationZYX(ANGLES.z, ANGLES.y, ANGLES.x);
            Angles.zyx(TORSO.mul(OWN), ANGLES);
        }
        if (lookX != 0.0F || lookY != 0.0F) {
            look(lookX, lookY);
        }
    }

    private static final Vector3f SIDE = new Vector3f();
    private static final Vector3f UP = new Vector3f();
    private static final Vector3f FRONT = new Vector3f();
    private static final float STRAIGHT = (float) (Math.PI / 2.0);

    private static void look(float pitch, float yaw) {
        OWN.rotationZYX(ANGLES.z, ANGLES.y, ANGLES.x);
        OWN.transform(SIDE.set(1.0F, 0.0F, 0.0F));
        OWN.transform(UP.set(0.0F, 1.0F, 0.0F));
        OWN.transform(FRONT.set(0.0F, 0.0F, 1.0F));
        float nod = (float) Math.asin(Math.max(-1.0F, Math.min(1.0F, -FRONT.y)));
        float turn = (float) Math.atan2(FRONT.x, FRONT.z);
        float tilt = (float) Math.atan2(SIDE.y, UP.y);
        nod = Math.max(-STRAIGHT, Math.min(STRAIGHT, nod + pitch));
        Angles.zyx(OWN.rotationYXZ(turn + yaw, nod, tilt), ANGLES);
    }
}
