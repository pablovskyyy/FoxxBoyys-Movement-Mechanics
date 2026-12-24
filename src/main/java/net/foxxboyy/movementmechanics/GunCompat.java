package net.foxxboyy.movementmechanics;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Shares the player model with TACZ and Point Blank. Neither is needed to build or run: their guns
 * are told apart by class name.
 */
public final class GunCompat {
    private static final Map<Class<?>, Boolean> GUNS = new HashMap<>();

    private GunCompat() {}

    public static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && GUNS.computeIfAbsent(stack.getItem().getClass(), GunCompat::isGunClass);
    }

    public static boolean isPointBlankGun(ItemStack stack) {
        return isGun(stack) && stack.getItem().getClass().getName().startsWith("com.vicmatskiv.pointblank.");
    }

    /** In Karlson mode running never holds a gun's fire back. */
    public static boolean runAndGun(LivingEntity shooter) {
        return shooter instanceof Player && Config.mode() == MovementMode.KARLSON;
    }

    private static boolean isGunClass(Class<?> type) {
        for (; type != null; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.startsWith("com.vicmatskiv.pointblank.") && name.endsWith("GunItem")) {
                return true;
            }
            for (Class<?> face : type.getInterfaces()) {
                if (face.getName().equals("com.tacz.guns.api.item.IGun")) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean holdingGun(Player player) {
        return isGun(player.getMainHandItem());
    }

    /** The first person view draws the arms with a zero age. Third person poses must stay out of it. */
    public static boolean firstPersonGun(Player player, float age) {
        return age == 0.0F && holdingGun(player);
    }

    /** How much the arms stay on the gun: not at all while somersaulting, crawling or lying. */
    public static float gunArms(Player player) {
        if (SlideAnimation.isFlopping(player)) {
            return 0.0F;
        }
        return Math.max(0.0F, (1.0F - SlideAnimation.rollTuck(player)) * (1.0F - SlideAnimation.flipTuck(player))
                * (1.0F - SlideAnimation.diveBlend(player)) * (1.0F - SlideAnimation.proneBlend(player)));
    }

    /** Whether one of this mod's moves needs the whole body, so a gun animation has to wait. */
    public static boolean fullBodyMove(Player player) {
        return GrappleClient.ropeEnd(player, 1.0F) != null
                || SlideAnimation.isFlopping(player) || SlideAnimation.blend(player) > 0.01F
                || SlideAnimation.wallBlend(player) > 0.01F || SlideAnimation.proneBlend(player) > 0.0F
                || SlideAnimation.diveBlend(player) > 0.0F || SlideAnimation.rollTuck(player) > 0.0F
                || SlideAnimation.flipTuck(player) > 0.0F || SlideAnimation.landBlend(player) > 0.0F;
    }
}
