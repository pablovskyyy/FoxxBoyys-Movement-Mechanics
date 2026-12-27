package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;

/** A ring with one section per emote, and a plus section while there is room. */
final class EmoteWheelScreen extends Screen {
    private static final float GAP = 5.0F;
    private static final float TURN = (float) (Math.PI * 2);
    private static final int X_SIZE = 11;
    private static final float SPIN_MS = 220.0F, FADE_MS = 160.0F;

    /** Set once, so coming back from the library doesn't replay the opening. */
    private final long opened = net.minecraft.Util.getMillis();

    private final float[] pose = new float[FbaniAnimation.POSE_SIZE];
    private PlayerModel<LivingEntity> model;
    private ModelPart[] parts;
    private RenderType skin;
    private PlayerSkin shownSkin;
    private int hovered = -1;
    /** When closing began, or -1 while open. */
    private long closing = -1L;
    private String error = "";

    EmoteWheelScreen() {
        super(Component.literal("Emotes"));
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        refreshSkin();
    }

    /** Starts the fade out. The screen goes once it has finished. */
    @Override
    public void onClose() {
        if (closing < 0L) {
            closing = net.minecraft.Util.getMillis();
        }
    }

    @Override
    public void tick() {
        if (closing >= 0L && net.minecraft.Util.getMillis() - closing >= FADE_MS) {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No blur or darkening: only the ring goes over the game. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    private int sections() {
        return Math.min(Emotes.MAX, Emotes.SLOTS.size() + 1);
    }

    private float outer() {
        return Math.min(width, height) / 2.0F - 10.0F;
    }

    private float inner() {
        return outer() * 0.35F;
    }

    private float previewScale() {
        return outer() * (sections() <= 6 ? 0.17F : 0.11F);
    }

    /** How far the opening spin has got, from 0 to 1, slowing as it lands. */
    private float spin() {
        float left = 1.0F - Math.min(1.0F, (net.minecraft.Util.getMillis() - opened) / SPIN_MS);
        return 1.0F - left * left * left;
    }

    /** The angle of a section's middle, clockwise from the top. All of them start there. */
    private float angle(int i) {
        return TURN * i / sections() * spin();
    }

    /** The middle of a section. Section 0 is at the top, the rest follow clockwise. */
    private float centreX(int i) {
        return width / 2.0F + (float) Math.sin(angle(i)) * (outer() + inner()) / 2.0F;
    }

    private float centreY(int i) {
        return height / 2.0F - (float) Math.cos(angle(i)) * (outer() + inner()) / 2.0F;
    }

    private int sectionAt(double x, double y) {
        double dx = x - width / 2.0, dy = y - height / 2.0;
        double far = Math.sqrt(dx * dx + dy * dy);
        if (far < inner() || far > outer()) {
            return -1;
        }
        int count = sections();
        double span = TURN / count;
        double angle = (Math.atan2(dx, -dy) + span / 2 + TURN) % TURN;
        double within = angle % span;
        if (count > 1 && far * Math.sin(Math.min(within, span - within)) < GAP / 2) {
            return -1;
        }
        return Math.min(count - 1, (int) (angle / span));
    }

    private int xLeft(int i) {
        return Math.round(centreX(i)) - X_SIZE / 2;
    }

    private int xTop(int i) {
        return Math.round(centreY(i) - previewScale()) - X_SIZE;
    }

    private boolean onX(int i, double x, double y) {
        return i >= 0 && i < Emotes.SLOTS.size() && x >= xLeft(i) && x < xLeft(i) + X_SIZE
                && y >= xTop(i) && y < xTop(i) + X_SIZE;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Nothing can be pointed at until the sections have landed. After that, stay on a section
        // while over its X, even where the X pokes over the edge
        if (spin() < 1.0F || closing >= 0L) {
            hovered = -1;
        } else if (!onX(hovered, mouseX, mouseY)) {
            hovered = sectionAt(mouseX, mouseY);
        }
        graphics.flush();
        float fade = Math.min(1.0F, (net.minecraft.Util.getMillis() - opened) / FADE_MS);
        if (closing >= 0L) {
            fade *= Math.max(0.0F, 1.0F - (net.minecraft.Util.getMillis() - closing) / FADE_MS);
        }
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, fade);
        int count = sections();
        for (int i = 0; i < count; i++) {
            section(graphics, i, i == hovered ? 0xC0303030 : 0x90000000);
        }
        graphics.flush();

        for (int i = 0; i < count; i++) {
            int x = Math.round(centreX(i)), y = Math.round(centreY(i));
            if (i >= Emotes.SLOTS.size()) {
                graphics.fill(x - 9, y - 1, x + 9, y + 1, 0xFFFFFFFF);
                graphics.fill(x - 1, y - 9, x + 1, y - 1, 0xFFFFFFFF);
                graphics.fill(x - 1, y + 1, x + 1, y + 9, 0xFFFFFFFF);
            } else if (Emotes.SLOTS.get(i).animation() == null) {
                graphics.drawCenteredString(font, "?", x, y - 4, 0xFF5555);
            } else {
                preview(graphics, Emotes.SLOTS.get(i).animation(), x, y);
            }
        }

        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(0.0F, 0.0F, 2500.0F);
        if (hovered >= 0 && hovered < Emotes.SLOTS.size()) {
            int left = xLeft(hovered), top = xTop(hovered);
            graphics.fill(left, top, left + X_SIZE, top + X_SIZE,
                    onX(hovered, mouseX, mouseY) ? 0xFFFF4444 : 0xFFAA2222);
            graphics.drawCenteredString(font, "x", left + X_SIZE / 2 + 1, top + 1, 0xFFFFFF);
            graphics.drawCenteredString(font, FbaniChoices.label(Emotes.SLOTS.get(hovered).choice()),
                    width / 2, height / 2 - 4, 0xFFFFFF);
        } else if (hovered >= 0) {
            graphics.drawCenteredString(font, "Add emote", width / 2, height / 2 - 4, 0xFFFFFF);
        }
        graphics.drawCenteredString(font, error, width / 2, height / 2 + 8, 0xFF5555);
        stack.popPose();
        graphics.flush();
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void section(GuiGraphics graphics, int i, int color) {
        int count = sections();
        float span = TURN / count;
        float from = angle(i) - span / 2, to = angle(i) + span / 2;
        // While they are still stacked, draw only what sticks out past the one before,
        // or the see-through black would pile up
        if (i > 0) {
            from = Math.max(from, angle(i - 1) + span / 2);
        }
        // Each edge is pulled in by the same distance, not angle, so the gaps have parallel sides
        float inGap = count > 1 ? (float) Math.asin(GAP / 2 / inner()) : 0.0F;
        float outGap = count > 1 ? (float) Math.asin(GAP / 2 / outer()) : 0.0F;
        if (to - from <= 2 * inGap) {
            return;
        }
        int steps = Math.max(4, 96 / count);
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        Matrix4f matrix = graphics.pose().last().pose();
        for (int step = 0; step < steps; step++) {
            float a = step / (float) steps, b = (step + 1) / (float) steps;
            point(buffer, matrix, outer(), from + outGap + (to - from - 2 * outGap) * a, color);
            point(buffer, matrix, inner(), from + inGap + (to - from - 2 * inGap) * a, color);
            point(buffer, matrix, inner(), from + inGap + (to - from - 2 * inGap) * b, color);
            point(buffer, matrix, outer(), from + outGap + (to - from - 2 * outGap) * b, color);
        }
    }

    private void point(VertexConsumer buffer, Matrix4f matrix, float far, float angle, int color) {
        buffer.addVertex(matrix, width / 2.0F + (float) Math.sin(angle) * far,
                height / 2.0F - (float) Math.cos(angle) * far, 0.0F).setColor(color);
    }

    private void preview(GuiGraphics graphics, FbaniAnimation animation, int x, int y) {
        int length = animation.lastTick();
        animation.sample(length == 0 ? 0.0F : animation.looped(net.minecraft.Util.getMillis() / 50.0F * animation.speed),
                pose);
        refreshSkin();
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

        // Small while they are bunched up, full size as they land
        float scale = previewScale() * Math.max(0.05F, spin());
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(x, y, 1000.0F);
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

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0 || spin() < 1.0F || closing >= 0L) {
            return false;
        }
        if (onX(hovered, x, y)) {
            String failed = Emotes.remove(hovered);
            error = failed == null ? "" : failed;
            hovered = -1;
            return true;
        }
        int section = sectionAt(x, y);
        if (section < 0) {
            return false;
        }
        if (section >= Emotes.SLOTS.size()) {
            FbaniScreens.Picker picker = new FbaniScreens.Picker(this, "Add emote", false,
                    file -> added(file.getFileName().toString()),
                    (file, imported) -> added(FbaniChoices.reference(file, imported)));
            picker.taken = Emotes::has;
            minecraft.setScreen(picker);
        } else if (Emotes.SLOTS.get(section).animation() != null) {
            onClose();
            Emotes.play(Emotes.SLOTS.get(section).animation());
        }
        return true;
    }

    private void added(String choice) {
        String failed = Emotes.add(choice);
        error = failed == null ? "" : failed;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (Keys.EMOTE.matches(key, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }
    /** Your skin can finish downloading after this is made, so look again before every draw. */
    private void refreshSkin() {
        Minecraft mc = Minecraft.getInstance();
        PlayerSkin playerSkin = mc.getSkinManager().getInsecureSkin(mc.getGameProfile());
        if (playerSkin.equals(shownSkin)) {
            return;
        }
        shownSkin = playerSkin;
        boolean slim = playerSkin.model() == PlayerSkin.Model.SLIM;
        model = new PlayerModel<>(mc.getEntityModels()
                .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.young = false;
        skin = RenderType.entityTranslucent(playerSkin.texture());
        parts = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm,
                model.rightLeg, model.leftLeg};
    }

}
