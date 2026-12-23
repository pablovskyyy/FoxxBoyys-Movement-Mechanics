package net.foxxboyy.movementmechanics;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public class SlideDimensions {

    private static final float CRAWL_HEIGHT = 0.45F;

    @SubscribeEvent
    public static void changePlayerSize(EntityEvent.Size event) {

        Entity entity = event.getEntity();

        if (!(entity instanceof Player player)) {
            return;
        }

        // Server config is only readable once it has loaded / synced
        if (!Config.SPEC.isLoaded()) {
            return;
        }

        // Swimming pose on dry land = sliding or crawling (leave real swimming alone)
        if (event.getPose() == Pose.SWIMMING
                && !player.isInWater()
                && !player.isSwimming()) {

            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                boolean sliding = player.level().isClientSide
                        ? SlideAnimation.isSliding(player)
                        : SlideMechanic.isSliding(player.getUUID());
                event.setNewSize(EntityDimensions.fixed(
                        0.6F,
                        sliding ? (float) Config.SLIDE_HITBOX_HEIGHT.get() : CRAWL_HEIGHT
                ));
            }
        }
    }
}
