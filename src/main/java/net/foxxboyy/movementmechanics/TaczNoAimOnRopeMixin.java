package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GrappleClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No aiming down sights while on the rope. Also drops the aim if you were already aiming. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerAim", remap = false)
public class TaczNoAimOnRopeMixin {
    @Inject(method = "shouldBlockAim", at = @At("HEAD"), cancellable = true, require = 0)
    private void noAimOnRope(@Coerce Object gunData, CallbackInfoReturnable<Boolean> cir) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && GrappleClient.ropeEnd(player, 1.0F) != null) {
            cir.setReturnValue(true);
        }
    }
}
