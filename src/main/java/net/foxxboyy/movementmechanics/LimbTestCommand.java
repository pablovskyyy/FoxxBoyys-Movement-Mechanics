package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** /limbtest: reaches toward what you are looking at. View it in third person. Safe to delete. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class LimbTestCommand {

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("limbtest").executes(ctx -> {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                LimbAnimations.reach(player, LimbAnimations.Limb.RIGHT_ARM,
                        player.getEyePosition().add(player.getLookAngle().scale(3)), 60, 2.0F);
            }
            return 1;
        }));
    }
}
