package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.RainbowMenus;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.SplashRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SplashRenderer.class)
public class SplashRendererMixin {
    @Redirect(method = "render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/client/gui/Font;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"))
    private void foxx$rainbow(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        RainbowMenus.splash(graphics, font, text, x, y, color);
    }
}
