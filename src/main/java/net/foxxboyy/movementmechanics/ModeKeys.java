package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ModeKeys {

    static final KeyMapping PRONE = new KeyMapping(
            "key.foxxboyysmovementmechanics.prone",
            InputConstants.KEY_Z,
            "key.categories.foxxboyysmovementmechanics");

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(PRONE);
    }
}
