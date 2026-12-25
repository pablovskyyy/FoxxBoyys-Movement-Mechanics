package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Screen effects (film looks, paper, upside down) over the finished frame: world, HUD and menus. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class Vintage {
    private static final ResourceLocation SHADER = ResourceLocation.fromNamespaceAndPath(
            "foxxboyysmovementmechanics", "shaders/post/vintage.json");
    private static PostChain chain;
    private static boolean failed;
    private static int width, height;

    private Vintage() {}

    /** Whether menu clicks need flipping to match the flipped picture. */
    public static boolean flipsMouse() {
        return !failed && ClientConfig.SPEC.isLoaded() && ClientConfig.UPSIDE_DOWN.get()
                && Minecraft.getInstance().screen != null;
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Post event) {
        if (failed || !ClientConfig.SPEC.isLoaded()
                || !(ClientConfig.VINTAGE.get() || ClientConfig.WARTIME.get() || ClientConfig.SUPERHERO.get()
                || ClientConfig.PAPER.get()
                || ClientConfig.UPSIDE_DOWN.get())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (chain == null) {
            try {
                chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(),
                        mc.getMainRenderTarget(), SHADER);
                width = height = 0;
            } catch (IOException | RuntimeException e) {
                failed = true;
                FoxxBoyysMovementMechanics.LOGGER.error("Couldn't load the vintage shader", e);
                return;
            }
        }
        int w = mc.getWindow().getWidth();
        int h = mc.getWindow().getHeight();
        if (w != width || h != height) {
            width = w;
            height = h;
            chain.resize(w, h);
        }
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        boolean wartime = ClientConfig.WARTIME.get();
        // Silent film ran at about 18 frames a second, sound film at 24
        chain.setUniform("Frame", (float) (Util.getMillis() * (wartime ? 24 : 18) / 1000 % 997));
        chain.setUniform("Wartime", wartime ? 1.0F : 0.0F);
        chain.setUniform("Hero", ClientConfig.SUPERHERO.get() ? 1.0F : 0.0F);
        chain.setUniform("Flip", ClientConfig.UPSIDE_DOWN.get() ? 1.0F : 0.0F);
        boolean paper = ClientConfig.PAPER.get();
        chain.setUniform("Paper", paper ? 1.0F : 0.0F);
        chain.setUniform("Menu", mc.screen != null ? 1.0F : 0.0F);
        if (paper) {
            // The drawing is redone every couple of frames of animation
            chain.setUniform("Frame", (float) (Util.getMillis() * 8 / 1000 % 997));
        }
        chain.process(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        mc.getMainRenderTarget().bindWrite(false);
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void reload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) manager -> {
                if (chain != null) {
                    chain.close();
                    chain = null;
                }
                failed = false;
            });
        }
    }
}
