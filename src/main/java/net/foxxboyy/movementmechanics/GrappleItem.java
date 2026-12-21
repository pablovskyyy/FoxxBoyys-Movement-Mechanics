package net.foxxboyy.movementmechanics;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public class GrappleItem extends Item {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "katana");
    public static Item HOOK;

    public GrappleItem(Properties properties) { super(properties); }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper ->
                helper.register(ID, HOOK = new GrappleItem(new Item.Properties().stacksTo(1)))
        );
    }

    @SubscribeEvent
    public static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (HOOK != null && event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
            event.accept(HOOK);
    }

}
