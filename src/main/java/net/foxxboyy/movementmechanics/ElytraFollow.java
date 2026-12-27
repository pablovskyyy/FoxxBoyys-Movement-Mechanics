package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.resources.PlayerSkin;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.lang.reflect.Field;
import java.util.List;

/** Swaps the players' cape and elytra layers for ones that move with the animated body. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ElytraFollow {
    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        try {
            Field field = LivingEntityRenderer.class.getDeclaredField("layers");
            field.setAccessible(true);

            for (PlayerSkin.Model skin : event.getSkins()) {
                if (!(event.getSkin(skin) instanceof LivingEntityRenderer<?, ?> renderer)) {
                    continue;
                }
                List<Object> layers = (List<Object>) field.get(renderer);
                for (int i = 0; i < layers.size(); i++) {
                    if (layers.get(i).getClass() == CapeLayer.class) {
                        layers.set(i, new Cape(
                                (RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) renderer));
                    } else if (layers.get(i).getClass() == ElytraLayer.class) {
                        layers.set(i, new Layer(
                                (RenderLayerParent<AbstractClientPlayer, HumanoidModel<AbstractClientPlayer>>) renderer,
                                event.getEntityModels()));
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not replace the elytra layer", e);
        }
    }

    /** The cape, hung from wherever the animated body is. */
    private static class Cape extends CapeLayer {
        Cape(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack stack, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                           float limbSwing, float limbSwingAmount, float partialTick, float age,
                           float headYaw, float headPitch) {
            ModelPart body = getParentModel().body;
            float xRot = body.xRot;
            float y = body.y;
            // The cape already handles the vanilla crouch itself
            if (getParentModel().crouching) {
                body.xRot -= 0.5F;
                body.y -= 3.2F;
            }
            stack.pushPose();
            body.translateAndRotate(stack);
            body.xRot = xRot;
            body.y = y;
            super.render(stack, buffer, light, player, limbSwing, limbSwingAmount, partialTick, age, headYaw, headPitch);
            stack.popPose();
        }
    }

    private static class Layer extends ElytraLayer<AbstractClientPlayer, HumanoidModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, HumanoidModel<AbstractClientPlayer>> parent, EntityModelSet models) {
            super(parent, models);
        }

        @Override
        public void render(PoseStack stack, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                           float limbSwing, float limbSwingAmount, float partialTick, float age,
                           float headYaw, float headPitch) {
            HumanoidModel<AbstractClientPlayer> model = getParentModel();
            ModelPart body = model.body;
            float xRot = body.xRot;
            float y = body.y;
            // The elytra model already handles the vanilla crouch itself
            if (model.crouching) {
                body.xRot -= 0.5F;
                body.y -= 3.2F;
            }
            stack.pushPose();
            body.translateAndRotate(stack);
            body.xRot = xRot;
            body.y = y;
            super.render(stack, buffer, light, player, limbSwing, limbSwingAmount, partialTick, age, headYaw, headPitch);
            stack.popPose();
        }
    }
}
