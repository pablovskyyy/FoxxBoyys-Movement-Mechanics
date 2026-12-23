package net.foxxboyy.movementmechanics;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3d;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;

public final class SableCompat {
    static final boolean LOADED = ModList.get().isLoaded("sable");

    record Space(Object ship) {
        Vec3 point(Vec3 world) {
            return ship == null ? world : SableBridge.localPoint(ship, world);
        }

        Vec3 direction(Vec3 world) {
            return ship == null ? world : SableBridge.localDirection(ship, world);
        }
    }

    private SableCompat() {}

    static boolean onSubLevel(Level level, Vec3 raw) {
        return LOADED && SableBridge.onSubLevel(level, raw);
    }

    static boolean isOrphaned(Level level, Vec3 raw) {
        return LOADED && SableBridge.isOrphaned(level, raw);
    }

    static Vec3 toWorld(Level level, Vec3 raw) {
        return LOADED ? SableBridge.toWorld(level, raw) : raw;
    }

    static Vec3 toRender(Level level, Vec3 raw, float partial) {
        return LOADED ? SableBridge.toRender(level, raw, partial) : raw;
    }

    static List<Space> spaces(Level level, AABB bounds) {
        List<Space> spaces = new ArrayList<>();
        spaces.add(new Space(null));
        if (LOADED) {
            SableBridge.addShips(spaces, level, bounds);
        }
        return spaces;
    }

    static boolean noCollision(Entity entity, AABB box) {
        return entity.level().noCollision(entity, box)
                && (!LOADED || SableBridge.noShipCollision(entity, box));
    }

    static final class SableBridge {
        private SableBridge() {}

        static Vec3 localPoint(Object ship, Vec3 world) {
            return ((SubLevelAccess) ship).logicalPose().transformPositionInverse(world);
        }

        static Vec3 localDirection(Object ship, Vec3 world) {
            return ((SubLevelAccess) ship).logicalPose().transformNormalInverse(world);
        }

        static boolean onSubLevel(Level level, Vec3 raw) {
            return SableCompanion.INSTANCE.getContaining(level, raw) != null;
        }

        static boolean isOrphaned(Level level, Vec3 raw) {
            return SableCompanion.INSTANCE.isInPlotGrid(level, raw)
                    && SableCompanion.INSTANCE.getContaining(level, raw) == null;
        }

        static Vec3 toWorld(Level level, Vec3 raw) {
            return SableCompanion.INSTANCE.projectOutOfSubLevel(level, raw);
        }

        static Vec3 toRender(Level level, Vec3 raw, float partial) {
            if (SableCompanion.INSTANCE.getContaining(level, raw) instanceof ClientSubLevelAccess ship) {
                return ship.renderPose(partial).transformPosition(raw);
            }
            return toWorld(level, raw);
        }

        static void addShips(List<SableCompat.Space> spaces, Level level, AABB bounds) {
            for (SubLevelAccess ship : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(bounds))) {
                spaces.add(new SableCompat.Space(ship));
            }
        }

        static boolean noShipCollision(Entity entity, AABB box) {
            Level level = entity.level();
            for (SubLevelAccess ship : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(box))) {
                if (hitsShip(level, entity, box, ship.logicalPose())) {
                    return false;
                }
            }
            return true;
        }

        static boolean hitsShip(Level level, Entity entity, AABB box, Pose3dc pose) {
            Vec3 center = box.getCenter();
            Vec3 local = pose.transformPositionInverse(center);

            Vec3[] half = {
                    pose.transformPositionInverse(center.add(box.getXsize() / 2, 0, 0)).subtract(local),
                    pose.transformPositionInverse(center.add(0, box.getYsize() / 2, 0)).subtract(local),
                    pose.transformPositionInverse(center.add(0, 0, box.getZsize() / 2)).subtract(local)
            };

            double rx = Math.abs(half[0].x) + Math.abs(half[1].x) + Math.abs(half[2].x);
            double ry = Math.abs(half[0].y) + Math.abs(half[1].y) + Math.abs(half[2].y);
            double rz = Math.abs(half[0].z) + Math.abs(half[1].z) + Math.abs(half[2].z);
            AABB around = new AABB(local.x - rx, local.y - ry, local.z - rz,
                    local.x + rx, local.y + ry, local.z + rz);

            for (VoxelShape shape : level.getBlockCollisions(entity, around)) {
                for (AABB block : shape.toAabbs()) {
                    if (overlaps(block, local, half)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean overlaps(AABB block, Vec3 center, Vec3[] half) {
            Vec3[] blockAxes = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
            Vec3 offset = center.subtract(block.getCenter());

            List<Vec3> axes = new ArrayList<>(15);
            for (int i = 0; i < 3; i++) {
                axes.add(blockAxes[i]);
                axes.add(half[i].normalize());
                for (Vec3 edge : half) {
                    axes.add(blockAxes[i].cross(edge));
                }
            }

            for (Vec3 axis : axes) {
                if (axis.lengthSqr() < 1.0E-10) {
                    continue;
                }
                double blockReach = (Math.abs(axis.x) * block.getXsize()
                        + Math.abs(axis.y) * block.getYsize()
                        + Math.abs(axis.z) * block.getZsize()) / 2;
                double boxReach = Math.abs(axis.dot(half[0]))
                        + Math.abs(axis.dot(half[1]))
                        + Math.abs(axis.dot(half[2]));

                if (Math.abs(axis.dot(offset)) >= blockReach + boxReach - 1.0E-7) {
                    return false;
                }
            }
            return true;
        }
    }

    static final class SableShipWeight {
        private static final double MAX_ROPE_SQ = 100.0 * 100.0;

        static boolean broken = false;
        private static Method handleOf;
        private static Method applyImpulse;

        private SableShipWeight() {}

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

        static void hang(ServerPlayer player, double impulse) {
            GrapplePackets.GrappleRopePacket rope = GrapplePackets.GrappleRopePacket.activeRope(player.getUUID());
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

        private static void push(SubLevelAccess ship, Vec3 point, Vec3 impulse) {
            try {
                Vector3d at = new Vector3d(point.x, point.y, point.z);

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
                broken = true;
                FoxxBoyysMovementMechanics.LOGGER.warn("Couldn't apply player weight to Sable ships; turning it off", t);
            }
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics")
    public static final class ShipWeight {
        private static final double GRAVITY = 11.0;
        private static final double TICK = 1.0 / 20.0;

        private ShipWeight() {}

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post event) {
            if (!SableCompat.LOADED || SableShipWeight.broken || !Config.SPEC.isLoaded()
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
                    SableShipWeight.stand(player, impulse);
                } else {
                    SableShipWeight.hang(player, impulse);
                }
            }
        }
    }
}
