package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.Angles;
import net.foxxboyy.movementmechanics.GrappleClient;
import net.foxxboyy.movementmechanics.GunCompat;
import net.foxxboyy.movementmechanics.MovementPackets.CoverPacket;
import java.util.Map;
import java.util.WeakHashMap;
import net.foxxboyy.movementmechanics.LimbAnimations;
import net.foxxboyy.movementmechanics.BuiltInAnimations;
import net.minecraft.client.model.geom.PartPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.foxxboyy.movementmechanics.SlideAnimation;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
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

// After the gun mods, which use the default priority of 1000
@Mixin(value = HumanoidModel.class, priority = 1500)
public class HumanoidModelMixin {
    @Shadow @Final public ModelPart head;

    @Shadow
    @Final
    public ModelPart body;
    @Shadow @Final public ModelPart hat;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightLeg;
    @Shadow @Final public ModelPart leftLeg;

    // Mouse clicks would otherwise swing the arms and twist the body like a melee hit
    @Inject(method = "setupAttackAnimation(Lnet/minecraft/world/entity/LivingEntity;F)V", at = @At("HEAD"),
            cancellable = true)
    private void noSwingWithGun(LivingEntity entity, float age, CallbackInfo ci) {
        if (entity instanceof Player player && GunCompat.holdingGun(player)) {
            ci.cancel();
        }
    }

    @Unique
    private final float[] gunPose = new float[6];
    @Unique
    private boolean gunPosed;

