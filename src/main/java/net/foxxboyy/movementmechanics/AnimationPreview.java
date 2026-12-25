package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.LivingEntity;

/** A small player in your own skin playing an animation, drawn in a menu. */
final class AnimationPreview {
    private final float[] pose = new float[FbaniAnimation.POSE_SIZE];
    private final float[] under = new float[FbaniAnimation.POSE_SIZE];
    private final PlayerModel<LivingEntity> model;
    private final ModelPart[] parts;
    private final RenderType skin;

    AnimationPreview() {
        Minecraft mc = Minecraft.getInstance();
        PlayerSkin playerSkin = mc.getSkinManager().getInsecureSkin(mc.getGameProfile());
        boolean slim = playerSkin.model() == PlayerSkin.Model.SLIM;
        model = new PlayerModel<>(mc.getEntityModels()
                .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.young = false;
        skin = RenderType.entityTranslucent(playerSkin.texture());
        parts = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm,
                model.rightLeg, model.leftLeg};
    }

    private static void sample(FbaniAnimation animation, float[] out) {
        animation.sample(animation.lastTick() == 0 ? 0.0F
                : animation.looped(net.minecraft.Util.getMillis() / 50.0F * animation.speed), out);
    }

    /**
     * Draws the player centred on x, y, about twice scale tall. A null animation stands still.
     * The base, if any, gives the body to an animation that doesn't move it.
     */
    void draw(GuiGraphics graphics, FbaniAnimation animation, FbaniAnimation base, int x, int y, float scale) {
        java.util.Arrays.fill(pose, 0.0F);
        if (animation != null) {
            sample(animation, pose);
            if (base != null && (animation.movedParts() & 1 << 1) == 0) {
                sample(base, under);
                System.arraycopy(under, FbaniAnimation.CHANNELS, pose,
                        FbaniAnimation.CHANNELS, FbaniAnimation.CHANNELS);
            }
        }
        applyPose();

        graphics.flush();
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(x, y, 100.0F);
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.XP.rotationDegrees(10.0F));
        stack.mulPose(Axis.YP.rotationDegrees(25.0F));
        stack.translate(0.0F, -0.5F, 0.0F);
        Lighting.setupForEntityInInventory();
        model.renderToBuffer(stack, graphics.bufferSource().getBuffer(skin), 0xF000F0, OverlayTexture.NO_OVERLAY);
        graphics.flush();
        Lighting.setupFor3DItems();
        stack.popPose();
    }

    /** Like draw, at a given tick, turned by yaw and tipped by roll (clockwise) around the middle. */
    void drawMoving(GuiGraphics graphics, FbaniAnimation animation, float ticks, float x, float y,
                    float scale, float yaw, float roll) {
        java.util.Arrays.fill(pose, 0.0F);
        animation.sample(animation.lastTick() == 0 ? 0.0F : animation.looped(ticks), pose);
        applyPose();
        graphics.flush();
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(x, y, 100.0F);
        stack.mulPose(Axis.ZP.rotationDegrees(roll));
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.translate(0.0F, -0.5F, 0.0F);
        Lighting.setupForEntityInInventory();
        model.renderToBuffer(stack, graphics.bufferSource().getBuffer(skin), 0xF000F0, OverlayTexture.NO_OVERLAY);
        graphics.flush();
        Lighting.setupFor3DItems();
        stack.popPose();
    }

    private void applyPose() {
        for (int i = 0; i < parts.length; i++) {
            FbaniRig.place(parts[i], i, pose, 0.0F, 0.0F);
            parts[i].x = FbaniRig.POSITION.x;
            parts[i].y = FbaniRig.POSITION.y;
            parts[i].z = FbaniRig.POSITION.z;
            parts[i].xRot = FbaniRig.ANGLES.x;
            parts[i].yRot = FbaniRig.ANGLES.y;
            parts[i].zRot = FbaniRig.ANGLES.z;
        }
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }
}
