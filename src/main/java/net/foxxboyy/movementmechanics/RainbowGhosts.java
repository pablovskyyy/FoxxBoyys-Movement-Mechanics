package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Frozen rainbow copies left behind by fast rainbow players, one per block. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class RainbowGhosts {
    private static final double TOLERANCE = 0.95; // other players' speed arrives a bit uneven
    private static final long LIFE = 1500;

    private record Ghost(Vec3 at, Matrix4f turn, PartPose[] pose, ResourceLocation skin, boolean slim,
                         float hue, long born) {}

    private static final List<Ghost> GHOSTS = new ArrayList<>();
    private static final Map<AbstractClientPlayer, Vec3> LAST = new WeakHashMap<>();
    private static PlayerModel<AbstractClientPlayer> wide, slim;
    private static float hue;

    private RainbowGhosts() {}

    private static ModelPart[] parts(PlayerModel<?> m) {
        return new ModelPart[]{m.head, m.hat, m.body, m.jacket, m.leftArm, m.leftSleeve,
                m.rightArm, m.rightSleeve, m.leftLeg, m.leftPants, m.rightLeg, m.rightPants};
    }

    /** Runs with the body already posed and turned, so it can be copied exactly. */
    private static final class Capture extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Capture(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                           float swing, float swingAmount, float partial, float age, float yaw, float pitch) {
            double dx = player.getX() - player.xo;
            double dz = player.getZ() - player.zo;
            double min;
            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                min = Config.groundLimit() * TOLERANCE;
            }
            if (dx * dx + dz * dz < min * min || !RainbowEffects.visible(player)) {
                return;
            }
            Vec3 pos = player.getPosition(partial);
            Vec3 last = LAST.get(player);
            if (last != null && last.distanceToSqr(pos) < 1.0) {
                return;
            }
            Matrix4f matrix = new Matrix4f(pose.last().pose());
            Vec3 at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()
                    .add(matrix.m30(), matrix.m31(), matrix.m32());
            if (at.distanceToSqr(pos) > 16.0) {
                return; // a preview in a menu, not the world
            }
            LAST.put(player, pos);
            ModelPart[] parts = parts(getParentModel());
            PartPose[] frozen = new PartPose[parts.length];
            for (int i = 0; i < parts.length; i++) {
                frozen[i] = parts[i].storePose();
            }
            PlayerSkin skin = player.getSkin();
            hue += 0.08F;
            GHOSTS.add(new Ghost(at, matrix.setTranslation(0, 0, 0), frozen, skin.texture(),
                    skin.model() == PlayerSkin.Model.SLIM, hue, Util.getMillis()));
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void addLayers(EntityRenderersEvent.AddLayers event) {
            for (PlayerSkin.Model model : event.getSkins()) {
                PlayerRenderer renderer = event.getSkin(model);
                if (renderer != null) {
                    renderer.addLayer(new Capture(renderer));
                }
            }
            wide = new PlayerModel<>(event.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
            slim = new PlayerModel<>(event.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            wide.young = false;
            slim.young = false;
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        long now = Util.getMillis();
        GHOSTS.removeIf(g -> now - g.born >= LIFE);
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        for (Ghost ghost : GHOSTS) {
            PlayerModel<AbstractClientPlayer> model = ghost.slim ? slim : wide;
            ModelPart[] parts = parts(model);
            for (int i = 0; i < parts.length; i++) {
                parts[i].loadPose(ghost.pose[i]);
            }
            Vec3 offset = ghost.at.subtract(camera);
            PoseStack pose = new PoseStack();
            pose.mulPose(new Matrix4f().translation((float) offset.x, (float) offset.y, (float) offset.z)
                    .mul(ghost.turn));
            int alpha = (int) (150 * (1.0F - (now - ghost.born) / (float) LIFE));
            RenderType type = RenderType.entityTranslucentEmissive(ghost.skin);
            VertexConsumer consumer = buffers.getBuffer(type);
            model.renderToBuffer(pose, consumer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    alpha << 24 | Rainbow.hue(ghost.hue));
            buffers.endBatch(type);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        GHOSTS.clear();
        LAST.clear();
    }
}
