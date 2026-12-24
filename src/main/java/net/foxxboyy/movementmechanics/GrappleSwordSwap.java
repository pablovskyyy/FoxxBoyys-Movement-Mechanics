package net.foxxboyy.movementmechanics;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public final class GrappleSwordSwap {
    private static final String MARKER = "fmm_slice_sword";

    private static final int SAFETY_TICKS = 100;

    private record Swap(ItemStack original, int ticksLeft) {}
    private static final Map<UUID, Swap> ACTIVE = new HashMap<>();

    private GrappleSwordSwap() {}

    public static boolean isSliceSword(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() != ModItems.ATTACK_KATANA) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(MARKER);
    }

    public static int sharpnessForSpeed(double speed, double minSpeed) {
        return Mth.clamp(1 + (int) ((speed - minSpeed) / 0.25), 1, 5);
    }

    public static boolean apply(ServerPlayer player, int sharpness) {
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof ModItems.GrappleItem)) return false;

        // Copies the katana's enchantments, name and wear onto the sword
        ItemStack sword = held.transmuteCopy(ModItems.ATTACK_KATANA, 1);
        sword.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
        if (!held.isEnchanted()) {
            sword.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
        }

        Holder<Enchantment> sharp = player.registryAccess()
                .registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS);
        sword.enchant(sharp, sharpness);

        CustomData.update(DataComponents.CUSTOM_DATA, sword, tag -> tag.putBoolean(MARKER, true));

        ACTIVE.put(player.getUUID(), new Swap(held.copy(), SAFETY_TICKS));
        player.setItemInHand(InteractionHand.MAIN_HAND, sword);
        return true;
    }

    public static void restore(Player player) {
        Swap swap = ACTIVE.remove(player.getUUID());
        if (swap == null) return;

        Inventory inv = player.getInventory();
        boolean replaced = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isSliceSword(inv.getItem(i))) {
                inv.setItem(i, replaced ? ItemStack.EMPTY : swap.original().copy());
                replaced = true;
            }
        }
        if (!replaced && !inv.add(swap.original().copy())) {
            player.drop(swap.original().copy(), false);
        }
        inv.setChanged();
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Swap swap = ACTIVE.get(player.getUUID());
        if (swap == null) return;

        if (!isSliceSword(player.getMainHandItem()) || swap.ticksLeft() <= 1) {
            restore(player);
        } else {
            ACTIVE.put(player.getUUID(), new Swap(swap.original(), swap.ticksLeft() - 1));
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        ItemStack stack = event.getEntity().getItem();
        if (!isSliceSword(stack)) return;

        event.setCanceled(true);
        Player player = event.getPlayer();
        if (player.getMainHandItem().isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        } else {
            player.getInventory().add(stack.copy());
        }
        player.getInventory().setChanged();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) restore(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        restore(event.getEntity());
    }
}
