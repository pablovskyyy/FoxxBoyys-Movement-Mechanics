package net.foxxboyy.movementmechanics;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;

public final class ArmorMomentum {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    };

    // Max total penalty across all 4 slots (0.45 => down to 0.55x build-up at full heavy armor)
    private static final double MAX_PENALTY = 0.45;
    private static final double MIN_MULTIPLIER = 1.0 - MAX_PENALTY;

    private ArmorMomentum() {}

    /**
     * Returns a multiplier in [MIN_MULTIPLIER, 1.0] for *velocity build-up*.
     * Leather and Chainmail are explicitly exempt and add zero penalty.
     */
    public static double buildUpMultiplier(Player player) {
        if (player == null) {
            return 1.0;
        }

        double penalty = 0.0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armor)) {
                continue;
            }

            Holder<ArmorMaterial> material = armor.getMaterial();
            if (material.is(ArmorMaterials.LEATHER) || material.is(ArmorMaterials.CHAIN)) {
                continue;
            }

            double slotWeight = switch (slot) {
                case CHEST -> 0.38;
                case LEGS -> 0.30;
                case HEAD -> 0.18;
                case FEET -> 0.14;
                default -> 0.0;
            };

            double materialWeight = materialWeight(material, armor);
            penalty += MAX_PENALTY * slotWeight * materialWeight;
        }

        return Math.max(MIN_MULTIPLIER, 1.0 - Math.min(MAX_PENALTY, penalty));
    }

    private static double materialWeight(Holder<ArmorMaterial> material, ArmorItem armor) {
        if (material.is(ArmorMaterials.GOLD)) {
            return 0.65;
        }
        if (material.is(ArmorMaterials.TURTLE)) {
            return 0.70;
        }
        if (material.is(ArmorMaterials.IRON)) {
            return 0.85;
        }
        if (material.is(ArmorMaterials.DIAMOND)) {
            return 0.95;
        }
        if (material.is(ArmorMaterials.NETHERITE)) {
            return 1.0;
        }

        // Fallback for modded armor materials: scale lightly by toughness & defense
        double toughness = armor.getToughness();
        double defense = material.value().getDefense(armor.getType());
        return Math.min(1.15, Math.max(0.45, (defense * 0.08) + (toughness * 0.12)));
    }
}