package net.foxxboyy.movementmechanics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class FbaniAnimation {
    public static final String EXTENSION = ".fbani";

    public static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "tool", "off_tool"};

    /** The same parts as files write them. PARTS holds the long names, which old files use. */
    private static final String[] SHORT_PARTS = {"h", "b", "ra", "la", "rl", "ll", "t", "ot"};
    public static final int CHANNELS = 6;
    public static final int POSE_SIZE = PARTS.length * CHANNELS;
    public static final int MAX_TICK = 128;

    public static final float MAX_MOVE = 32.0F;

    public static final int TOOL = 6;
    /** What the other hand holds. */
    public static final int OFF_TOOL = 7;

    /** A bit for every part: a key with this mask is on every layer. */
    public static final int ALL_PARTS = (1 << PARTS.length) - 1;

    public static int partner(int part) {
        return part >= 2 && part < PARTS.length ? part ^ 1 : -1;
    }

    public static float mirrored(int channel, float value) {
        return channel >= 1 && channel <= 3 && value != 0.0F ? -value : value;
    }

    public static void mirror(float[] pose) {
        for (int part = 0; part < PARTS.length; part++) {
            int other = partner(part) < 0 ? part : partner(part);
            if (other < part) {
                continue;
            }
            for (int c = 0; c < CHANNELS; c++) {
                float mine = pose[part * CHANNELS + c];
                float theirs = pose[other * CHANNELS + c];
                pose[part * CHANNELS + c] = mirrored(c, theirs);
                pose[other * CHANNELS + c] = mirrored(c, mine);
            }
        }
    }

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
            mask |= 0b1101;
        }
        return mask;
    }

    public static boolean isAngle(int index) {
        return index % CHANNELS < 3;
    }

    public static float limit(int index, float value) {
        if (!isAngle(index)) {
            return Math.max(-MAX_MOVE, Math.min(MAX_MOVE, value));
        }

        return (Math.round(value % 360.0F * 100.0F) % 36000) / 100.0F;
    }

    public static final class Key {
        public int tick;
        public final float[] pose;
        /** A bit for each part that has a key at this tick. The pose of the others is left at zero. */
        public int parts;

        Key(int tick, float[] pose, int parts) {
            this.tick = tick;
            this.pose = pose;
            this.parts = parts;
        }

        public boolean has(int part) {
            return (parts & 1 << part) != 0;
        }
    }

    private final ArrayList<Key> keys = new ArrayList<>();

    public final float[] sway = new float[PARTS.length];
    public static final float MAX_SWAY = 2.0F;

    public float speed = 1.0F;
    public static final float MIN_SPEED = 0.1F;
    public static final float MAX_SPEED = 4.0F;

    public boolean ownLean;

    /** As an emote, the player can walk and jump while it plays. */
    public boolean canMove;

    /** Looping points as set: it plays from 0, then repeats between them. An end of -1 is the last key. */
    public int loopFrom = 0;
    public int loopTo = -1;

    public int loopEnd() {
        return loopTo > 0 && loopTo < lastTick() ? loopTo : lastTick();
    }

    public int loopStart() {
        return loopFrom < loopEnd() ? loopFrom : 0;
    }

    /** Where the animation is after playing this long: the lead-in once, then round the loop. */
    public float looped(double ticks) {
        return ticks >= 0 && ticks < loopEnd() ? (float) ticks : cycled(ticks - loopStart());
    }

    /** The same without the lead-in, for movements that can run backwards. */
    public float cycled(double ticks) {
        int start = loopStart();
        double span = loopEnd() - start;
        if (span <= 0) {
            return 0.0F;
        }
        return (float) (start + (ticks % span + span) % span);
    }

    public List<Key> keys() {
        return keys;
    }

    public int lastTick() {
        return keys.isEmpty() ? 0 : keys.get(keys.size() - 1).tick;
    }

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

    /** Each part is its own layer: it moves only between the keys that hold it. */
    public void sample(float time, float[] out) {
        int size = keys.size();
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
        for (int part = 0; part < PARTS.length; part++) {
            int earlier = low - 1;
            while (earlier >= 0 && !keys.get(earlier).has(part)) {
                earlier--;
            }
            int later = low;
            while (later < size && !keys.get(later).has(part)) {
                later++;
            }
            int from = part * CHANNELS;
            if (earlier < 0 || later >= size) {
                int only = earlier >= 0 ? earlier : later;
                if (only >= 0 && only < size) {
                    System.arraycopy(keys.get(only).pose, from, out, from, CHANNELS);
                } else {
                    java.util.Arrays.fill(out, from, from + CHANNELS, 0.0F);
                }
                continue;
            }
            Key before = keys.get(earlier);
            Key after = keys.get(later);
            float f = (time - before.tick) / (after.tick - before.tick);
            for (int i = from; i < from + CHANNELS; i++) {
                float change = after.pose[i] - before.pose[i];
                boolean angle = isAngle(i);
                if (angle && (change > 180.0F || change < -180.0F)) {
                    change -= Math.round(change / 360.0F) * 360.0F;
                }
                float value = before.pose[i] + change * f;
                out[i] = angle ? value % 360.0F : value;
            }
        }
    }

    /** The key at this tick with every part on it. */
    public Key keyAt(int tick) {
        return keyAt(tick, ALL_PARTS);
    }

    /** The key at this tick with at least these parts on it. Parts added keep the pose they had there. */
    public Key keyAt(int tick, int mask) {
        float[] now = new float[POSE_SIZE];
        sample(tick, now);
        int index = find(tick);
        Key key;
        if (index >= 0) {
            key = keys.get(index);
        } else {
            key = new Key(tick, new float[POSE_SIZE], 0);
            keys.add(-index - 1, key);
        }
        for (int part = 0; part < PARTS.length; part++) {
            if ((mask & 1 << part) != 0 && !key.has(part)) {
                System.arraycopy(now, part * CHANNELS, key.pose, part * CHANNELS, CHANNELS);
            }
        }
        key.parts |= mask;
        return key;
    }

    /** The parts in the mask that have a key at this tick. */
    public int keyed(int tick, int mask) {
        int index = find(tick);
        return index < 0 ? 0 : keys.get(index).parts & mask;
    }

    /** Takes these parts' keys off a tick. The last key of the animation stays. */
    public boolean remove(int tick, int mask) {
        int found = keyed(tick, mask);
        if (found == 0) {
            return false;
        }
        int index = find(tick);
        Key key = keys.get(index);
        if (key.parts == found) {
            if (keys.size() == 1) {
                return false;
            }
            keys.remove(index);
            return true;
        }
        key.parts &= ~found;
        for (int part = 0; part < PARTS.length; part++) {
            if ((found & 1 << part) != 0) {
                java.util.Arrays.fill(key.pose, part * CHANNELS, (part + 1) * CHANNELS, 0.0F);
            }
        }
        return true;
    }

    /** Moves these parts' keys from one tick to another, unless one of them already has a key there. */
    public boolean move(int from, int to, int mask) {
        int moving = keyed(from, mask);
        if (moving == 0 || to < 0 || to > MAX_TICK || keyed(to, moving) != 0) {
            return false;
        }
        float[] held = keys.get(find(from)).pose.clone();
        Key target = keyAt(to, moving);
        for (int part = 0; part < PARTS.length; part++) {
            if ((moving & 1 << part) != 0) {
                System.arraycopy(held, part * CHANNELS, target.pose, part * CHANNELS, CHANNELS);
            }
        }
        // The new key is already in, so this is never the last one
        remove(from, moving);
        return true;
    }

    /** Moves the chosen keys (tick to parts) together, only if every one of them has a free place to land. */
    public boolean shift(java.util.Map<Integer, Integer> chosen, int by, int end) {
        for (var entry : chosen.entrySet()) {
            int to = entry.getKey() + by;
            // A key in the way is fine if it is moving too
            if (to < 0 || to > end || (keyed(to, entry.getValue()) & ~chosen.getOrDefault(to, 0)) != 0) {
                return false;
            }
        }
        java.util.Map<Integer, float[]> held = new java.util.HashMap<>();
        for (int tick : chosen.keySet()) {
            held.put(tick, keys.get(find(tick)).pose.clone());
        }
        for (var entry : chosen.entrySet()) {
            Key key = keys.get(find(entry.getKey()));
            key.parts &= ~entry.getValue();
            for (int part = 0; part < PARTS.length; part++) {
                if ((entry.getValue() & 1 << part) != 0) {
                    java.util.Arrays.fill(key.pose, part * CHANNELS, (part + 1) * CHANNELS, 0.0F);
                }
            }
        }
        for (var entry : chosen.entrySet()) {
            Key target = keyAt(entry.getKey() + by, entry.getValue());
            for (int part = 0; part < PARTS.length; part++) {
                if ((entry.getValue() & 1 << part) != 0) {
                    System.arraycopy(held.get(entry.getKey()), part * CHANNELS, target.pose, part * CHANNELS,
                            CHANNELS);
                }
            }
        }
        keys.removeIf(key -> key.parts == 0);
        return true;
    }

    /**
     * Files without layers key every part at every tick. Parts that never leave rest are taken off,
     * which plays the same and leaves their rows empty in the editor.
     */
    public void trimLayers() {
        int used = 0;
        for (Key key : keys) {
            if (key.parts != ALL_PARTS) {
                return;
            }
            for (int i = 0; i < POSE_SIZE; i++) {
                if (Math.round(key.pose[i] * 100.0F) != 0) {
                    used |= 1 << (i / CHANNELS);
                }
            }
        }
        if (used != 0) {
            for (Key key : keys) {
                key.parts = used;
            }
        }
    }

    /** The same animation with left and right swapped. */
    FbaniAnimation mirrored() {
        FbaniAnimation flipped = copy();
        for (Key key : flipped.keys) {
            mirror(key.pose);
            int parts = 0;
            for (int part = 0; part < PARTS.length; part++) {
                if (key.has(part)) {
                    int other = partner(part);
                    parts |= 1 << (other < 0 ? part : other);
                }
            }
            key.parts = parts;
        }
        for (int part = 0; part < PARTS.length; part++) {
            flipped.sway[part] = sway[partner(part) < 0 ? part : partner(part)];
        }
        return flipped;
    }

    public FbaniAnimation copy() {
        FbaniAnimation copy = new FbaniAnimation();
        System.arraycopy(sway, 0, copy.sway, 0, sway.length);
        copy.speed = speed;
        copy.ownLean = ownLean;
        copy.canMove = canMove;
        copy.loopFrom = loopFrom;
        copy.loopTo = loopTo;
        copy.keys.ensureCapacity(keys.size());
        for (Key key : keys) {
            copy.keys.add(new Key(key.tick, key.pose.clone(), key.parts));
        }
        return copy;
    }

    public String write() {
        StringBuilder out = new StringBuilder(keys.size() * 96);
        out.append(canMove ? "m=1\n" : "m=0\n");
        if (Math.round(speed * 100.0F) != 100) {
            out.append("s ").append(number(speed)).append('\n');
        }
        if (ownLean) {
            out.append("lo\n");
        }
        if (loopFrom > 0 || loopTo > 0) {
            out.append("lp ").append(loopFrom).append(' ').append(loopTo).append('\n');
        }
        for (int part = 0; part < PARTS.length; part++) {
            if (sway[part] > 0.0F) {
                out.append("w ").append(SHORT_PARTS[part]).append(' ').append(number(sway[part])).append('\n');
            }
        }
        // "layers" is only needed when the keys differ in which parts they hold
        int used = 0;
        for (Key key : keys) {
            used |= key.parts;
        }
        boolean layered = false;
        for (Key key : keys) {
            layered |= key.parts != used;
        }
        if (layered) {
            out.append("layers\n");
        }
        for (Key key : keys) {
            out.append('k').append(key.tick).append('\n');
            for (int part = 0; part < PARTS.length; part++) {
                int base = part * CHANNELS;
                boolean atRest = true;
                for (int i = 0; i < CHANNELS; i++) {
                    atRest &= Math.round(key.pose[base + i] * 100.0F) == 0;
                }
                if (layered ? !key.has(part) : atRest) {
                    continue;
                }
                out.append(SHORT_PARTS[part]);
                for (int i = 0; i < CHANNELS; i++) {
                    out.append(' ').append(number(key.pose[base + i]));
                }
                out.append('\n');
            }
        }
        return out.toString();
    }

    public static String number(float value) {
        int hundredths = Math.round(value * 100.0F);
        if (hundredths % 100 == 0) {
            return Integer.toString(hundredths / 100);
        }
        String text = Float.toString(hundredths / 100.0F);
        return text.indexOf('E') < 0 ? text : new java.math.BigDecimal(text).toPlainString();
    }

    /** The part with this short or long name, or -1. */
    private static int partNamed(String name) {
        for (int part = 0; part < PARTS.length; part++) {
            if (SHORT_PARTS[part].equals(name) || PARTS[part].equals(name)) {
                return part;
            }
        }
        return -1;
    }

    /** Reads both the short format and the old one with whole words. */
    public static FbaniAnimation parse(String text) throws IOException {
        FbaniAnimation animation = new FbaniAnimation();
        Key key = null;
        boolean layered = false;
        int number = 0;
        for (String line : (Iterable<String>) text.lines()::iterator) {
            number++;
            line = line.strip();
            if (number == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            String[] words = line.split("\\s+");
            try {
                if (words.length == 1 && words[0].equals("layers") && key == null) {
                    layered = true;
                    continue;
                }
                if (words.length == 1 && (words[0].equals("m=0") || words[0].equals("m=1"))) {
                    animation.canMove = words[0].equals("m=1");
                    continue;
                }
                if (words[0].equals("speed_reactive")) {
                    continue;
                }
                if (words.length == 1 && words[0].equals("lo")
                        || words.length == 2 && words[0].equals("lean") && words[1].equals("off")) {
                    animation.ownLean = true;
                    continue;
                }
                if (words.length == 3 && words[0].equals("lp")) {
                    animation.loopFrom = Math.max(0, Math.min(MAX_TICK, Integer.parseInt(words[1])));
                    animation.loopTo = Math.max(-1, Math.min(MAX_TICK, Integer.parseInt(words[2])));
                    continue;
                }
                if (words.length == 2 && (words[0].equals("s") || words[0].equals("speed"))) {
                    float speed = Float.parseFloat(words[1]);
                    if (!Float.isFinite(speed)) {
                        throw new IOException("Line " + number + ": not a finite number");
                    }
                    animation.speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
                    continue;
                }
                if ((words.length == 2 || words.length == 3)
                        && (words[0].equals("w") || words[0].equals("sway"))) {
                    int swaying = partNamed(words[1]);
                    if (swaying < 0) {
                        throw new IOException("Line " + number + ": unknown part");
                    }
                    float amount = words.length == 3 ? Float.parseFloat(words[2]) : 1.0F;
                    animation.sway[swaying] = Float.isFinite(amount)
                            ? Math.max(0.0F, Math.min(MAX_SWAY, amount)) : 0.0F;
                    continue;
                }
                // "k3", or "key 3" in old files
                boolean shortKey = words.length == 1 && words[0].matches("k\\d+");
                if (shortKey || words[0].equals("key")) {
                    int tick = Integer.parseInt(shortKey ? words[0].substring(1) : words[1]);
                    if (!shortKey && words.length != 2 || tick < 0 || tick > MAX_TICK || animation.find(tick) >= 0) {
                        throw new IOException("Line " + number + ": key times are 0 to " + MAX_TICK + ", once each");
                    }
                    key = new Key(tick, new float[POSE_SIZE], layered ? 0 : ALL_PARTS);
                    animation.keys.add(-animation.find(tick) - 1, key);
                    continue;
                }
                int part = partNamed(words[0]);
                if (part < 0 || key == null || words.length != 1 + CHANNELS) {
                    throw new IOException("Line " + number + ": expected a part and 6 numbers under a key");
                }
                key.parts |= 1 << part;
                for (int i = 0; i < CHANNELS; i++) {
                    float value = Float.parseFloat(words[i + 1]);
                    if (!Float.isFinite(value)) {
                        throw new IOException("Line " + number + ": not a finite number");
                    }
                    int index = part * CHANNELS + i;
                    key.pose[index] = limit(index, value);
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

    public static String fileName(String name) {
        String clean = name.strip();
        if (clean.toLowerCase(java.util.Locale.ROOT).endsWith(EXTENSION)) {
            clean = clean.substring(0, clean.length() - EXTENSION.length());
        }
        clean = clean.replaceAll("[^\\p{L}\\p{N} _.()-]", "_").strip();
        if (clean.isEmpty() || clean.startsWith(".")) {
            clean = "animation" + clean;
        }

        if (clean.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) {
            clean = "_" + clean;
        }
        return clean + EXTENSION;
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());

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
