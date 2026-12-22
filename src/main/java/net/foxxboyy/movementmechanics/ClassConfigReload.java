package net.foxxboyy.movementmechanics;

import net.minecraft.server.MinecraftServer;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Picks up hand edits to the class lists while the server is running. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public class ClassConfigReload {

    @SubscribeEvent
    public static void onReload(ModConfigEvent.Reloading event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && event.getConfig().getSpec() == Config.SPEC) {
            // This event arrives on the file watcher thread
            server.execute(() -> PlayerClasses.reconcile(server));
        }
    }
}
