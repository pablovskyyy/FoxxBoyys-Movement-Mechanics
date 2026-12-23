package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Client side: a cool tint with darkened edges while time is slowed. Drawn under the HUD. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class SlowMoOverlay {

    private static final int TINT = 0x2A4A7A;
    private static final int EDGE = 0x000000;
    private static final int TINT_ALPHA = 40;
    private static final int EDGE_ALPHA = 14; // per band, the bands overlap towards the rim
    private static final int BANDS = 10;

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Pre event) {
        if (Minecraft.getInstance().level == null) {
            return;
        }
        // Follows the tick rate ramp, so it fades in and out with the slow motion
        float strength = Math.min(1.0F, (1.0F - SlowMotion.speed()) / 0.6F);
        if (strength <= 0.0F) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        graphics.fill(0, 0, width, height, color(TINT, TINT_ALPHA * strength));

        int edge = color(EDGE, EDGE_ALPHA * strength);
        int step = Math.max(1, height / 60);
        for (int i = 1; i <= BANDS; i++) {
            int size = i * step;
            graphics.fill(0, 0, width, size, edge);
            graphics.fill(0, height - size, width, height, edge);
            graphics.fill(0, size, size, height - size, edge);
            graphics.fill(width - size, size, width, height - size, edge);
        }
    }

    private static int color(int rgb, float alpha) {
        return ((int) alpha << 24) | rgb;
    }
}
