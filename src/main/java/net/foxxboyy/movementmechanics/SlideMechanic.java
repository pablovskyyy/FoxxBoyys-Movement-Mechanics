package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public class SlideMechanic {
    public static final double SLIDE_DAMAGE_MIN_SPEED = 0.35;

    private static final double SLIDE_BASE_DAMAGE = 0.5;
    private static final double SLIDE_DAMAGE_PER_SPEED = 2.0;
    private static final double SLIDE_MAX_DAMAGE = 6.0;
    private static final double MAX_TACKLE_DISTANCE = 3.2;

    private static double getBootDamageMultiplier(Player player) {
        Item boots = player.getItemBySlot(EquipmentSlot.FEET).getItem();

        if (boots == Items.NETHERITE_BOOTS) return 4;
        if (boots == Items.DIAMOND_BOOTS) return 3;
        if (boots == Items.IRON_BOOTS) return 2;
        if (boots == Items.CHAINMAIL_BOOTS) return 1.5;
        if (boots == Items.GOLDEN_BOOTS) return 1.0;
        if (boots == Items.LEATHER_BOOTS) return 0.7;

        return 0.5;
    }

    private static final Map<UUID, Integer> SLIDING = new HashMap<>();

    static boolean isSliding(UUID player) {
        return SLIDING.containsKey(player);
    }

    public static void startSlide(ServerPlayer player) {
        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            if (!Config.SLIDE_ENABLED.get()
                    || !player.isAlive()
                    || player.isSpectator()
                    || player.isPassenger()
                    || player.isInWater()
                    || (Config.SLIDE_REQUIRES_GROUND.get() && !player.onGround())) {
                return;
            }

            SLIDING.put(player.getUUID(), 0);
            player.setPose(Pose.SWIMMING);
            player.refreshDimensions();
        }
    }

    public static void stopSlide(ServerPlayer player) {
        SLIDING.remove(player.getUUID());
    }

    public static void handleSlideTackle(ServerPlayer player, int entityId, double clientSpeed) {
        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            if (!Config.SLIDE_TACKLE_ENABLED.get() || !SLIDING.containsKey(player.getUUID())) {
                return;
            }
            if (!player.isAlive() || player.isSpectator() || player.isPassenger()) {
                return;
            }

            ServerLevel level = player.serverLevel();
            Entity target = level.getEntity(entityId);
            if (!(target instanceof LivingEntity living) || target instanceof Player || !living.isAlive()) {
                return;
            }

            if (player.distanceTo(living) > MAX_TACKLE_DISTANCE) {
                return;
            }

            double speed = Math.max(player.getDeltaMovement().horizontalDistance(), Math.max(0.0, clientSpeed));
            if (speed < SLIDE_DAMAGE_MIN_SPEED) {
                return;
            }

            if (living.invulnerableTime > 0) {
                return;
            }

            double bootMultiplier = getBootDamageMultiplier(player);
            float damage = (float) Math.min(
                    SLIDE_MAX_DAMAGE * bootMultiplier,
                    (SLIDE_BASE_DAMAGE + (speed - SLIDE_DAMAGE_MIN_SPEED) * SLIDE_DAMAGE_PER_SPEED) * bootMultiplier
            );

            living.hurt(player.damageSources().playerAttack(player), damage);
            level.playSound(
                    null,
                    living.getX(), living.getY(), living.getZ(),
                    SoundEvents.PLAYER_ATTACK_STRONG,
                    SoundSource.PLAYERS,
                    0.75F,
                    1.1F
            );
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            tickSlide(player);
        }
    }

    private static void tickSlide(ServerPlayer player) {
        UUID id = player.getUUID();
        Integer ticks = SLIDING.get(id);
        if (ticks == null) {
            return;
        }

        if (ticks >= Config.MAX_SLIDE_TICKS.get()
                || !player.isAlive()
                || player.isInWater()) {
            stopSlide(player);
            return;
        }

        SLIDING.put(id, ticks + 1);
        player.setPose(Pose.SWIMMING);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SLIDING.remove(event.getEntity().getUUID());
    }

    private static final float CRAWL_HEIGHT = 0.45F;

    @SubscribeEvent
    public static void changePlayerSize(EntityEvent.Size event) {
        Entity entity = event.getEntity();

        if (!(entity instanceof Player player)) {
            return;
        }

        if (!Config.SPEC.isLoaded()) {
            return;
        }

        if (event.getPose() == Pose.SWIMMING
                && !player.isInWater()
                && !player.isSwimming()) {
            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                boolean sliding = player.level().isClientSide
                        ? SlideAnimation.isSliding(player)
                        : SlideMechanic.isSliding(player.getUUID());
                event.setNewSize(EntityDimensions.fixed(
                        0.6F,
                        sliding ? (float) Config.SLIDE_HITBOX_HEIGHT.get() : CRAWL_HEIGHT
                ));
            }
        }
    }
}
