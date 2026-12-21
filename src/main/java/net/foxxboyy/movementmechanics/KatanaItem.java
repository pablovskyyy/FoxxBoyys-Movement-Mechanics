package net.foxxboyy.movementmechanics;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public class KatanaItem {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "attack_katana");
    public static Item ATTACK_KATANA;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper ->
                helper.register(ID, ATTACK_KATANA = new SwordItem(Tiers.DIAMOND, new Item.Properties().stacksTo(1)))
        );
    }
}