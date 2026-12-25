package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = FoxxBoyysMovementMechanics.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = FoxxBoyysMovementMechanics.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class FoxxBoyysMovementMechanicsClient {
    public FoxxBoyysMovementMechanicsClient(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        // The modes only last until the game is closed
        event.enqueueWork(() -> {
            ClientConfig.setAll(ClientConfig.MENU_RAINBOW, false);
            ClientConfig.setAll(ClientConfig.VINTAGE, false);
            ClientConfig.setAll(ClientConfig.WARTIME, false);
            ClientConfig.setAll(ClientConfig.SUPERHERO, false);
            ClientConfig.setAll(ClientConfig.UPSIDE_DOWN, false);
            ClientConfig.setAll(ClientConfig.PAPER, false);
            ClientConfig.SPEC.save();
        });
        FoxxBoyysMovementMechanics.LOGGER.info("HELLO FROM CLIENT SETUP");
        FoxxBoyysMovementMechanics.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}