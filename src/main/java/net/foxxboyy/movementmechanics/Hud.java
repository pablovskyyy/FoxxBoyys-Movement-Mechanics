package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class Hud {
    private static final int TINT = 0x2A4A7A;
    private static final int EDGE = 0x000000;
    private static final int TINT_ALPHA = 40;
    private static final int EDGE_ALPHA = 14;
    private static final int BANDS = 10;

    @SubscribeEvent
    public static void drawSlowMotion(RenderGuiEvent.Pre event) {
        if (Minecraft.getInstance().level == null) {
            return;
        }

        float strength = Math.min(1.0F, (1.0F - SlowMotion.speed()) / 0.6F);
        if (strength <= 0.0F) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int tint = color(TINT, TINT_ALPHA * strength);
        int edge = color(EDGE, EDGE_ALPHA * strength);
        int step = Math.max(1, height / 60);
        graphics.drawManaged(() -> {
            graphics.fill(0, 0, width, height, tint);
            for (int i = 1; i <= BANDS; i++) {
                int size = i * step;
                graphics.fill(0, 0, width, size, edge);
                graphics.fill(0, height - size, width, height, edge);
                graphics.fill(0, size, size, height - size, edge);
                graphics.fill(width - size, size, width, height - size, edge);
            }
        });
    }

    private static int color(int rgb, float alpha) {
        return ((int) alpha << 24) | rgb;
    }

    private static final int WIDTH = 20;
    private static final int HEIGHT = 4;
    private static final int GAP = 3;
    private static final int LEFT_MARGIN = 10;
    private static final int BOTTOM_MARGIN = 32;

    private static final int BACKGROUND = 0x80000000;
    private static final int READY = 0xFFFFFFFF;
    private static final int FILLING = 0xFFEBC337;

    private static final int CLIMB_WIDTH = 40;

    /** Under the crosshair from the first climbing tick until the time comes back. */
    @SubscribeEvent
    public static void drawClimbTime(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator() || !Config.SPEC.isLoaded()
                || !Config.PICK_CLIMB_ENABLED.get()) {
            return;
        }

        float left = SlideClient.pickClimbLeft();
        if (left >= 1.0F) {
            return;
        }

        GuiGraphics gui = event.getGuiGraphics();
        int x = (gui.guiWidth() - CLIMB_WIDTH) / 2;
        int y = gui.guiHeight() / 2 + 12;
        gui.fill(x - 1, y - 1, x + CLIMB_WIDTH + 1, y + 3, BACKGROUND);
        gui.fill(x, y, x + Math.round(CLIMB_WIDTH * left), y + 2, READY);
    }

    @SubscribeEvent
    public static void drawGrappleCharges(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator() || !Config.SPEC.isLoaded()
                || GrappleStyle.current() != GrappleStyle.TITANFALL || !Config.GRAPPLE_ENABLED.get()) {
            return;
        }

        if (!GrappleClient.holdingHook(player)) {
            return;
        }
        int charges = GrappleClient.charges();

        float partial = mc.isPaused() ? 0 : event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float progress = Math.min(1.0F,
                (GrappleClient.rechargeTicks() + partial) / GrappleStyle.TF_RECHARGE_TICKS);

        GuiGraphics gui = event.getGuiGraphics();
        int x = LEFT_MARGIN;
        int y = gui.guiHeight() - BOTTOM_MARGIN;

        for (int i = 0; i < GrappleStyle.TF_CHARGES; i++) {
            int left = x + i * (WIDTH + GAP);
            gui.fill(left - 1, y - 1, left + WIDTH + 1, y + HEIGHT + 1, BACKGROUND);
            if (i < charges) {
                gui.fill(left, y, left + WIDTH, y + HEIGHT, READY);
            } else if (i == charges) {
                gui.fill(left, y, left + Math.round(WIDTH * progress), y + HEIGHT, FILLING);
            }
        }
    }
}
