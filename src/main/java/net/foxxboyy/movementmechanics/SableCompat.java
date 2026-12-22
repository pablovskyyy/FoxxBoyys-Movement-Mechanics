package net.foxxboyy.movementmechanics;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/**
 * The way into Sable. Without Sable every method behaves like plain vanilla.
 * This class must not mention any Sable type: on Minecraft 1.21 there is no Sable Companion, and
 * only SableBridge (never loaded then) may refer to it.
 *
 * "Raw" positions are what block raycasts return: for blocks on a sub-level (ship) they are
 * far-away plot coordinates that stay fixed to the ship. "World" positions are where things
 * actually appear.
 */
final class SableCompat {

    static final boolean LOADED = ModList.get().isLoaded("sable");

    /** The world itself (ship == null) or one ship's local block space. */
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

    /** True for a ship position whose ship has been removed or unloaded. */
    static boolean isOrphaned(Level level, Vec3 raw) {
        return LOADED && SableBridge.isOrphaned(level, raw);
    }

    static Vec3 toWorld(Level level, Vec3 raw) {
        return LOADED ? SableBridge.toWorld(level, raw) : raw;
    }

    /** Like toWorld, but interpolated between ticks for smooth rendering. */
    static Vec3 toRender(Level level, Vec3 raw, float partial) {
        return LOADED ? SableBridge.toRender(level, raw, partial) : raw;
    }

    /** The world plus every ship whose bounds touch the given world-space box. */
    static List<Space> spaces(Level level, AABB bounds) {
        List<Space> spaces = new ArrayList<>();
        spaces.add(new Space(null));
        if (LOADED) {
            SableBridge.addShips(spaces, level, bounds);
        }
        return spaces;
    }

    /** Level#noCollision that also sees the blocks of (possibly rotated) ships. */
    static boolean noCollision(Entity entity, AABB box) {
        return entity.level().noCollision(entity, box)
                && (!LOADED || SableBridge.noShipCollision(entity, box));
    }
}
