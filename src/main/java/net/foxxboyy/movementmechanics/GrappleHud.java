package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Titanfall 2 grapple charges: one bar each, bottom left like the game's HUD. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class GrappleHud {

    private static final int WIDTH = 20;
    private static final int HEIGHT = 4;
    private static final int GAP = 3;
    private static final int LEFT_MARGIN = 10;
    private static final int BOTTOM_MARGIN = 32; // clear of the off hand slot, below the chat

    private static final int BACKGROUND = 0x80000000;
    private static final int READY = 0xFFFFFFFF;
    private static final int FILLING = 0xFFEBC337;

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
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
