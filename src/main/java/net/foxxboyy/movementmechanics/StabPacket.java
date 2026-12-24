package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A stab with a sword or knife: twice the weapon's damage, in the realistic preset only. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public record StabPacket(int target) implements CustomPacketPayload {
    static final float DAMAGE_MULTIPLIER = 2.0F;
    static final int COOLDOWN_TICKS = 30;

    public static final Type<StabPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "stab"));

    public static final StreamCodec<ByteBuf, StabPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, StabPacket::target,
            StabPacket::new);

    private static final Map<UUID, Long> LAST = new HashMap<>();

    private static final TagKey<Item> KNIFE = tag("tools/knife");
    private static final TagKey<Item> KNIVES = tag("tools/knives");

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", path));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Swords, and knives or daggers from other mods, told apart by tag or by the end of their name. */
    static boolean isBlade(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof SwordItem || stack.is(ItemTags.SWORDS)
                || stack.is(KNIFE) || stack.is(KNIVES)
                || BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().matches("(.*_)?(knife|dagger)");
    }

    /** Monsters, mobs that are attacking, and players who can be hurt. */
    static boolean isEnemy(Player player, Entity target) {
        if (target == player || !(target instanceof LivingEntity living) || !living.isAlive()
                || player.isAlliedTo(target)) {
            return false;
        }
        if (target instanceof Player other) {
            return !other.isSpectator() && !other.isCreative() && player.canHarmPlayer(other);
        }
        return target instanceof Enemy || target instanceof Mob mob && mob.isAggressive();
    }

    /** What one full hit with this weapon does to the target, whatever is in the hand right now. */
    private static float weaponDamage(ServerPlayer player, ItemStack weapon, Entity target, DamageSource source) {
        AttributeInstance damage = new AttributeInstance(Attributes.ATTACK_DAMAGE, changed -> {});
        damage.replaceFrom(player.getAttribute(Attributes.ATTACK_DAMAGE));
        // The player's attributes may still be those of the item held a moment ago
        for (int slot = 0; slot < 9; slot++) {
            player.getInventory().getItem(slot).forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.value() == Attributes.ATTACK_DAMAGE.value()) {
                    damage.removeModifier(modifier.id());
                }
            });
        }
        weapon.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.value() == Attributes.ATTACK_DAMAGE.value()) {
                damage.addOrUpdateTransientModifier(modifier);
            }
        });
        return EnchantmentHelper.modifyDamage(player.serverLevel(), weapon, target, source,
                (float) damage.getValue());
    }

    private static void handle(StabPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()) {
                return;
            }
            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                if (Config.mode() != MovementMode.REALISTIC || ModeServer.isOff(player)) {
                    return;
                }
            }
            ServerLevel level = player.serverLevel();
            Entity found = level.getEntity(packet.target);
            ItemStack weapon = player.getMainHandItem();
            if (!(found instanceof LivingEntity target) || !isBlade(weapon) || !isEnemy(player, target)
                    || !player.canInteractWithEntity(target, 0.5) || !player.hasLineOfSight(target)) {
                return;
            }
            long now = level.getGameTime();
            Long last = LAST.get(player.getUUID());
            // A couple of ticks of slack for a connection that bunches packets up
            if (last != null && now - last >= 0 && now - last < COOLDOWN_TICKS - 2) {
                return;
            }
            LAST.put(player.getUUID(), now);

            DamageSource source = player.damageSources().playerAttack(player);
            float amount = weaponDamage(player, weapon, target, source) * DAMAGE_MULTIPLIER;
            if (target.hurt(source, amount)) {
                player.setLastHurtMob(target);
                boolean used = weapon.hurtEnemy(target, player);
                EnchantmentHelper.doPostAttackEffects(level, target, source);
                if (used) {
                    weapon.postHurtEnemy(target, player);
                }
                player.causeFoodExhaustion(0.1F);
                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.PLAYER_ATTACK_CRIT, player.getSoundSource(), 1.0F, 0.8F);
            }
        });
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST.remove(event.getEntity().getUUID());
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToServer(TYPE, STREAM_CODEC, StabPacket::handle);
        }
    }
}
