package net.foxxboyy.movementmechanics;

import net.minecraft.client.KeyMapping;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        bus = EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT
)
public class KeyBinds {

    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.foxxboyysmovementmechanics.toggle",
            GLFW.GLFW_KEY_K,
            "key.categories.foxxboyysmovementmechanics"
    );

    public static final KeyMapping COVER = new KeyMapping(
            "key.foxxboyysmovementmechanics.cover",
            GLFW.GLFW_KEY_V,
            "key.categories.foxxboyysmovementmechanics"
    );

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(COVER);
    }

}