package net.foxxboyy.movementmechanics;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

public final class HeldAnimations {
    private record Entry(Predicate<ItemStack> matches, FbaniAnimation animation) {}

    private static final List<Entry> REGISTERED = new ArrayList<>();

    private HeldAnimations() {}

    public static void register(Item item, FbaniAnimation animation) {
        Objects.requireNonNull(item);
        register(stack -> stack.is(item), animation);
    }

    public static void register(Predicate<ItemStack> matches, FbaniAnimation animation) {
        REGISTERED.add(new Entry(Objects.requireNonNull(matches), animation.copy()));
    }

    public static FbaniAction action(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();

        if (item instanceof ModItems.GrappleItem || item == ModItems.ATTACK_KATANA) {
            return FbaniAction.HOLD_KATANA;
        }
        if (item instanceof SwordItem) {
            return FbaniAction.HOLD_SWORD;
        }
        if (item instanceof PickaxeItem) {
            return FbaniAction.HOLD_PICKAXE;
        }
        if (item instanceof AxeItem) {
            return FbaniAction.HOLD_AXE;
        }
        if (item instanceof ShovelItem) {
            return FbaniAction.HOLD_SHOVEL;
        }
        return item instanceof HoeItem ? FbaniAction.HOLD_HOE : null;
    }

    static FbaniAnimation find(Player player, FbaniAnimation[] chosen) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return null;
        }
        FbaniAction action = action(stack);
        if (action != null && chosen != null && chosen[action.ordinal()] != null) {
            return chosen[action.ordinal()];
        }
        for (int i = REGISTERED.size() - 1; i >= 0; i--) {
            if (REGISTERED.get(i).matches.test(stack)) {
                return REGISTERED.get(i).animation;
            }
        }
        return null;
    }
}
