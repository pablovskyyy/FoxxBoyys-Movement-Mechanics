package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GrappleClient;
import net.foxxboyy.movementmechanics.LimbAnimations;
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
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart hat;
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
        float prone = SlideAnimation.proneBlend(player);
        if (prone > 0.0F) {
            pronePose(player, prone, limbSwing, limbSwingAmount);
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

        backPose(player, limbSwing, limbSwingAmount);
        divePose(player);
        rollPose(player);
        jumpPose(player);
        fallPose(player, age);
        landPose(player);
        swingPose(player, mainArm, offArm, mirror, age);
        flipPose(player);
        aimAtRope(player, mainArm, age);
        if (SlideAnimation.holdingKatana(player)) {
            slashPose(player, mainArm, offArm, mirror, age);
        }
        flopPose(player); // last, so it wins over everything else
    }

    @Unique
    private boolean limbsMoved;

    // Vanilla doesn't reset every position each frame, and one model draws many players
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void reattachLimbs(LivingEntity entity, float limbSwing, float limbSwingAmount,
                               float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!limbsMoved) {
            return;
        }
        limbsMoved = false;
        for (ModelPart part : new ModelPart[]{head, hat, rightArm, leftArm, rightLeg, leftLeg}) {
            part.x = part.getInitialPose().x;
            part.y = part.getInitialPose().y;
            part.z = part.getInitialPose().z;
        }
    }

    // Declared after grapplePose, so detached limbs go on top of every other pose.
    // Sleeves, trousers, armour and held items copy these parts, so they come along.
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void detachLimbs(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || SlideAnimation.isFlopping(player)) {
            return;
        }
        // Walk-cycle movements first; the phase matches the swing angles in runPose
        float moving = Math.min(1.0F, limbSwingAmount * 1.5F);
        float phase = limbSwing * 0.6662F;
        if (moving > 0.0F) {
            LimbAnimations.cycles(player).forEach((limb, cycle) -> {
                float weight = cycle.weight().apply(player) * moving;
                if (weight > 0.001F) {
                    shift(limbPart(limb), cycle.curve().apply(phase), weight);
                }
            });
        }
        LimbAnimations.active(player).forEach((limb, animation) -> {
            float t = animation.progress(age);
            if (t < 0.0F) {
                return;
            }
            ModelPart part = limbPart(limb);
            limbsMoved = true;
            if (animation.target() == null) {
                shift(part, animation.curve().apply(t), 1.0F);
            } else {
                reachFor(player, part, limb, animation, LimbAnimations.Animation.outAndBack(t), age);
            }
            if (part == head) {
                hat.copyFrom(head);
            }
        });
    }

    @Unique
    private ModelPart limbPart(LimbAnimations.Limb limb) {
        // An if chain, not a switch: an enum switch adds a helper class that mixins can choke on
        return limb == LimbAnimations.Limb.HEAD ? head
                : limb == LimbAnimations.Limb.RIGHT_ARM ? rightArm
                : limb == LimbAnimations.Limb.LEFT_ARM ? leftArm
                : limb == LimbAnimations.Limb.RIGHT_LEG ? rightLeg
                : leftLeg;
    }

    @Unique
    private void shift(ModelPart part, LimbAnimations.Offset offset, float weight) {
        limbsMoved = true;
        part.x -= offset.right() * weight; // model space: -x is right, +y down, -z forward
        part.y -= offset.up() * weight;
        part.z -= offset.forward() * weight;
        if (part == head) {
            hat.copyFrom(head);
        }
    }

    @Unique
    private void reachFor(Player player, ModelPart part, LimbAnimations.Limb limb,
                          LimbAnimations.Animation animation, float amount, float age) {
        float partial = age - player.tickCount;
        // Where the socket is in the world (model y 24 is the feet)
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        double side = -part.x / 16.0;
        Vec3 socket = player.getPosition(partial).add(
                -Mth.cos(yaw) * side, (24.0 - part.y) / 16.0, -Mth.sin(yaw) * side);
        Vec3 to = animation.target().subtract(socket);
        double distance = to.length();
        if (distance < 1.0E-3) {
            return;
        }
        Vec3 dir = modelDirection(player, to.scale(1.0 / distance), yaw);

        if (limb != LimbAnimations.Limb.HEAD) {
            // A limb at rest points straight down (+y); turn it to point at the target
            float pitch = -(float) Math.acos(Mth.clamp((float) dir.y, -1.0F, 1.0F));
            part.xRot = Mth.lerp(amount, part.xRot, pitch);
            part.yRot = Mth.lerp(amount, part.yRot, (float) Mth.atan2(-dir.x, -dir.z));
            part.zRot = Mth.lerp(amount, part.zRot, 0.0F);
        }
        // An arm or leg is about 10 pixels long, so it only leaves the body for the rest of the way
        double stretch = Mth.clamp(distance * 16.0 - 10.0, 0.0, animation.maxStretch() * 16.0) * amount;
        part.x += (float) (dir.x * stretch);
        part.y += (float) (dir.y * stretch);
        part.z += (float) (dir.z * stretch);
    }

    /** A world direction as the model sees it, with the body's lean taken back out. */
    @Unique
    private static Vec3 modelDirection(Player player, Vec3 dir, float yaw) {
        double x = dir.x * Mth.cos(yaw) + dir.z * Mth.sin(yaw);
        double y = -dir.y;
        double z = dir.x * Mth.sin(yaw) - dir.z * Mth.cos(yaw);
        float body = SlideAnimation.bodyPitch(player);
        double forward = -z;
        double up = -y;
        return new Vec3(x,
                -(forward * Mth.sin(body) + up * Mth.cos(body)),
                -(forward * Mth.cos(body) - up * Mth.sin(body)));
    }

    /** Lying on the front, propped on the elbows. Moving crawls with alternate arms and legs. */
    @Unique
    private void pronePose(Player player, float prone, float limbSwing, float limbSwingAmount) {
        float moving = Math.min(1.0F, limbSwingAmount * 3.0F);
        float stroke = Mth.sin(limbSwing * 0.9F) * moving;

        // The knee on each side is drawn out in turn, opposite to the reaching arm
        pose(rightLeg, prone, 0.0F, 0.0F, 0.15F + Math.max(0.0F, -stroke) * 0.6F);
        pose(leftLeg, prone, 0.0F, 0.0F, -0.15F - Math.max(0.0F, stroke) * 0.6F);

        if (player.isUsingItem() || player.swinging) {
            // Keep the vanilla item animation, turned to match the lying body
            rightArm.xRot -= Mth.HALF_PI * prone;
            leftArm.xRot -= Mth.HALF_PI * prone;
        } else {
            pose(rightArm, prone, -2.8F + stroke * 0.35F, -0.2F, 0.1F);
            pose(leftArm, prone, -2.8F - stroke * 0.35F, 0.2F, -0.1F);
        }

        // Lift the head to look ahead instead of into the ground
        head.xRot = Mth.lerp(prone, head.xRot, head.xRot * 0.5F - 1.35F);
        hat.copyFrom(head);
    }

    /** Walking backward: short careful steps reaching behind, arms slightly out for balance. */
    @Unique
    private void backPose(Player player, float limbSwing, float limbSwingAmount) {
        float back = SlideAnimation.backBlend(player) * Math.min(1.0F, limbSwingAmount * 1.5F);
        if (back <= 0.001F) {
            return;
        }
        float stride = Mth.cos(limbSwing * 0.6662F);

        // +xRot is backwards, so the 0.15 makes the steps reach behind the body
        pose(rightLeg, back, 0.15F + stride * 0.7F, 0.0F, 0.03F);
        pose(leftLeg, back, 0.15F - stride * 0.7F, 0.0F, -0.03F);
        // Leave the arms alone while they are doing something else
        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, back, -0.3F - stride * 0.35F, 0.0F, 0.3F);
            pose(leftArm, back, -0.3F + stride * 0.35F, 0.0F, -0.3F);
        }
    }

    /** Sliding in the air: arms thrown forward, legs trailing, chin down, ready to roll. */
    @Unique
    private void divePose(Player player) {
        float dive = SlideAnimation.diveBlend(player);
        if (dive <= 0.0F) {
            return;
        }
        pose(rightArm, dive, -2.5F, 0.0F, 0.2F);
        pose(leftArm, dive, -2.5F, 0.0F, -0.2F);
        pose(rightLeg, dive, 0.35F, 0.0F, 0.08F);
        pose(leftLeg, dive, 0.75F, 0.0F, -0.08F);
        head.xRot = Mth.lerp(dive, head.xRot, 0.35F);
        hat.copyFrom(head);
    }

    /** Curled up for the somersault. */
    @Unique
    private void rollPose(Player player) {
        float tuck = SlideAnimation.rollTuck(player);
        if (tuck <= 0.0F) {
            return;
        }
        pose(rightLeg, tuck, -1.7F, 0.0F, 0.1F);
        pose(leftLeg, tuck, -1.7F, 0.0F, -0.1F);
        pose(rightArm, tuck, -1.1F, 0.0F, 0.2F);
        pose(leftArm, tuck, -1.1F, 0.0F, -0.2F);
        head.xRot = Mth.lerp(tuck, head.xRot, 0.8F);
        hat.copyFrom(head);
    }

    /** Pushing off: arms swing up and forward, one knee up, the other leg trailing. */
    @Unique
    private void jumpPose(Player player) {
        float jump = SlideAnimation.jumpBlend(player);
        if (jump <= 0.001F) {
            return;
        }
        pose(rightLeg, jump, -0.8F, 0.0F, 0.05F);
        pose(leftLeg, jump, 0.45F, 0.0F, -0.05F);
        // Leave the arms alone while they are doing something else
        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, jump, 0.4F, 0.0F, 0.25F);
            pose(leftArm, jump, -1.8F, 0.0F, -0.2F);
        }
    }

    /** Falling: arms held a little out, legs loose, with a slow gentle sway. */
    @Unique
    private void fallPose(Player player, float age) {
        float fall = SlideAnimation.fallBlend(player);
        if (fall <= 0.001F) {
            return;
        }
        float sway = Mth.sin(age * 0.15F) * 0.05F;
        pose(rightLeg, fall, -0.25F + sway, 0.0F, 0.08F);
        pose(leftLeg, fall, 0.15F - sway, 0.0F, -0.08F);
        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, fall, -0.25F, 0.0F, 1.25F + sway);
            pose(leftArm, fall, -0.25F, 0.0F, -1.25F - sway);
        }
    }

    /** Hitting the ground: deep lunge, arms out for balance, head down. */
    @Unique
    private void landPose(Player player) {
        float land = SlideAnimation.landBlend(player);
        if (land <= 0.0F) {
            return;
        }
        float angle = SlideAnimation.landLegAngle();
        pose(rightLeg, land, -angle, 0.0F, 0.1F);
        pose(leftLeg, land, angle, 0.0F, -0.1F);
        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, land, -0.7F, 0.0F, 0.8F);
            pose(leftArm, land, -0.7F, 0.0F, -0.8F);
        }
        head.xRot = Mth.lerp(land, head.xRot, 0.5F);
        hat.copyFrom(head);
    }

    /** Dead from a fall: limbs sprawled flat, head turned to the side. */
    @Unique
    private void flopPose(Player player) {
        if (!SlideAnimation.isFlopping(player)) {
            return;
        }
        float limp = SlideAnimation.flopLimp(player);
        // Limbs kick up a little on the bounce
        float kick = SlideAnimation.flopBounce(player) * 0.35F * SlideAnimation.flopDirection(player);
        pose(rightArm, limp, kick, 0.0F, 2.3F);
        pose(leftArm, limp, kick * 0.6F, 0.0F, -1.1F);
        pose(rightLeg, limp, kick * 0.5F, 0.0F, 0.35F);
        pose(leftLeg, limp, kick, 0.0F, -0.15F);
        head.xRot = Mth.lerp(limp, head.xRot, 0.0F);
        head.yRot = Mth.lerp(limp, head.yRot, 1.2F);
        hat.copyFrom(head);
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
