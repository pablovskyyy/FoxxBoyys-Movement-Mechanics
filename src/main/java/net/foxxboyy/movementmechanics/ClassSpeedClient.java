package net.foxxboyy.movementmechanics;

import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Client side of Team Fortress 2 speeds: backward and crouched movement. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class ClassSpeedClient {

    /** Vanilla's own sneaking multiplier, which has already been applied to the input. */
    private static final float VANILLA_SNEAK = 0.3F;

    // Set the speed here too, so it doesn't lag behind when sprinting starts or stops
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof LocalPlayer player && Config.SPEC.isLoaded()) {
            ModeServer.applySpeed(player, !SlideClient.isEnabled());
        }
    }

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || !Config.SPEC.isLoaded()
                || Config.mode() != MovementMode.TEAM_FORTRESS || !SlideClient.isEnabled()
                || player.isInWater() || player.getAbilities().flying) {
            return;
        }

        Input input = event.getInput();

        if (player.isMovingSlowly()) {
            float crouch = (float) Config.CROUCHED_FRACTION.get() / VANILLA_SNEAK;
            input.forwardImpulse *= crouch;
            input.leftImpulse *= crouch;
        }

        if (input.forwardImpulse < 0) {
            // Normalise diagonals first, or vanilla's own normalising would cancel the penalty
            float length = (float) Math.hypot(input.forwardImpulse, input.leftImpulse);
            float scale = (float) Config.BACKWARD_FRACTION.get() / Math.max(1.0F, length);
            input.forwardImpulse *= scale;
            input.leftImpulse *= scale;
        }
    }
}