    // Declared first, so it runs first: keeps the arms the gun mod has just posed
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void keepGunPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        gunPosed = entity instanceof Player player && age != 0.0F && GunCompat.holdingGun(player);
        if (gunPosed) {
            gunPose[0] = rightArm.xRot;
            gunPose[1] = rightArm.yRot;
            gunPose[2] = rightArm.zRot;
            gunPose[3] = leftArm.xRot;
            gunPose[4] = leftArm.yRot;
            gunPose[5] = leftArm.zRot;
        }
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void slidePose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                           float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || GunCompat.firstPersonGun(player, age)) {
            return;
        }
        float prone = SlideAnimation.proneBlend(player);
        if (prone > 0.0F) {
            return;
        }
        float blend = SlideAnimation.blend(player);
        if (blend <= 0.0F) {
            runPose(player, limbSwing, limbSwingAmount);
            wallRunPose(player, age);
            float climb = SlideAnimation.wallBlend(player)
                    * net.foxxboyy.movementmechanics.SlideClient.grabFacing(player);
            if (climb > 0.001F) {
                play(BuiltInAnimations.CLIMB, 0.0F, climb, player.isUsingItem() || player.swinging,
                        look(headYaw, headPitch));
            }
            return;
        }
        if (age == 0.0F) {
            return;
        }

        float weight = Math.min(1.0F, blend) * (1.0F - SlideAnimation.diveBlend(player))
                * (1.0F - SlideAnimation.rollTuck(player));
        if (weight <= 0.001F) {
            return;
        }
        Quaternionf look = look(headYaw, headPitch);
        play(BuiltInAnimations.SLIDE, age / 20.0F, weight,
                player.isUsingItem() || player.swinging, look);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void grapplePose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || GunCompat.firstPersonGun(player, age)) {
            return;
        }
        boolean rightHanded = GrappleClient.ropeArm(player) == HumanoidArm.RIGHT;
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
            // The katana is in the main hand, even when the other arm holds the rope
            boolean rightKatana = player.getMainArm() == HumanoidArm.RIGHT;
            slashPose(player, rightKatana ? rightArm : leftArm, rightKatana ? leftArm : rightArm,
                    rightKatana ? 1.0F : -1.0F, age);
            if (rightKatana != rightHanded) {
                aimAtRope(player, mainArm, age);
            }
        }
        flopPose(player);
    }

    @Unique
    private boolean limbsMoved;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void reattachLimbs(LivingEntity entity, float limbSwing, float limbSwingAmount,
                               float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!limbsMoved) {
            return;
        }
        limbsMoved = false;
        body.x = body.getInitialPose().x;
        body.y = body.getInitialPose().y;
        body.z = body.getInitialPose().z;
        body.zRot = 0.0F;
        head.zRot = 0.0F;
        hat.zRot = 0.0F;
        reattach(head);
        reattach(hat);
        reattach(rightArm);
        reattach(leftArm);
        reattach(rightLeg);
        reattach(leftLeg);
    }

    @Unique
    private static void reattach(ModelPart part) {
        PartPose rest = part.getInitialPose();
        part.x = rest.x;
        part.y = rest.y;
        part.z = rest.z;
    }

    @Unique
    private final Quaternionf clipTurn = new Quaternionf();
    @Unique
    private final Quaternionf partTurn = new Quaternionf();
    @Unique
    private final Vector3f clipMove = new Vector3f();
    @Unique
    private final Vector3f clipAngles = new Vector3f();

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void robloxPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                            float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F || SlideAnimation.isFlopping(player)
                || player.isPassenger() || player.isFallFlying() || player.getAbilities().flying
                || CoverPacket.of(player) != null) {
            return;
        }
        float seconds = age / 20.0F;
        Quaternionf look = look(headYaw, headPitch);
        boolean hooked = GrappleClient.ropeEnd(player, 1.0F) != null;
        boolean armsBusy = hooked || player.isUsingItem() || player.swinging
                || SlideAnimation.holdingKatana(player);
        // Moving on foot swings the arms the same with or without the katana
        boolean handsBusy = hooked || player.isUsingItem() || player.swinging;

        float prone = SlideAnimation.proneBlend(player);
        if (prone > 0.0F) {
            play(BuiltInAnimations.CRAWL, limbSwing * 0.18F, prone, false, look);
            float fours = prone * SlideAnimation.foursBlend(player);
            if (fours > 0.0F) {
                // A fresh look: playing the head changes the one passed in
                play(BuiltInAnimations.CRAWL_FOURS,
                        net.foxxboyy.movementmechanics.FbaniPlayback.crawlSwing(player, limbSwing) * 0.18F, fours, false, look(headYaw, headPitch));
            }
            return;
        }

        float free = (1.0F - SlideAnimation.blend(player)) * (1.0F - SlideAnimation.wallBlend(player))
                * (1.0F - SlideAnimation.flipTuck(player)) * (1.0F - SlideAnimation.diveBlend(player))
                * (1.0F - SlideAnimation.rollTuck(player)) * (1.0F - SlideAnimation.landBlend(player))
                * (1.0F - SlideAnimation.swingBlend(player));
        boolean climbing = BuiltInAnimations.isClimbing(player);
        if (player.isInWater() || hooked || climbing) {
            free = 0.0F;
        }
        float ground = free * SlideAnimation.runBlend(player) * Math.min(1.0F, limbSwingAmount * 1.5F);
        if (ground > 0.001F) {
            float direction = SlideAnimation.backBlend(player) > 0.5F ? -1.0F : 1.0F;
            boolean running = player.isSprinting();
            BuiltInAnimations.Clip clip = running ? BuiltInAnimations.RUN : BuiltInAnimations.WALK;

            double pace = net.foxxboyy.movementmechanics.FbaniPlayback.groundTicks(player, age, running) / 20.0;
            play(clip, (float) (pace % clip.length()) * direction, ground, handsBusy, look);
        }
        float jump = free * SlideAnimation.jumpBlend(player);
        if (jump > 0.001F) {
            play(BuiltInAnimations.JUMP, seconds, jump, handsBusy, look);
        }
        float fall = free * SlideAnimation.fallBlend(player);
        if (fall > 0.001F) {
            play(BuiltInAnimations.FALL, seconds, fall, handsBusy, look);
        }

        if (climbing && !hooked) {
            play(net.foxxboyy.movementmechanics.SlideClient.isPickClimbing(player)
                            ? BuiltInAnimations.PICK_CLIMB : BuiltInAnimations.CLIMB,
                    BuiltInAnimations.climbSeconds(player, age), 1.0F, armsBusy, look);
        }
        if (BuiltInAnimations.isEating(player)) {
            boolean right = (player.getUsedItemHand() == InteractionHand.MAIN_HAND)
                    == (player.getMainArm() == HumanoidArm.RIGHT);
            Quaternionf raise = new Quaternionf();
            (right ? BuiltInAnimations.EAT_RIGHT : BuiltInAnimations.EAT_LEFT)
                    .sample(right ? 2 : 3, seconds, raise, new Vector3f());
            Vector3f angles = Angles.zyx(raise, new Vector3f());
            ModelPart eating = right ? rightArm : leftArm;
            eating.xRot = angles.x;
            eating.yRot = angles.y;
            eating.zRot = angles.z;
        }
    }

    @Unique
    private static Quaternionf look(float headYaw, float headPitch) {
        return new Quaternionf().rotationZYX(0.0F, headYaw * Mth.DEG_TO_RAD, headPitch * Mth.DEG_TO_RAD);
    }

    @Unique
    private void play(BuiltInAnimations.Clip clip, float seconds, float weight, boolean keepArms, Quaternionf look) {
        limbsMoved = true;

        ModelPart[] parts = fadedParts();
        Quaternionf rotation = clipTurn;
        Vector3f move = clipMove;
        for (int i = 0; i < parts.length; i++) {
            boolean busy = keepArms && (i == 2 || i == 3);

            if ((busy && clip != BuiltInAnimations.SLIDE) || !clip.sample(i, seconds, rotation, move)) {
                continue;
            }
            ModelPart part = parts[i];
            PartPose rest = part.getInitialPose();
            part.x = Mth.lerp(weight, part.x, rest.x + move.x);
            part.y = Mth.lerp(weight, part.y, rest.y + move.y);
            part.z = Mth.lerp(weight, part.z, rest.z + move.z);
            if (busy) {
                continue;
            }
            if (part == head) {
                rotation.mul(look);
            }
            Vector3f angles = Angles.zyx(partTurn.rotationZYX(part.zRot, part.yRot, part.xRot)
                    .slerp(rotation, weight), clipAngles);
            part.xRot = angles.x;
            part.yRot = angles.y;
            part.zRot = angles.z;
        }
        hat.copyFrom(head);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void coverPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                           float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F) {
            return;
        }
        CoverPacket cover = CoverPacket.of(player);
        if (cover == null || (cover.peeking() && cover.kind() != CoverPacket.LOW)) {
            coverHead.remove(player);
            return;
        }
        if (cover.peeking()) {
            coverHead.remove(player);
            return;
        }

        // The inventory preview and the world draw this player in the same frame with different
        // head angles, so sharing the eased value between them jitters. Skip easing in menus.
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        head.yRot = player == mc.player && mc.screen != null
                ? Mth.clamp(Mth.wrapDegrees(headYaw) * Mth.DEG_TO_RAD, -1.3F, 1.3F)
                : coverHeadYaw(player, headYaw, age);
        float shuffle = Mth.sin(limbSwing * 1.5F) * Math.min(1.0F, limbSwingAmount * 4.0F) * 0.2F;
        if (cover.kind() == CoverPacket.LOW) {
            crouchAt(22.0F, 1.0F);
            for (ModelPart arm : new ModelPart[]{rightArm, leftArm}) {
                arm.xRot = -0.9F;
                arm.yRot = 0.0F;
            }

            tuckLeg(rightLeg, 22.0F, 5.0F, -1.52F + shuffle);
            tuckLeg(leftLeg, 22.0F, 5.0F, -1.52F - shuffle);
            rightLeg.yRot = 0.15F;
            leftLeg.yRot = -0.15F;
        } else {
            rightArm.xRot = 0.1F;
            leftArm.xRot = 0.1F;
            rightArm.zRot = 0.2F;
            leftArm.zRot = -0.2F;
            rightLeg.xRot = shuffle;
            leftLeg.xRot = -shuffle;
        }
        hat.copyFrom(head);
    }

    @Unique
    private final Map<Player, float[]> coverHead = new WeakHashMap<>();

    @Unique
    private float coverHeadYaw(Player player, float headYaw, float age) {
        float yaw = Mth.wrapDegrees(headYaw);
        float[] last = coverHead.get(player);
        if (last != null && (age - last[1] > 5.0F || age < last[1])) {
            last = null;
        }
        float target = yaw * Mth.DEG_TO_RAD;

        if (last != null && Math.abs(yaw) > 150.0F) {
            target = Math.copySign(Math.abs(target), last[0]);
        }
        target = Mth.clamp(target, -1.3F, 1.3F);
        if (last == null) {
            coverHead.put(player, new float[]{target, age});
            return target;
        }

        float ease = 1.0F - (float) Math.exp(-(age - last[1]) * 0.6F);
        last[0] += (target - last[0]) * ease;
        last[1] = age;
        return last[0];
    }

    @Unique
    private void crouchAt(float hips, float lean) {
        limbsMoved = true;
        body.xRot = lean;
        body.y = hips - 12.0F * Mth.cos(lean);
        body.z = -12.0F * Mth.sin(lean);
        head.y = body.y;
        head.z = body.z;
        for (ModelPart arm : new ModelPart[]{rightArm, leftArm}) {
            arm.y = body.y + 2.0F;
            arm.z = body.z;
        }
        hat.copyFrom(head);
    }

    @Unique
    private void tuckLeg(ModelPart leg, float y, float z, float angle) {
        leg.y = y;
        leg.z = z;
        leg.xRot = angle;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void chosenPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                            float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F) {
            return;
        }

        if (net.foxxboyy.movementmechanics.FbaniPlayback.apply(player, fadedParts(),
                limbSwing, limbSwingAmount, age, headYaw, headPitch)) {
            limbsMoved = true;
            hat.copyFrom(head);
        }
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void vaultPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                           float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F) {
            return;
        }
        net.foxxboyy.movementmechanics.MovementPackets.VaultPacket.Vault vault =
                net.foxxboyy.movementmechanics.MovementPackets.VaultPacket.of(player);
        if (vault == null) {
            return;
        }
        float partial = Mth.clamp(age - player.tickCount, 0.0F, 1.0F);
        net.minecraft.world.phys.Vec3 rel = vault.edge().subtract(player.getPosition(partial));
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        float ahead = (float) (rel.z * Mth.cos(yaw) - rel.x * Mth.sin(yaw));
        float weight = Mth.clamp((player.level().getGameTime() - vault.since() + partial) / 3.0F, 0.0F, 1.0F);

        float edgeY = 24.016F - (float) rel.y * 17.067F;
        float edgeZ = -ahead * 17.067F;

        float over = Mth.clamp((0.15F - ahead) / 0.4F, 0.0F, 1.0F);
        over = over * over * (3.0F - 2.0F * over);
        // Off a pickaxe climb the pose straightens up into standing instead of going into a slide
        if (vault.climb()) {
            weight *= 1.0F - over;
        }

        float low = Mth.clamp((edgeY - 8.0F) / 16.0F, 0.0F, 1.0F);
        float hips = Mth.lerp(weight, 12.0F, 12.0F + 3.0F * low);
        crouchAt(hips, (0.4F + 0.9F * low) * weight);
        tuckLeg(rightLeg, hips, 0.0F, Mth.lerp(weight, rightLeg.xRot, -1.4F));
        tuckLeg(leftLeg, hips, 0.0F, Mth.lerp(weight, leftLeg.xRot, -0.8F));

        boolean ownSlide = SlideAnimation.isSliding(player) && net.foxxboyy.movementmechanics.FbaniPlayback
                .hasChosen(player, net.foxxboyy.movementmechanics.FbaniAction.SLIDE);
        if (over > 0.001F && !ownSlide && !vault.climb()) {
            Quaternionf look = look(headYaw, headPitch);
            play(BuiltInAnimations.SLIDE, age / 20.0F, over, false, look);
        }

        for (ModelPart arm : new ModelPart[]{rightArm, leftArm}) {
            float down = edgeY - arm.y;
            float back = edgeZ - arm.z;
            float length = Math.max(0.01F, Mth.sqrt(down * down + back * back));

            float hold = weight * Mth.clamp(1.0F - (length - 13.0F) / 5.0F, 0.0F, 1.0F);
            float angle = (float) Math.atan2(back, down);
            float turn = Mth.wrapDegrees((angle - arm.xRot) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
            arm.xRot += turn * hold;
            arm.yRot *= 1.0F - hold;
            arm.zRot *= 1.0F - hold;

            float stretch = Mth.clamp(length - 10.0F, -1.5F, 2.0F) * hold;
            arm.y += down / length * stretch;
            arm.z += back / length * stretch;
        }
        hat.copyFrom(head);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void detachLimbs(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || SlideAnimation.isFlopping(player)) {
            return;
        }
        Map<LimbAnimations.Limb, LimbAnimations.Animation> animations = LimbAnimations.active(player);
        if (animations.isEmpty()) {
            return;
        }
        animations.forEach((limb, animation) -> {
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
        return limb == LimbAnimations.Limb.HEAD ? head
                : limb == LimbAnimations.Limb.RIGHT_ARM ? rightArm
                : limb == LimbAnimations.Limb.LEFT_ARM ? leftArm
                : limb == LimbAnimations.Limb.RIGHT_LEG ? rightLeg
                : leftLeg;
    }

    @Unique
    private void shift(ModelPart part, LimbAnimations.Offset offset, float weight) {
        limbsMoved = true;
        part.x -= offset.right() * weight;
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
            float pitch = -(float) Math.acos(Mth.clamp((float) dir.y, -1.0F, 1.0F));
            part.xRot = Mth.lerp(amount, part.xRot, pitch);
            part.yRot = Mth.lerp(amount, part.yRot, (float) Mth.atan2(-dir.x, -dir.z));
            part.zRot = Mth.lerp(amount, part.zRot, 0.0F);
        }

        double stretch = Mth.clamp(distance * 16.0 - 10.0, 0.0, animation.maxStretch() * 16.0) * amount;
        part.x += (float) (dir.x * stretch);
        part.y += (float) (dir.y * stretch);
        part.z += (float) (dir.z * stretch);
    }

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

    @Unique
    private void backPose(Player player, float limbSwing, float limbSwingAmount) {
        float back = SlideAnimation.backBlend(player) * Math.min(1.0F, limbSwingAmount * 1.5F);
        if (back <= 0.001F) {
            return;
        }
        float stride = Mth.cos(limbSwing * 0.6662F);

        pose(rightLeg, back, 0.15F + stride * 0.7F, 0.0F, 0.03F);
        pose(leftLeg, back, 0.15F - stride * 0.7F, 0.0F, -0.03F);

        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, back, -0.3F - stride * 0.35F, 0.0F, 0.3F);
            pose(leftArm, back, -0.3F + stride * 0.35F, 0.0F, -0.3F);
        }
    }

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

    @Unique
    private void jumpPose(Player player) {
        float jump = SlideAnimation.jumpBlend(player);
        if (jump <= 0.001F) {
            return;
        }
        pose(rightLeg, jump, -0.8F, 0.0F, 0.05F);
        pose(leftLeg, jump, 0.45F, 0.0F, -0.05F);

        if (!player.isUsingItem() && !player.swinging) {
            pose(rightArm, jump, 0.4F, 0.0F, 0.25F);
            pose(leftArm, jump, -1.8F, 0.0F, -0.2F);
        }
    }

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

    @Unique
    private void flopPose(Player player) {
        if (!SlideAnimation.isFlopping(player)) {
            return;
        }
        float limp = SlideAnimation.flopLimp(player);

        float kick = SlideAnimation.flopBounce(player) * 0.35F * SlideAnimation.flopDirection(player);
        pose(rightArm, limp, kick, 0.0F, 2.3F);
        pose(leftArm, limp, kick * 0.6F, 0.0F, -1.1F);
        pose(rightLeg, limp, kick * 0.5F, 0.0F, 0.35F);
        pose(leftLeg, limp, kick, 0.0F, -0.15F);
        head.xRot = Mth.lerp(limp, head.xRot, 0.0F);
        head.yRot = Mth.lerp(limp, head.yRot, 1.2F);
        hat.copyFrom(head);
    }

    @Unique
    private void swingPose(Player player, ModelPart mainArm, ModelPart offArm, float mirror, float age) {
        float swing = SlideAnimation.swingBlend(player);
        if (swing <= 0.0F) {
            return;
        }
        float forward = SlideAnimation.swayForward(player);
        float right = SlideAnimation.swayRight(player);

        float back = Mth.clamp(forward * 1.4F, -1.1F, 1.1F);
        float side = Mth.clamp(-right * 1.0F, -0.5F, 0.5F);
        float kick = Mth.sin(age * 0.3F) * 0.06F;

        float outward = -0.7F * mirror + side * 1.2F;
        outward = mirror > 0 ? Math.min(outward, -0.15F) : Math.max(outward, 0.15F);
        pose(offArm, swing, back * 1.1F + 0.15F - kick, 0.0F, outward);

        float rightZ = side > 0 ? side : side * 0.5F;
        float leftZ = side < 0 ? side : side * 0.5F;
        pose(rightLeg, swing, back + 0.08F + kick, 0.0F, rightZ + 0.06F);
        pose(leftLeg, swing, back - 0.08F - kick, 0.0F, leftZ - 0.06F);
    }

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

    @Unique
    private void aimAtRope(Player player, ModelPart arm, float age) {
        float partial = age - player.tickCount;
        Vec3 end = GrappleClient.ropeEnd(player, partial);
        if (end == null) {
            return;
        }
        Vec3 dir = end.subtract(GrappleClient.shoulder(player, partial)).normalize();
        pointArm(player, arm, dir, partial,
                SlideAnimation.bodyPitch(player) + GrappleClient.glideTilt(player, partial), true);
    }

    /** Points an arm along a world direction, allowing for the body's turn and tilt. */
    @Unique
    private static void pointArm(Player player, ModelPart arm, Vec3 dir, float partial, float body,
                                 boolean frontOnly) {
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;

        float x = (float) (dir.x * Mth.cos(yaw) + dir.z * Mth.sin(yaw));
        float y = (float) -dir.y;
        float z = (float) (dir.x * Mth.sin(yaw) - dir.z * Mth.cos(yaw));

        float forward = -z;
        float up = -y;
        z = -(forward * Mth.cos(body) - up * Mth.sin(body));
        y = -(forward * Mth.sin(body) + up * Mth.cos(body));
        if (frontOnly) {
            z = Math.min(z, 0.0F);
        }

        float pitch = -(float) Math.acos(Mth.clamp(y, -1.0F, 1.0F));
        float turn = (float) Mth.atan2(-x, -z);
        arm.xRot = pitch;
        arm.yRot = turn;
        arm.zRot = 0.0F;
    }

    @Unique
    private void slashPose(Player player, ModelPart mainArm, ModelPart offArm, float mirror, float age) {
        float t = player.getAttackAnim(age - player.tickCount);
        if (t <= 0.0F) {
            return;
        }
        float weight = Math.min(1.0F, Math.min(t * 6.0F, (1.0F - t) * 4.0F));
        float cut = Mth.clamp((t - 0.2F) / 0.5F, 0.0F, 1.0F);
        cut = cut * cut * (3.0F - 2.0F * cut);

        if (SlideAnimation.isSliding(player)) {
            pose(mainArm, weight, -1.3F, Mth.lerp(cut, 1.5F, -1.1F) * mirror, 0.2F * mirror);
        } else {
            pose(mainArm, weight, Mth.lerp(cut, -2.9F, -0.3F),
                    Mth.lerp(cut, 0.6F, -0.7F) * mirror, Mth.lerp(cut, 0.4F, -0.2F) * mirror);
            pose(offArm, weight, 0.5F * cut, 0.0F, -0.5F * mirror);
        }
    }

    @Unique
    private void runPose(Player player, float limbSwing, float limbSwingAmount) {
        float run = SlideAnimation.runBlend(player) * Math.min(1.0F, limbSwingAmount * 1.5F);
        if (run <= 0.0F) {
            return;
        }
        float stride = Mth.sin(limbSwing * 0.6662F);

        pose(rightLeg, run, stride * 1.25F, 0.0F, 0.0F);
        pose(leftLeg, run, -stride * 1.25F, 0.0F, 0.0F);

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
        // Strides keep pace with the speed along the wall, as the run does on the ground
        double pace = net.foxxboyy.movementmechanics.FbaniPlayback.groundTicks(player, age, true);
        float stride = net.foxxboyy.movementmechanics.SlideClient.isGrabbing(player)
                ? 0.0F : (float) Math.sin(pace * 0.9);
        boolean wallOnRight = SlideAnimation.wallSide(player) > 0;

        pose(rightLeg, wall, stride * 1.1F, 0.0F, wallOnRight ? 0.2F : 0.0F);
        pose(leftLeg, wall, -stride * 1.1F, 0.0F, wallOnRight ? 0.0F : -0.2F);

        if (wallOnRight) {
            pose(rightArm, wall, -0.3F + stride * 0.15F, 0.0F, 1.4F);
            pose(leftArm, wall, stride * 0.9F, 0.0F, -0.25F);
        } else {
            pose(leftArm, wall, -0.3F - stride * 0.15F, 0.0F, -1.4F);
            pose(rightArm, wall, -stride * 0.9F, 0.0F, 0.25F);
        }
    }

    @Unique
    private static void pose(ModelPart part, float blend, float x, float y, float z) {
        part.xRot = Mth.lerp(blend, part.xRot, x);
        part.yRot = Mth.lerp(blend, part.yRot, y);
        part.zRot = Mth.lerp(blend, part.zRot, z);
    }

    @Unique
    private static final float FADE_TICKS = 4.0F;

    @Unique
    private final Map<Player, float[][]> lastPose = new WeakHashMap<>();
    @Unique
    private final Map<Player, float[][]> fadeFrom = new WeakHashMap<>();

    @Unique
    private final Map<Player, float[]> fadeInfo = new WeakHashMap<>();

    @Unique
    private final Quaternionf scratch = new Quaternionf();
    @Unique
    private ModelPart[] fadedParts;

    @Unique
    private ModelPart[] fadedParts() {
        if (fadedParts == null) {
            fadedParts = new ModelPart[]{head, body, rightArm, leftArm, rightLeg, leftLeg};
        }
        return fadedParts;
    }

    // Declared before the crossfade, so starting and ending an emote eases the shift too
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void groundEmote(LivingEntity entity, float limbSwing, float limbSwingAmount,
                             float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F
                || net.foxxboyy.movementmechanics.EmotePacket.playing(player.getUUID()) == null) {
            return;
        }
        // Lowest corner of the torso's bottom face. Y points down, and the ground is at 24
        Quaternionf turn = new Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot);
        float lowest = -Float.MAX_VALUE;
        for (float x : new float[]{-4.0F, 4.0F}) {
            for (float z : new float[]{-2.0F, 2.0F}) {
                lowest = Math.max(lowest, body.y + turn.transform(new Vector3f(x, 12.0F, z)).y);
            }
        }
        // A leg that is close to straight down means standing, so leave the pose where it is.
        // 1 is straight down, 0 is flat. Fades out between 45 and 30 degrees to avoid popping
        float straight = -1.0F;
        for (ModelPart leg : new ModelPart[]{rightLeg, leftLeg}) {
            Quaternionf angle = new Quaternionf().rotationZYX(leg.zRot, leg.yRot, leg.xRot);
            straight = Math.max(straight, angle.transform(new Vector3f(0.0F, 1.0F, 0.0F)).y);
        }
        float weight = 1.0F - Mth.clamp((straight - 0.707F) / (0.866F - 0.707F), 0.0F, 1.0F);
        float shift = (24.0F - lowest) * weight;
        for (ModelPart part : fadedParts()) {
            part.y += shift;
        }
        hat.copyFrom(head);
        limbsMoved = true;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void crossfade(LivingEntity entity, float limbSwing, float limbSwingAmount,
                           float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player) || age == 0.0F) {
            return;
        }
        int state = poseState(player, limbSwingAmount);
        float[] info = fadeInfo.get(player);
        if (info == null || age - info[2] > 5.0F || age < info[2]) {
            info = new float[]{state, -FADE_TICKS, age};
            fadeInfo.put(player, info);
            fadeFrom.remove(player);
        } else if (info[0] != state) {
            info[0] = state;
            info[1] = age;
            float[][] last = lastPose.get(player);
            if (last != null) {
                float[][] copy = new float[last.length][];
                for (int i = 0; i < last.length; i++) {
                    copy[i] = java.util.Arrays.copyOf(last[i], last[i].length);
                }
                fadeFrom.put(player, copy);
            }
        }
        info[2] = age;

        ModelPart[] parts = fadedParts();
        float[][] from = fadeFrom.get(player);
        float t = (age - info[1]) / FADE_TICKS;
        if (from != null && t >= 1.0F) {
            fadeFrom.remove(player);
        } else if (from != null) {
            t = Mth.clamp(t, 0.0F, 1.0F);
            t = t * t * (3.0F - 2.0F * t);
            for (int i = 0; i < parts.length; i++) {
                ModelPart part = parts[i];
                float[] old = from[i];
                part.x = Mth.lerp(t, old[0], part.x);
                part.y = Mth.lerp(t, old[1], part.y);
                part.z = Mth.lerp(t, old[2], part.z);
                Vector3f angles = Angles.zyx(partTurn.set(old[3], old[4], old[5], old[6])
                        .slerp(scratch.rotationZYX(part.zRot, part.yRot, part.xRot), t), clipAngles);
                part.xRot = angles.x;
                part.yRot = angles.y;
                part.zRot = angles.z;
            }
            net.foxxboyy.movementmechanics.FbaniTool.fade(player, from[parts.length], t);
            limbsMoved = true;
            hat.copyFrom(head);
        }

        float[][] now = lastPose.computeIfAbsent(player, p -> new float[7][14]);
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            scratch.rotationZYX(part.zRot, part.yRot, part.xRot);
            float[] out = now[i];
            out[0] = part.x;
            out[1] = part.y;
            out[2] = part.z;
            out[3] = scratch.x;
            out[4] = scratch.y;
            out[5] = scratch.z;
            out[6] = scratch.w;
        }
        net.foxxboyy.movementmechanics.FbaniTool.save(player, now[parts.length]);
    }

    @Unique
    private static int poseState(Player player, float limbSwingAmount) {
        CoverPacket cover = CoverPacket.of(player);
        int state = 0;
        state |= player.isSprinting() ? 1 << 0 : 0;
        // Firing and aiming don't change a gun holder's pose, so they mustn't start a fade
        boolean gun = GunCompat.holdingGun(player);
        state |= !gun && player.swinging ? 1 << 1 : 0;
        state |= !gun && player.isUsingItem() ? 1 << 2 : 0;
        state |= player.onGround() ? 1 << 3 : 0;
        state |= player.isPassenger() ? 1 << 4 : 0;
        state |= player.isInWater() ? 1 << 5 : 0;
        state |= player.isFallFlying() ? 1 << 6 : 0;
        state |= SlideAnimation.isSliding(player) ? 1 << 7 : 0;
        state |= SlideAnimation.isFlopping(player) ? 1 << 8 : 0;
        state |= SlideAnimation.wallBlend(player) > 0.0F ? 1 << 9 : 0;
        state |= SlideAnimation.holdingKatana(player) ? 1 << 10 : 0;
        state |= SlideAnimation.backBlend(player) > 0.5F ? 1 << 11 : 0;
        state |= SlideAnimation.proneBlend(player) > 0.0F ? 1 << 12 : 0;
        state |= GrappleClient.ropeEnd(player, 1.0F) != null ? 1 << 13 : 0;
        state |= limbSwingAmount > 0.05F ? 1 << 14 : 0;
        state |= cover != null && cover.kind() == CoverPacket.LOW ? 1 << 15 : 0;
        state |= cover != null && cover.kind() == CoverPacket.TALL ? 1 << 16 : 0;
        state |= cover != null && cover.peeking() ? 1 << 17 : 0;
        state |= net.foxxboyy.movementmechanics.MovementPackets.VaultPacket.of(player) != null ? 1 << 18 : 0;

        // So starting and cancelling an emote fade like any other change of pose
        state |= net.foxxboyy.movementmechanics.EmotePacket.playing(player.getUUID()) != null ? 1 << 30 : 0;
        return state;
    }

    // Declared last, so it runs after every pose above
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void restoreGunPose(LivingEntity entity, float limbSwing, float limbSwingAmount,
                                float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!gunPosed || !(entity instanceof Player player)) {
            return;
        }
        float weight = GunCompat.gunArms(player);
        float partial = age - player.tickCount;
        boolean roped = GrappleClient.ropeEnd(player, partial) != null;
        float tilt = SlideAnimation.modelPitch(player);
        boolean rightHanded = player.getMainArm() == HumanoidArm.RIGHT;
        if (roped || Math.abs(tilt) > 0.001F) {
            aimGun(player, rightHanded, partial, tilt);
        }
        // On a rope the free hand stays on it, so only the gun hand goes back to the gun
        if (!roped || rightHanded) {
            holdArm(rightArm, 0, weight);
        }
        if (!roped || !rightHanded) {
            holdArm(leftArm, 3, weight);
        }
    }

    /** Turns the kept gun pose to where the player looks. The other arm moves by the same amount. */
    @Unique
    private void aimGun(Player player, boolean rightHanded, float partial, float tilt) {
        ModelPart arm = rightHanded ? rightArm : leftArm;
        int main = rightHanded ? 0 : 3;
        int off = rightHanded ? 3 : 0;
        float xRot = arm.xRot;
        float yRot = arm.yRot;
        float zRot = arm.zRot;
        pointArm(player, arm, player.getViewVector(partial), partial, tilt, false);
        float dx = arm.xRot - gunPose[main];
        float dy = Mth.wrapDegrees((arm.yRot - gunPose[main + 1]) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        gunPose[main] = arm.xRot;
        gunPose[main + 1] = arm.yRot;
        gunPose[main + 2] = 0.0F;
        gunPose[off] += dx;
        gunPose[off + 1] += dy;
        arm.xRot = xRot;
        arm.yRot = yRot;
        arm.zRot = zRot;
    }

    @Unique
    private void holdArm(ModelPart arm, int from, float weight) {
        arm.xRot = Mth.rotLerp(weight, arm.xRot * Mth.RAD_TO_DEG, gunPose[from] * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        arm.yRot = Mth.rotLerp(weight, arm.yRot * Mth.RAD_TO_DEG, gunPose[from + 1] * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        arm.zRot = Mth.rotLerp(weight, arm.zRot * Mth.RAD_TO_DEG, gunPose[from + 2] * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
    }
}
