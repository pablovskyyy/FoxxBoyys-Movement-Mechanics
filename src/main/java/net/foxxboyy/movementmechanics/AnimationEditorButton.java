package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Top left corner: the editor on the main menu, and the action menu on the pause menu. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class AnimationEditorButton {

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof TitleScreen title) {
            event.addListener(Button.builder(Component.literal("Animation Editor"),
                            button -> Minecraft.getInstance().setScreen(new AnimationEditorScreen(title)))
                    .bounds(4, 4, 100, 20)
                    .build());
        } else if (event.getScreen() instanceof PauseScreen pause) {
            event.addListener(Button.builder(Component.literal("Animations"),
                            button -> Minecraft.getInstance().setScreen(new FbaniScreens.Actions(pause)))
                    .bounds(4, 4, 100, 20)
                    .build());
        }
    }
}
