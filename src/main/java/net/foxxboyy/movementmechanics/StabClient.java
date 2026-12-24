package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class StabClient {
    private static int cooldown;

    private StabClient() {}

    // Before the game reads its own keys, so a stab can take F away from the offhand swap
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        if (cooldown > 0) {
            cooldown--;
        }
        boolean pressed = false;
        while (Keys.STAB.consumeClick()) {
            pressed = true;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!pressed || player == null || mc.level == null || mc.screen != null || player.isSpectator()
                || !Config.SPEC.isLoaded() || Config.mode() != MovementMode.REALISTIC || !SlideClient.isEnabled()) {
            return;
        }
        int slot = bladeSlot(player);
        LivingEntity target = slot < 0 ? null : target(mc, player);
        if (target == null) {
            return; // Nobody to stab: F does what it normally does
        }
        if (Keys.STAB.getKey().equals(mc.options.keySwapOffhand.getKey())) {
            while (mc.options.keySwapOffhand.consumeClick()) {
                // swallowed
            }
        }
        if (cooldown > 0) {
            return;
        }
        cooldown = StabPacket.COOLDOWN_TICKS;
        if (player.getInventory().selected != slot) {
            player.getInventory().selected = slot;
            // Has to reach the server before the stab does
            player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
        PacketDistributor.sendToServer(new StabPacket(target.getId()));
        player.swing(InteractionHand.MAIN_HAND);
    }

    /** The held blade, or else the strongest one in the hotbar; -1 without any. */
    private static int bladeSlot(LocalPlayer player) {
        if (StabPacket.isBlade(player.getMainHandItem())) {
            return player.getInventory().selected;
        }
        int best = -1;
        double most = -Double.MAX_VALUE;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!StabPacket.isBlade(stack)) {
                continue;
            }
            double[] damage = {0.0};
            stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.value() == net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE.value()) {
                    damage[0] += modifier.amount();
                }
            });
            if (damage[0] > most) {
                most = damage[0];
                best = slot;
            }
        }
        return best;
    }

    /** The enemy in reach that is closest to the crosshair, within about 60 degrees of it. */
    private static LivingEntity target(Minecraft mc, LocalPlayer player) {
        Vec3 eyes = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        LivingEntity best = null;
        double bestAim = 0.5;
        for (Entity entity : mc.level.getEntities(player, player.getBoundingBox().inflate(5.0))) {
            if (!(entity instanceof LivingEntity living) || !StabPacket.isEnemy(player, living)
                    || !player.canInteractWithEntity(living, 0.0) || !player.hasLineOfSight(living)) {
                continue;
            }
            double aim = entity == mc.crosshairPickEntity ? 2.0
                    : living.getBoundingBox().getCenter().subtract(eyes).normalize().dot(look);
            if (aim > bestAim) {
                bestAim = aim;
                best = living;
            }
        }
        return best;
    }
}
