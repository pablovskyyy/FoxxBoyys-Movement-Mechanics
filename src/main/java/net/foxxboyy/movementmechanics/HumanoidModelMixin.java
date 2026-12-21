package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GrappleClient;
import net.foxxboyy.movementmechanics.SlideAnimation;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class HumanoidModelMixin {
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightLeg;
    @Shadow @Final public ModelPart leftLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void slidePose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                           float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        float blend = SlideAnimation.blend(player);
        if (blend <= 0.0F) {
            runPose(player, limbSwing, limbSwingAmount);
            wallRunPose(player, age);
            return;
        }
        // Small looping motion so the slide looks alive. "age" counts ticks.
        float sway = Mth.sin(age * 0.5F) * 0.12F;
        float shake = Mth.sin(age * 1.7F) * 0.04F;

        // Radians. Negative xRot swings a limb forward.
        pose(rightLeg, blend, -1.35F + shake, 0.15F, rightLeg.zRot);
        pose(leftLeg, blend, -0.9F - shake, -0.1F, leftLeg.zRot);
        pose(rightArm, blend, 0.6F + sway, rightArm.yRot, 0.5F + sway);
        pose(leftArm, blend, -0.4F - sway, leftArm.yRot, -0.7F + sway);
    }

    // Declared after slidePose, so it runs afterwards and layers on top of it
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void grapplePose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        boolean rightHanded = player.getMainArm() == HumanoidArm.RIGHT;
        ModelPart mainArm = rightHanded ? rightArm : leftArm;
        ModelPart offArm = rightHanded ? leftArm : rightArm;
        float mirror = rightHanded ? 1.0F : -1.0F;

        swingPose(player, mainArm, offArm, mirror, age);
        flipPose(player);
        aimAtRope(player, mainArm, age);
        if (SlideAnimation.holdingKatana(player)) {
            slashPose(player, mainArm, offArm, mirror, age);
        }
    }

    /** Hanging from the rope: one arm up, the other out, legs trailing with speed. */
    @Unique
    private void swingPose(Player player, ModelPart mainArm, ModelPart offArm, float mirror, float age) {
        float swing = SlideAnimation.swingBlend(player);
        if (swing <= 0.0F) {
            return;
        }
        float forward = SlideAnimation.swayForward(player);
        float right = SlideAnimation.swayRight(player);
        // Trail behind the movement: +xRot is backwards, +zRot is to the right
        float back = Mth.clamp(forward * 1.4F, -1.1F, 1.1F);
        float side = Mth.clamp(-right * 1.0F, -0.5F, 0.5F);
        float kick = Mth.sin(age * 0.3F) * 0.06F;

        // Free arm: held out from the body, dragged by the movement
        float outward = -0.7F * mirror + side * 1.2F;
        outward = mirror > 0 ? Math.min(outward, -0.15F) : Math.max(outward, 0.15F);
        pose(offArm, swing, back * 1.1F + 0.15F - kick, 0.0F, outward);

        // The leg on the side being swung towards moves further, so the legs never pass through each other
        float rightZ = side > 0 ? side : side * 0.5F;
        float leftZ = side < 0 ? side : side * 0.5F;
        pose(rightLeg, swing, back + 0.08F + kick, 0.0F, rightZ + 0.06F);
        pose(leftLeg, swing, back - 0.08F - kick, 0.0F, leftZ - 0.06F);
    }

    /** Holds both legs together during a flip, so the vanilla walk cycle can't fight the rotation. */
    @Unique
    private void flipPose(Player player) {
        float tuck = SlideAnimation.flipTuck(player);
        if (tuck <= 0.0F) {
            return;
        }
        pose(rightLeg, tuck, -1.2F, 0.0F, 0.05F);
        pose(leftLeg, tuck, -1.2F, 0.0F, -0.05F);
        pose(rightArm, tuck, -0.9F, 0.0F, 0.25F);
        pose(leftArm, tuck, -0.9F, 0.0F, -0.25F);
    }

    /** Points the main arm down the rope, wherever it goes. */
    @Unique
    private void aimAtRope(Player player, ModelPart arm, float age) {
        float partial = age - player.tickCount;
        Vec3 end = GrappleClient.ropeEnd(player, partial);
        if (end == null) {
            return;
        }
        Vec3 dir = end.subtract(GrappleClient.shoulder(player, partial)).normalize();
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;

        // World direction to model space, where -x is right, +y is down and -z is forward
        float x = (float) (dir.x * Mth.cos(yaw) + dir.z * Mth.sin(yaw));
        float y = (float) -dir.y;
        float z = (float) (dir.x * Mth.sin(yaw) - dir.z * Mth.cos(yaw));

        // The body is already rotated, so take that rotation back out of the rope direction
        float body = SlideAnimation.bodyPitch(player);
        float forward = -z;
        float up = -y;
        z = -(forward * Mth.cos(body) - up * Mth.sin(body));
        y = -(forward * Mth.sin(body) + up * Mth.cos(body));
        z = Math.min(z, 0.0F); // never reach behind the back

        float pitch = -(float) Math.acos(Mth.clamp(y, -1.0F, 1.0F));
        float turn = (float) Mth.atan2(-x, -z);
        arm.xRot = pitch;
        arm.yRot = turn;
        arm.zRot = 0.0F;
    }

    @Unique
    private void slashPose(Player player, ModelPart mainArm, ModelPart offArm, float mirror, float age) {
        float t = player.getAttackAnim(age - player.tickCount); // 0 to 1 over one swing
        if (t <= 0.0F) {
            return;
        }
        float weight = Math.min(1.0F, Math.min(t * 6.0F, (1.0F - t) * 4.0F));
        float cut = Mth.clamp((t - 0.2F) / 0.5F, 0.0F, 1.0F); // wind up, then slice
        cut = cut * cut * (3.0F - 2.0F * cut);

        if (SlideAnimation.isSliding(player)) {
            // Low, flat sweep across the body
            pose(mainArm, weight, -1.3F, Mth.lerp(cut, 1.5F, -1.1F) * mirror, 0.2F * mirror);
        } else {
            // Overhead diagonal slash
            pose(mainArm, weight, Mth.lerp(cut, -2.9F, -0.3F),
                    Mth.lerp(cut, 0.6F, -0.7F) * mirror, Mth.lerp(cut, 0.4F, -0.2F) * mirror);
            pose(offArm, weight, 0.5F * cut, 0.0F, -0.5F * mirror);
        }
    }

    /** Replaces the vanilla walk/run cycle: longer strides and pumping arms. */
    @Unique
    private void runPose(Player player, float limbSwing, float limbSwingAmount) {
        float run = SlideAnimation.runBlend(player) * Math.min(1.0F, limbSwingAmount * 1.5F);
        if (run <= 0.0F) {
            return;
        }
        float stride = Mth.sin(limbSwing * 0.6662F);

        pose(rightLeg, run, stride * 1.25F, 0.0F, 0.0F);
        pose(leftLeg, run, -stride * 1.25F, 0.0F, 0.0F);
        // Leave the arms alone while they are doing something else
        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, run, -0.25F - stride * 1.3F, 0.0F, 0.12F);
            pose(leftArm, run, -0.25F + stride * 1.3F, 0.0F, -0.12F);
        }
    }

    @Unique
    private void wallRunPose(Player player, float age) {
        float wall = SlideAnimation.wallBlend(player);
        if (wall <= 0.0F) {
            return;
        }
        float stride = Mth.sin(age * 0.9F); // running cycle
        boolean wallOnRight = SlideAnimation.wallSide(player) > 0;

        pose(rightLeg, wall, stride * 1.1F, 0.0F, wallOnRight ? 0.2F : 0.0F);
        pose(leftLeg, wall, -stride * 1.1F, 0.0F, wallOnRight ? 0.0F : -0.2F);
        // Arm on the wall side reaches out, the other one pumps
        if (wallOnRight) {
            pose(rightArm, wall, -0.3F + stride * 0.15F, 0.0F, 1.4F);
            pose(leftArm, wall, stride * 0.9F, 0.0F, -0.25F);
        } else {
            pose(leftArm, wall, -0.3F - stride * 0.15F, 0.0F, -1.4F);
            pose(rightArm, wall, -stride * 0.9F, 0.0F, 0.25F);
        }
    }

    /** Moves a limb from its normal pose towards the slide pose. */
    @Unique
    private static void pose(ModelPart part, float blend, float x, float y, float z) {
        part.xRot = Mth.lerp(blend, part.xRot, x);
        part.yRot = Mth.lerp(blend, part.yRot, y);
        part.zRot = Mth.lerp(blend, part.zRot, z);
    }
}
