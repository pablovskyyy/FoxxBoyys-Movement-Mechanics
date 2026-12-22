package net.foxxboyy.movementmechanics;

import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Everything that touches Sable Companion. Only call this when SableCompat.LOADED is true. */
final class SableBridge {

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

        // The world box as a rotated box in ship space, given by its three half edges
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

    /** Separating axis test between a block's box and a rotated box. */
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
