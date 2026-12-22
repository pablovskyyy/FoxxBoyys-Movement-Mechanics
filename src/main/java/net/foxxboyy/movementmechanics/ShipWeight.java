package net.foxxboyy.movementmechanics;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Makes Sable ships (Create Aeronautics builds) feel players: their weight when they stand
 * on one, and the pull on the rope when they hang from one.
 * Sable's physics classes are reached by reflection, so the mod still only needs Sable Companion to build.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public final class ShipWeight {

    private static final double GRAVITY = 11.0;       // Sable's default, blocks per second squared
    private static final double TICK = 1.0 / 20.0;
    private static final double MAX_ROPE_SQ = 100.0 * 100.0;

    private static boolean broken = false;

    private ShipWeight() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!SableCompat.LOADED || broken || !Config.SPEC.isLoaded()
                || event.getServer().tickRateManager().isFrozen()) {
            return;
        }
        double mass = Config.PLAYER_WEIGHT.get();
        if (mass <= 0) {
            return;
        }
        double impulse = mass * GRAVITY * TICK;

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.getAbilities().flying || player.isPassenger()) {
                continue;
            }
            if (player.onGround()) {
                stand(player, impulse);
            } else {
                hang(player, impulse);
            }
        }
    }

    /** Weight pushes down on whichever ship is under the player's feet. */
    private static void stand(ServerPlayer player, double impulse) {
        ServerLevel level = player.serverLevel();
        AABB box = player.getBoundingBox();
        AABB feet = new AABB(box.minX, box.minY - 0.2, box.minZ, box.maxX, box.minY + 0.05, box.maxZ);

        for (SubLevelAccess ship : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(feet))) {
            if (SableCompat.hitsShip(level, player, feet, ship.logicalPose())) {
                Vec3 point = ship.logicalPose().transformPositionInverse(player.position());
                push(ship, point, new Vec3(0, -impulse, 0));
                return;
            }
        }
    }

    /** A player in the air on a rope pulls the ship it is hooked to toward them. */
    private static void hang(ServerPlayer player, double impulse) {
        GrappleRopePacket rope = GrappleRopePacket.activeRope(player.getUUID());
        if (rope == null || rope.targetEntityId() != -1) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 anchor = new Vec3(rope.anchorX(), rope.anchorY(), rope.anchorZ());
        SubLevelAccess ship = SableCompanion.INSTANCE.getContaining(level, anchor);
        if (ship == null) {
            return;
        }
        Vec3 toPlayer = player.position().add(0, player.getBbHeight() * 0.5, 0)
                .subtract(SableCompat.toWorld(level, anchor));
        double distanceSq = toPlayer.lengthSqr();
        if (distanceSq < 1.0E-4 || distanceSq > MAX_ROPE_SQ) {
            return;
        }
        push(ship, anchor, toPlayer.normalize().scale(impulse));
    }

    /** point is in the ship's own block space; impulse is in world directions. */
    private static void push(SubLevelAccess ship, Vec3 point, Vec3 impulse) {
        try {
            Object handle = null;
            Class<?> type = Class.forName("dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle");
            for (Method m : type.getMethods()) {
                if (m.getName().equals("of") && Modifier.isStatic(m.getModifiers())
                        && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(ship)) {
                    handle = m.invoke(null, ship);
                    break;
                }
            }
            if (handle == null) {
                return;
            }
            // Sable wants the direction in the ship's frame as well, or it gets rotated with the ship
            Vec3 local = ship.logicalPose().transformNormalInverse(impulse);
            Vector3d at = new Vector3d(point.x, point.y, point.z);
            Vector3d amount = new Vector3d(local.x, local.y, local.z);
            for (Method m : type.getMethods()) {
                if (m.getName().equals("applyImpulseAtPoint") && m.getParameterCount() == 2
                        && m.getParameterTypes()[0].isInstance(at) && m.getParameterTypes()[1].isInstance(amount)) {
                    m.invoke(handle, at, amount);
                    return;
                }
            }
            throw new NoSuchMethodException("RigidBodyHandle.applyImpulseAtPoint");
        } catch (Throwable t) {
            broken = true; // log once instead of every tick
            FoxxBoyysMovementMechanics.LOGGER.warn("Couldn't apply player weight to Sable ships; turning it off", t);
        }
    }
}
