package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GunCompat;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the layers are stopped, has TACZ pose the arms its plain way so the gun stays held. */
@Pseudo
@Mixin(targets = "com.tacz.guns.compat.playeranimator.PlayerAnimatorCompat", remap = false)
public class TaczPlayerAnimatorMixin {
    @Inject(method = "hasPlayerAnimator3rd", at = @At("HEAD"), cancellable = true, require = 0)
    private static void plainPoseForMoves(LivingEntity entity, @Coerce Object display,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof Player player && GunCompat.fullBodyMove(player)) {
            cir.setReturnValue(false);
        }
    }
}
