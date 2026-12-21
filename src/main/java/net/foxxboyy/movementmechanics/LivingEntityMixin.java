package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.SlideAnimation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Your slide uses the swimming pose; this stops it from drawing the flat swim animation. */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "getSwimAmount", at = @At("HEAD"), cancellable = true)
    private void noSwimWhileSliding(float partialTick, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player player && player.level().isClientSide
                && SlideAnimation.hideSwim(player)) {
            cir.setReturnValue(0.0F);
        }
    }
}
