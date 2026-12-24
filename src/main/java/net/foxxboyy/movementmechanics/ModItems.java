package net.foxxboyy.movementmechanics;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public class ModItems {
    public static final ResourceLocation HOOK_ID = ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "katana");
    public static final ResourceLocation KATANA_ID = ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "attack_katana");
    public static Item HOOK;
    public static Item ATTACK_KATANA;

    public static class GrappleItem extends Item {
        public GrappleItem(Properties properties) { super(properties); }

        @Override
        public int getEnchantmentValue() { return Tiers.DIAMOND.getEnchantmentValue(); }

        @Override
        public boolean isValidRepairItem(ItemStack stack, ItemStack material) {
            return Tiers.DIAMOND.getRepairIngredient().test(material);
        }
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> {
            helper.register(HOOK_ID, HOOK = new GrappleItem(
                    new Item.Properties().durability(2069)));
            helper.register(KATANA_ID, ATTACK_KATANA = new SwordItem(Tiers.DIAMOND,
                    new Item.Properties().attributes(SwordItem.createAttributes(Tiers.DIAMOND, 3, -2.4F))));
        });
    }

    @SubscribeEvent
    public static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (HOOK != null && event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
            event.accept(HOOK);
    }
}
