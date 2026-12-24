package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GunCompat;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Karlson mode: TACZ no longer drops the sprint when you pull the trigger or aim. Client only. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerSprint", remap = false)
public class TaczKeepSprintMixin {
    @Inject(method = "getProcessedSprintStatus", at = @At("HEAD"), cancellable = true, require = 0)
    private void keepSprint(boolean sprinting, CallbackInfoReturnable<Boolean> cir) {
        if (GunCompat.runAndGun(Minecraft.getInstance().player)) {
            cir.setReturnValue(sprinting);
        }
    }
}
