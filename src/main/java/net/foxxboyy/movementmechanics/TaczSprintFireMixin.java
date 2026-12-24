package net.foxxboyy.movementmechanics.mixin;

import net.foxxboyy.movementmechanics.GunCompat;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Karlson mode: the gun is ready to fire while sprinting, and aiming doesn't stop the sprint. */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityAim", remap = false)
public class TaczSprintFireMixin {
    @Redirect(method = "tickSprint", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;isSprinting()Z"))
    private boolean noSprintDelay(LivingEntity entity) {
        return entity.isSprinting() && !GunCompat.runAndGun(entity);
    }

    @Redirect(method = "tickSprint", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setSprinting(Z)V"))
    private void keepSprinting(LivingEntity entity, boolean sprinting) {
        if (!GunCompat.runAndGun(entity)) {
            entity.setSprinting(sprinting);
        }
    }
}
