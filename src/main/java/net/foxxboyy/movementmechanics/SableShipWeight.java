package net.foxxboyy.movementmechanics;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** The Sable side of ShipWeight. Only call this when SableCompat.LOADED is true. */
final class SableShipWeight {

    private static final double MAX_ROPE_SQ = 100.0 * 100.0;

    static boolean broken = false;
    private static Method handleOf;
    private static Method applyImpulse;

    private SableShipWeight() {}

    /** Weight pushes down on whichever ship is under the player's feet. */
    static void stand(ServerPlayer player, double impulse) {
        ServerLevel level = player.serverLevel();
        AABB box = player.getBoundingBox();
        AABB feet = new AABB(box.minX, box.minY - 0.2, box.minZ, box.maxX, box.minY + 0.05, box.maxZ);

        for (SubLevelAccess ship : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(feet))) {
            if (SableBridge.hitsShip(level, player, feet, ship.logicalPose())) {
                Vec3 point = ship.logicalPose().transformPositionInverse(player.position());
                push(ship, point, new Vec3(0, -impulse, 0));
                return;
            }
        }
    }

    /** A player in the air on a rope pulls the ship it is hooked to toward them. */
    static void hang(ServerPlayer player, double impulse) {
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

    private static void findMethods(SubLevelAccess ship, Vector3d vector) throws ReflectiveOperationException {
        Class<?> type = Class.forName("dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle");
        Method of = null;
        Method apply = null;
        for (Method m : type.getMethods()) {
            Class<?>[] args = m.getParameterTypes();
            if (m.getName().equals("of") && Modifier.isStatic(m.getModifiers())
                    && args.length == 1 && args[0].isInstance(ship)) {
                of = m;
            } else if (m.getName().equals("applyImpulseAtPoint") && args.length == 2
                    && args[0].isInstance(vector) && args[1].isInstance(vector)) {
                apply = m;
            }
        }
        if (of == null || apply == null) {
            throw new NoSuchMethodException("RigidBodyHandle.of / applyImpulseAtPoint");
        }
        applyImpulse = apply;
        handleOf = of;
    }

    /** point is in the ship's own block space; impulse is in world directions. */
    private static void push(SubLevelAccess ship, Vec3 point, Vec3 impulse) {
        try {
            Vector3d at = new Vector3d(point.x, point.y, point.z);
            // Sable wants the direction in the ship's frame as well, or it gets rotated with the ship
            Vec3 local = ship.logicalPose().transformNormalInverse(impulse);
            Vector3d amount = new Vector3d(local.x, local.y, local.z);
            if (handleOf == null) {
                findMethods(ship, at);
            }
            Object handle = handleOf.invoke(null, ship);
            if (handle != null) {
                applyImpulse.invoke(handle, at, amount);
            }
        } catch (Throwable t) {
            broken = true; // log once instead of every tick
            FoxxBoyysMovementMechanics.LOGGER.warn("Couldn't apply player weight to Sable ships; turning it off", t);
        }
    }
}
