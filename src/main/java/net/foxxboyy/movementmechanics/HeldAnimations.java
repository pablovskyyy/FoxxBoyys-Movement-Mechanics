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

/**
 * Animations for what a player holds in their main hand. Client side only: call it on every
 * client that should see the animation.
 *
 * <p>A held animation only moves the parts it has something other than rest for, so the legs keep
 * walking under an arms-only one. Moving the body also takes over the head and arms. The arms let
 * go while the player swings or uses an item. Make it as if for a right-handed player: it is
 * mirrored for left-handed ones.
 *
 * <p>A "tool" line turns and moves the item by itself, on top of where the arm holds it. Any
 * .fbani animation may have them, not only held ones.
 *
 * <p>What a player picked in the menu for a kind of tool wins over anything registered here.
 *
 * <pre>
 * // Raise the right arm a little while holding a trident
 * HeldAnimations.register(Items.TRIDENT, FbaniAnimation.parse("""
 *         key 0
 *         right_arm -40 0 0 0 0 0
 *         """)); // parse throws IOException if the text is broken
 * </pre>
 */
public final class HeldAnimations {

    private record Entry(Predicate<ItemStack> matches, FbaniAnimation animation) {}

    private static final List<Entry> REGISTERED = new ArrayList<>();

    private HeldAnimations() {}

    public static void register(Item item, FbaniAnimation animation) {
        Objects.requireNonNull(item);
        register(stack -> stack.is(item), animation);
    }

    /** Where several match, the one registered last wins. The animation is copied. */
    public static void register(Predicate<ItemStack> matches, FbaniAnimation animation) {
        REGISTERED.add(new Entry(Objects.requireNonNull(matches), animation.copy()));
    }

    /** The kind of tool this is, or null if it isn't one. */
    public static FbaniAction action(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();
        // First, because the katana is a sword too
        if (item instanceof GrappleItem || item == KatanaItem.ATTACK_KATANA) {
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

    /** The animation to play for what's in the player's hand, or null. */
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
