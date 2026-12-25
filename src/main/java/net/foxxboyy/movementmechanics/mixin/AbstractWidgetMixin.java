package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.RainbowMenus;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla buttons and sliders: paint just before their text. */
@Mixin(AbstractWidget.class)
public class AbstractWidgetMixin {
    @Inject(method = "renderScrollingString(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;II)V",
            at = @At("HEAD"))
    private void foxx$rainbow(GuiGraphics graphics, Font font, int width, int color, CallbackInfo ci) {
        RainbowMenus.paint(graphics, (AbstractWidget) (Object) this);
    }
}
