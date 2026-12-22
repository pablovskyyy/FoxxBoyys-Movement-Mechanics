package net.foxxboyy.movementmechanics;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Plays the converted Roblox animations. Every client picks them from synced player state. */
public final class RobloxAnimations {

    public enum Part { TORSO, HEAD, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    /** Rotation and offset in pixels, relative to the parent joint. */
    /** Shared, because values() copies the array on every call. Don't modify. */
    public static final Part[] PARTS = Part.values();

    public record Sample(Quaternionf rotation, Vector3f offset) {}

    private record Key(float time, Sample sample) {}

    public static final class Clip {
        private final float length;
        private final boolean loop;
        private final Map<Part, List<Key>> tracks = new EnumMap<>(Part.class);

        private Clip(RobloxAnimationData.Source source) {
            length = source.length();
            loop = source.loop();
            for (String track : source.tracks().split("\\|")) {
                int colon = track.indexOf(':');
                List<Key> keys = new ArrayList<>();
                for (String key : track.substring(colon + 1).split(";")) {
                    String[] n = key.split(",");
                    float[] v = new float[n.length];
                    for (int i = 0; i < n.length; i++) {
                        v[i] = Float.parseFloat(n[i]);
                    }
                    keys.add(new Key(v[0], new Sample(
                            new Quaternionf(v[1], v[2], v[3], v[4]).normalize(),
                            new Vector3f(v[5], v[6], v[7]))));
                }
                tracks.put(Part.valueOf(track.substring(0, colon)), keys);
            }
        }

        public float length() {
            return length;
        }

        /** Whether it poses the whole body, as opposed to only the parts it lists. */
        public boolean fullBody() {
            return tracks.containsKey(Part.TORSO);
        }

        /** Null if this clip doesn't move the part. */
        public Sample sample(Part part, float seconds) {
            List<Key> keys = tracks.get(part);
            if (keys == null) {
                return null;
            }
            float t = loop ? ((seconds % length) + length) % length : Math.max(0, Math.min(seconds, length));
            // First key at or after t
            int low = 0;
            int high = keys.size() - 1;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (keys.get(mid).time() < t) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
            Key after = keys.get(low);
            Key before = keys.get(Math.max(0, low - 1));
            float span = after.time() - before.time();
            float f = span <= 0 ? 1 : Math.max(0, Math.min(1, (t - before.time()) / span));
            return new Sample(
                    new Quaternionf(before.sample().rotation()).slerp(after.sample().rotation(), f),
                    new Vector3f(before.sample().offset()).lerp(after.sample().offset(), f));
        }
    }

    public static final Clip WALK = new Clip(RobloxAnimationData.WALK);
    public static final Clip RUN = new Clip(RobloxAnimationData.RUN);
    public static final Clip JUMP = new Clip(RobloxAnimationData.JUMP);
    public static final Clip FALL = new Clip(RobloxAnimationData.FALL);
    public static final Clip CRAWL = new Clip(RobloxAnimationData.CRAWL);
    public static final Clip AXE_SWING = new Clip(RobloxAnimationData.AXE_SWING);
    public static final Clip FLASHLIGHT = new Clip(RobloxAnimationData.FLASHLIGHT);

    private static final Map<Player, Float> AXE_STARTS = new WeakHashMap<>();

    private RobloxAnimations() {}

    /** Seconds into the axe swing, or -1. A swing plays to the end even though vanilla's is shorter. */
    public static float axeSwingTime(Player player, float age) {
        Float start = AXE_STARTS.get(player);
        float time = start == null ? -1 : (age - start) / 20.0F;
        if (time < 0 || time > AXE_SWING.length()) {
            time = -1;
            if (player.swinging && player.getMainHandItem().getItem() instanceof AxeItem) {
                AXE_STARTS.put(player, age);
                time = 0;
            }
        }
        return time;
    }
}
