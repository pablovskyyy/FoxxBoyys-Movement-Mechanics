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
        if (!(event.getEntity() instanceof ServerPlayer player) || !Config.SPEC.isLoaded()) {
            return;
        }

        try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
            double fallen = event.getDistance();
            // Vanilla's safe distance is 3, raised by effects such as Jump Boost
            double safe = player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
            double bonus = safe - 3.0;

            // Landing straight off a wall run or grab is much softer
            if (MovementPackets.WallRunPacket.onWall(player)) {
                softLanding(event, player, fallen, safe, bonus);
                return;
            }

            switch (Config.mode()) {
                case TITANFALL -> event.setCanceled(true);
                case KARLSON -> {
                    if (fallen < 4.0 + bonus) {
                        event.setCanceled(true);
                    } else {
                        deal(event, safe, (fallen - safe) * 0.25);
                    }
                }
                case REALISTIC, SPIDERMAN -> {
                    double over = fallen - (3.5 + bonus);
                    if (over <= 0) {
                        event.setCanceled(true);
                    } else {
                        deal(event, safe, 0.15 * over * over);
                    }
                }
                case TEAM_FORTRESS, COUNTER_STRIKE -> {
                    double speed = landingSpeed(fallen - bonus);
                    // Team Fortress only hurts above 650 Hammer units per second
                    if (speed <= 650.0) {
                        event.setCanceled(true);
                    } else {
                        deal(event, safe, player.getMaxHealth() * 5.0 * (speed / 100.0) / 100.0);
                    }
                }
                default -> {
                }
            }
        }
    }

    private static final double WALL_LANDING_EXTRA_BLOCKS = 4.0;
    private static final double WALL_LANDING_DAMAGE = 0.2;

    /** The mode's own fall damage, starting 4 blocks higher and cut to 20%. */
    private static void softLanding(net.neoforged.neoforge.event.entity.living.LivingFallEvent event,
                                    ServerPlayer player, double fallen, double safe, double bonus) {
        double min = safe;
        double damage = fallen - safe;

        switch (Config.mode()) {
            case TITANFALL -> {
                event.setCanceled(true);
                return;
            }
            case KARLSON -> {
                min = 4.0 + bonus;
                damage *= 0.25;
            }
            case REALISTIC, SPIDERMAN -> {
                min = 3.5 + bonus;
                damage = 0.15 * (fallen - min) * (fallen - min);
            }
            case TEAM_FORTRESS, COUNTER_STRIKE -> {
                double speed = landingSpeed(fallen - bonus);
                // The height at which the speed passes the hurting one
                min = safe;
                while (min < 100.0 && landingSpeed(min - bonus) <= 650.0) {
                    min += 0.5;
                }
                damage = player.getMaxHealth() * 5.0 * (speed / 100.0) / 100.0;
            }
            default -> {
            }
        }

        if (fallen <= min + WALL_LANDING_EXTRA_BLOCKS) {
            event.setCanceled(true);
        } else {
            deal(event, safe, damage * WALL_LANDING_DAMAGE);
        }
    }

    /** Sets the distance for which vanilla works out this much damage, before armor and block softening. */
    private static void deal(net.neoforged.neoforge.event.entity.living.LivingFallEvent event,
                             double safe, double damage) {
        event.setDistance((float) (safe + damage));
    }

    /** Speed in Hammer units per second after a vanilla fall of this many blocks. */
    private static double landingSpeed(double blocks) {
        double speed = 0;
        for (double fallen = 0; fallen < blocks && speed < 3.9; fallen += speed) {
            speed = (speed + 0.08) * 0.98;
        }
        return speed / Config.HU_PER_SECOND;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PRONE.remove(event.getEntity().getUUID());
        DISABLED.remove(event.getEntity().getUUID());
    }
}
