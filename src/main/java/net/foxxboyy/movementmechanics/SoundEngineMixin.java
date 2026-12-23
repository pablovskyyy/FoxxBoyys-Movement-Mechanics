package net.foxxboyy.movementmechanics.mixin;

import java.util.Map;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;

import net.foxxboyy.movementmechanics.SlowMotion;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lowers the pitch of sounds with the slow motion, which also makes them play slower. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {

    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    private float calculatePitch(SoundInstance sound) {
        throw new AssertionError();
    }

    @Unique
    private float movementmechanics$lastSpeed = 1.0F;

    // After vanilla's 0.5 to 2.0 clamp, so it can go lower than 0.5
    @Inject(method = "calculatePitch", at = @At("RETURN"), cancellable = true)
    private void movementmechanics$slowPitch(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        // MASTER is menu clicks and the like, which stay normal
        if (sound.getSource() != SoundSource.MASTER) {
            cir.setReturnValue(cir.getReturnValueF() * SlowMotion.speed());
        }
    }

    // Sounds that are already playing need their pitch changed too
    @Inject(method = "tickNonPaused", at = @At("TAIL"))
    private void movementmechanics$repitch(CallbackInfo ci) {
        float speed = SlowMotion.speed();
        if (speed == movementmechanics$lastSpeed) {
            return;
        }
        movementmechanics$lastSpeed = speed;
        instanceToChannel.forEach((sound, handle) -> {
            float pitch = calculatePitch(sound);
            handle.execute(channel -> channel.setPitch(pitch));
        });
    }
}
