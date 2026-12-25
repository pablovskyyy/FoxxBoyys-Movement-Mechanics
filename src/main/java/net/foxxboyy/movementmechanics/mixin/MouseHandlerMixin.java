package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.Vintage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Upside-down menus: the mouse is flipped to match. */
@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @ModifyVariable(method = "onMove(JDD)V", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double foxx$flip(double y) {
        return Vintage.flipsMouse() ? Minecraft.getInstance().getWindow().getScreenHeight() - y : y;
    }
}
