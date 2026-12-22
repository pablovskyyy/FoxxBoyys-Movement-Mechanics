package net.foxxboyy.movementmechanics;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Makes Sable ships (Create Aeronautics builds) feel players: their weight when they stand
 * on one, and the pull on the rope when they hang from one.
 * Sable's physics classes are reached by reflection, so the mod still only needs Sable Companion to build.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public final class ShipWeight {

    private static final double GRAVITY = 11.0;       // Sable's default, blocks per second squared
    private static final double TICK = 1.0 / 20.0;


    private ShipWeight() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!SableCompat.LOADED || SableShipWeight.broken || !Config.SPEC.isLoaded()
                || event.getServer().tickRateManager().isFrozen()) {
            return;
        }
        double mass = Config.PLAYER_WEIGHT.get();
        if (mass <= 0) {
            return;
        }
        double impulse = mass * GRAVITY * TICK;

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.getAbilities().flying || player.isPassenger()) {
                continue;
            }
            if (player.onGround()) {
                SableShipWeight.stand(player, impulse);
            } else {
                SableShipWeight.hang(player, impulse);
            }
        }
    }
}
