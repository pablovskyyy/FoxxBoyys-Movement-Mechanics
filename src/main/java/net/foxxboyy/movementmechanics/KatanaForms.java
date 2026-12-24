package net.foxxboyy.movementmechanics;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * The katana is the grapple where the preset uses it, and the attack katana elsewhere.
 * Durability, enchantments and names carry over either way.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public final class KatanaForms {
    private KatanaForms() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !Config.SPEC.isLoaded()) {
            return;
        }
        boolean grapple;
        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            // Spider-Man shoots from an empty off hand, so the katana stays a sword there
            grapple = Config.GRAPPLE_ENABLED.get() && Config.mode() != MovementMode.SPIDERMAN;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            // The sword lent for a slice looks after itself
            boolean wrong = grapple
                    ? stack.is(ModItems.ATTACK_KATANA) && !GrappleSwordSwap.isSliceSword(stack)
                    : stack.is(ModItems.HOOK);
            if (wrong) {
                inventory.setItem(i, stack.transmuteCopy(grapple ? ModItems.HOOK : ModItems.ATTACK_KATANA,
                        stack.getCount()));
            }
        }
    }
}
