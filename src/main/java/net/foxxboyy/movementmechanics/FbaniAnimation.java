package net.foxxboyy.movementmechanics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * A keyframed limb animation, and the .fbani text format it is stored in. No Minecraft imports.
 *
 * <pre>
 * key 0
 * key 10
 * right_arm -90 0 0 0 0 6
 * </pre>
 *
 * "key" gives the time in ticks (20 a second). Each line under it is a part, three angles in
 * degrees (x y z) and a move in pixels (right up forward), both measured from the rest pose.
 * The extra part "tool" is the held item, measured from its usual place in the hand.
 * A part that isn't listed is at rest. Values are interpolated linearly between keys, and angles
 * turn the short way round. A full spin needs keys less than 180 degrees apart.
 */
public final class FbaniAnimation {

    public static final String EXTENSION = ".fbani";

    /** Order matters: it is the order of the parts inside a pose array. */
    public static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "tool"};
    /** x, y, z angles, then right, up, forward. */
    public static final int CHANNELS = 6;
    public static final int POSE_SIZE = PARTS.length * CHANNELS;
    public static final int MAX_TICK = 40; // two seconds
    /** Furthest a part can move from its place along each axis, in pixels (16 = 1 block). */
    public static final float MAX_MOVE = 32.0F;

    /**
     * The held item. Its turn and move are measured from where it normally sits in the hand, so it
     * follows the arm and these go on top. It turns about the grip.
     */
    public static final int TOOL = 6;

    /** The limb on the other side, or -1 for the head, body and tool. */
    public static int partner(int part) {
        return part >= 2 && part < TOOL ? part ^ 1 : -1;
    }

    /** A channel's value as seen in a mirror: y and z turns and sideways moves flip. */
    public static float mirrored(int channel, float value) {
        return channel >= 1 && channel <= 3 && value != 0.0F ? -value : value;
    }

    /** Flips a whole pose left to right, in place. */
    public static void mirror(float[] pose) {
        for (int part = 0; part < PARTS.length; part++) {
            int other = partner(part) < 0 ? part : partner(part);
            if (other < part) {
                continue; // done along with its partner
            }
            for (int c = 0; c < CHANNELS; c++) {
                float mine = pose[part * CHANNELS + c];
                float theirs = pose[other * CHANNELS + c];
                pose[part * CHANNELS + c] = mirrored(c, theirs);
                pose[other * CHANNELS + c] = mirrored(c, mine);
            }
        }
    }

    /**
     * Which parts this animation does anything with, one bit each in PARTS order. Moving the body
     * carries the head and arms along, so it counts for them too.
     */
    public int movedParts() {
        int mask = 0;
        for (Key key : keys) {
            for (int i = 0; i < POSE_SIZE; i++) {
                if (Math.round(key.pose[i] * 100.0F) != 0) {
                    mask |= 1 << (i / CHANNELS);
                }
            }
        }
        for (int part = 0; part < PARTS.length; part++) {
            if (sway[part] > 0.0F) {
                mask |= 1 << part;
            }
        }
        if ((mask & 0b10) != 0) {
            mask |= 0b1101; // head and both arms
        }
        return mask;
    }

    public static boolean isAngle(int index) {
        return index % CHANNELS < 3;
    }

    /** Keeps a value legal: angles start again at 0 on reaching 360, moves stop at MAX_MOVE. */
    public static float limit(int index, float value) {
        if (!isAngle(index)) {
            return Math.max(-MAX_MOVE, Math.min(MAX_MOVE, value));
        }
        // Rounded first, so 359.999 can't be written out as 360
        return (Math.round(value % 360.0F * 100.0F) % 36000) / 100.0F;
    }

    public static final class Key {
        public int tick;
        public final float[] pose;

        Key(int tick, float[] pose) {
            this.tick = tick;
            this.pose = pose;
        }
    }

    /** Always sorted by tick, never two on the same one. */
    private final ArrayList<Key> keys = new ArrayList<>();

    /** For each part: how much it trails behind the way the player is moving. 0 = not at all, 1 = 100%. */
    public final float[] sway = new float[PARTS.length];
    public static final float MAX_SWAY = 2.0F;

    /** Playback speed. The keys stay where they are, so any value works. */
    public float speed = 1.0F;
    public static final float MIN_SPEED = 0.1F;
    public static final float MAX_SPEED = 4.0F;

    /** "lean off": a slide that leans and lowers the body by itself, so the game shouldn't as well. */
    public boolean ownLean;

    public List<Key> keys() {
        return keys;
    }

    public int lastTick() {
        return keys.isEmpty() ? 0 : keys.get(keys.size() - 1).tick;
    }

    /** Index of the key on this tick, or -(insertion point) - 1. */
    public int find(int tick) {
        int low = 0;
        int high = keys.size() - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int at = keys.get(mid).tick;
            if (at < tick) {
                low = mid + 1;
            } else if (at > tick) {
                high = mid - 1;
            } else {
                return mid;
            }
        }
        return -low - 1;
    }

    /** Writes the pose at this time into out, which must hold POSE_SIZE floats. Doesn't allocate. */
    public void sample(float time, float[] out) {
        int size = keys.size();
        if (size == 0) {
            java.util.Arrays.fill(out, 0.0F);
            return;
        }
        // First key after time
        int low = 0;
        int high = size;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (keys.get(mid).tick <= time) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        if (low == 0 || low == size) {
            System.arraycopy(keys.get(low == 0 ? 0 : size - 1).pose, 0, out, 0, POSE_SIZE);
            return;
        }
        Key before = keys.get(low - 1);
        Key after = keys.get(low);
        float f = (time - before.tick) / (after.tick - before.tick);
        for (int i = 0; i < POSE_SIZE; i++) {
            float change = after.pose[i] - before.pose[i];
            boolean angle = isAngle(i);
            if (angle && (change > 180.0F || change < -180.0F)) {
                change -= Math.round(change / 360.0F) * 360.0F; // the short way round
            }
            float value = before.pose[i] + change * f;
            out[i] = angle ? value % 360.0F : value;
        }
    }

    /** The key on this tick, made from the current motion if there isn't one. */
    public Key keyAt(int tick) {
        int index = find(tick);
        if (index >= 0) {
            return keys.get(index);
        }
        float[] pose = new float[POSE_SIZE];
        sample(tick, pose);
        Key key = new Key(tick, pose);
        keys.add(-index - 1, key);
        return key;
    }

    public boolean remove(int tick) {
        int index = find(tick);
        if (index < 0) {
            return false;
        }
        keys.remove(index);
        return true;
    }

    /** False if there is no key to move, or the destination is taken. */
    public boolean move(int from, int to) {
        int index = find(from);
        if (index < 0 || find(to) >= 0 || to < 0 || to > MAX_TICK) {
            return false;
        }
        Key key = keys.remove(index);
        key.tick = to;
        keys.add(-find(to) - 1, key);
        return true;
    }

    /**
     * Multiplies every key time, so below 1 is faster. Changes nothing and returns false if two
     * keys would land on the same tick or one would pass MAX_TICK.
     */
    public boolean retime(float factor) {
        int previous = -1;
        for (Key key : keys) {
            int tick = Math.round(key.tick * factor);
            if (tick <= previous || tick > MAX_TICK) {
                return false;
            }
            previous = tick;
        }
        for (Key key : keys) {
            key.tick = Math.round(key.tick * factor);
        }
        return true;
    }

    public FbaniAnimation copy() {
        FbaniAnimation copy = new FbaniAnimation();
        System.arraycopy(sway, 0, copy.sway, 0, sway.length);
        copy.speed = speed;
        copy.ownLean = ownLean;
        copy.keys.ensureCapacity(keys.size());
        for (Key key : keys) {
            copy.keys.add(new Key(key.tick, key.pose.clone()));
        }
        return copy;
    }

    // ---------------------------------------------------------------- text

    public String write() {
        StringBuilder out = new StringBuilder(keys.size() * 96);
        if (Math.round(speed * 100.0F) != 100) {
            out.append("speed ").append(number(speed)).append('\n');
        }
        if (ownLean) {
            out.append("lean off\n");
        }
        for (int part = 0; part < PARTS.length; part++) {
            if (sway[part] > 0.0F) {
                out.append("sway ").append(PARTS[part]).append(' ').append(number(sway[part])).append('\n');
            }
        }
        for (Key key : keys) {
            out.append("key ").append(key.tick).append('\n');
            for (int part = 0; part < PARTS.length; part++) {
                int base = part * CHANNELS;
                boolean atRest = true;
                for (int i = 0; i < CHANNELS; i++) {
                    atRest &= Math.round(key.pose[base + i] * 100.0F) == 0;
                }
                if (atRest) {
                    continue;
                }
                out.append(PARTS[part]);
                for (int i = 0; i < CHANNELS; i++) {
                    out.append(' ').append(number(key.pose[base + i]));
                }
                out.append('\n');
            }
        }
        return out.toString();
    }

    /** At most two decimals, with no trailing zeros. */
    public static String number(float value) {
        int hundredths = Math.round(value * 100.0F);
        if (hundredths % 100 == 0) {
            return Integer.toString(hundredths / 100);
        }
        String text = Float.toString(hundredths / 100.0F);
        return text.indexOf('E') < 0 ? text : new java.math.BigDecimal(text).toPlainString();
    }

    public static FbaniAnimation parse(String text) throws IOException {
        FbaniAnimation animation = new FbaniAnimation();
        Key key = null;
        int number = 0;
        for (String line : (Iterable<String>) text.lines()::iterator) {
            number++;
            line = line.strip();
            if (number == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1); // some text editors add this
            }
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            String[] words = line.split("\\s+");
            try {
                if (words[0].equals("speed_reactive")) {
                    continue; // from a test build: no longer used
                }
                if (words.length == 2 && words[0].equals("lean") && words[1].equals("off")) {
                    animation.ownLean = true;
                    continue;
                }
                if (words.length == 2 && words[0].equals("speed")) {
                    float speed = Float.parseFloat(words[1]);
                    if (!Float.isFinite(speed)) {
                        throw new IOException("Line " + number + ": not a finite number");
                    }
                    animation.speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
                    continue;
                }
                if ((words.length == 2 || words.length == 3) && words[0].equals("sway")) {
                    int swaying = java.util.Arrays.asList(PARTS).indexOf(words[1]);
                    if (swaying < 0) {
                        throw new IOException("Line " + number + ": unknown part");
                    }
                    float amount = words.length == 3 ? Float.parseFloat(words[2]) : 1.0F;
                    animation.sway[swaying] = Float.isFinite(amount)
                            ? Math.max(0.0F, Math.min(MAX_SWAY, amount)) : 0.0F;
                    continue;
                }
                if (words[0].equals("key")) {
                    int tick = Integer.parseInt(words[1]);
                    if (words.length != 2 || tick < 0 || tick > MAX_TICK || animation.find(tick) >= 0) {
                        throw new IOException("Line " + number + ": key times are 0 to " + MAX_TICK + ", once each");
                    }
                    key = new Key(tick, new float[POSE_SIZE]);
                    animation.keys.add(-animation.find(tick) - 1, key);
                    continue;
                }
                int part = java.util.Arrays.asList(PARTS).indexOf(words[0]);
                if (part < 0 || key == null || words.length != 1 + CHANNELS) {
                    throw new IOException("Line " + number + ": expected a part and 6 numbers under a key");
                }
                for (int i = 0; i < CHANNELS; i++) {
                    float value = Float.parseFloat(words[i + 1]);
                    if (!Float.isFinite(value)) {
                        throw new IOException("Line " + number + ": not a finite number");
                    }
                    int index = part * CHANNELS + i;
                    key.pose[index] = limit(index, value); // files can be edited by hand
                }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                throw new IOException("Line " + number + ": not a number");
            }
        }
        if (animation.keys.isEmpty()) {
            throw new IOException("No keyframes in the file");
        }
        return animation;
    }

    // ---------------------------------------------------------------- files

    /** Turns typed text into a safe file name ending in .fbani. */
    public static String fileName(String name) {
        String clean = name.strip();
        if (clean.toLowerCase(java.util.Locale.ROOT).endsWith(EXTENSION)) {
            clean = clean.substring(0, clean.length() - EXTENSION.length());
        }
        clean = clean.replaceAll("[^\\p{L}\\p{N} _.()-]", "_").strip();
        if (clean.isEmpty() || clean.startsWith(".")) {
            clean = "animation" + clean;
        }
        // Windows refuses these as file names, with any extension
        if (clean.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) {
            clean = "_" + clean;
        }
        return clean + EXTENSION;
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        // Write beside it first, so a crash can't leave half a file over a good one
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, write(), StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static FbaniAnimation load(Path file) throws IOException {
        if (Files.size(file) > 4_000_000) {
            throw new IOException("File is too big");
        }
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }
}
