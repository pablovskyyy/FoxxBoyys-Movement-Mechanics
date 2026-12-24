package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GunCompat;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops TACZ's playerAnimator layers, which would override the legs and torso during a move. */
@Pseudo
@Mixin(targets = "com.tacz.guns.compat.playeranimator.animation.AnimationManager", remap = false)
public class TaczAnimationManagerMixin {
    @Shadow
    public static void stopAllAnimation(AbstractClientPlayer player, int fadeTime) {
        throw new AssertionError();
    }

    @Inject(method = "updateAnimation", at = @At("HEAD"), cancellable = true, require = 0)
    private static void pauseForMoves(AbstractClientPlayer player, CallbackInfo ci) {
        if (GunCompat.fullBodyMove(player)) {
            stopAllAnimation(player, 0);
            ci.cancel();
        }
    }
}
