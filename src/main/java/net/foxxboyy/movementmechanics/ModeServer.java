package net.foxxboyy.movementmechanics;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public class ModeServer {
    private static final ResourceLocation SPEED_ID =
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "mode_speed");

    private static final Set<UUID> PRONE = new HashSet<>();
    private static final Set<UUID> DISABLED = new HashSet<>();

    static boolean isOff(ServerPlayer player) {
        return DISABLED.contains(player.getUUID()) && Config.ALLOW_PLAYER_TOGGLE.get();
    }

    static void update(ServerPlayer player, MovementPackets.MoveStatePacket packet) {
        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            UUID id = player.getUUID();
            if (packet.prone() && Config.PRONE_ENABLED.get()) {
                PRONE.add(id);
            } else {
                PRONE.remove(id);
            }
            if (packet.enabled()) {
                DISABLED.remove(id);
            } else {
                DISABLED.add(id);
            }
            if (packet.resetFall() && (Config.doubleJump() || Config.PARACHUTE_ENABLED.get())) {
                player.resetFallDistance();
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            tick(player);
        }
    }

    private static void tick(ServerPlayer player) {
        if (PRONE.contains(player.getUUID()) && Config.PRONE_ENABLED.get()) {
            player.setPose(Pose.SWIMMING);
        }
    }

    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            boolean off = DISABLED.contains(player.getUUID()) && Config.ALLOW_PLAYER_TOGGLE.get();
            applySpeed(player, off);
        }
    }

    private static final double VANILLA_WALK = 4.317 / 20.0;
    private static final double VANILLA_SPRINT = 5.612 / 20.0;
    private static final double VANILLA_WATER = 0.098;
    private static final double VANILLA_WATER_SPRINT = 0.196;

    static void applySpeed(Player player, boolean off) {
        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            double ground = 0.0;
            double swim = 0.0;

            if (!off && Config.mode() == MovementMode.TEAM_FORTRESS) {
                boolean sprint = player.isSprinting();
                ground = Config.runSpeed() / (sprint ? VANILLA_SPRINT : VANILLA_WALK) - 1.0;
                swim = Config.runSpeed() * Config.SWIMMING_FRACTION.get()
                        / (sprint ? VANILLA_WATER_SPRINT : VANILLA_WATER) - 1.0;
            } else if (!off) {
                ground = Config.GROUND_SPEED_MULTIPLIER.get() - 1.0;
            }

            modify(player.getAttribute(Attributes.MOVEMENT_SPEED), ground);
            modify(player.getAttribute(NeoForgeMod.SWIM_SPEED), swim);
        }
    }

    private static void modify(AttributeInstance attribute, double extra) {
        if (attribute == null) {
            return;
        }
        if (extra == 0.0) {
            attribute.removeModifier(SPEED_ID);
        } else {
            AttributeModifier current = attribute.getModifier(SPEED_ID);
            if (current != null && current.amount() == extra) {
                return;
            }
            attribute.addOrUpdateTransientModifier(
                    new AttributeModifier(SPEED_ID, extra, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    @SubscribeEvent
    public static void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        if (event.getEntity() instanceof ServerPlayer && Config.SPEC.isLoaded()
                && Config.mode() == MovementMode.SPIDERMAN) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PRONE.remove(event.getEntity().getUUID());
        DISABLED.remove(event.getEntity().getUUID());
    }
}
