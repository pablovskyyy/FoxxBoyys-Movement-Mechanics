package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.SlideAnimation;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Stops the vanilla sideways tip-over for players who are doing the fall death flop instead. */
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {
    @Inject(method = "getFlipDegrees", at = @At("HEAD"), cancellable = true)
    private void noTipOverWhenFlopping(LivingEntity entity, CallbackInfoReturnable<Float> cir) {
        if (entity instanceof Player player && SlideAnimation.isFlopping(player)) {
            cir.setReturnValue(0.0F);
        }
    }
}
