package net.foxxboyy.movementmechanics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * Turns other mods' animation files into .fbani animations: Emotecraft / playerAnimator .json, and
 * Bedrock .animation.json as Blockbench and GeckoLib write it. A bent arm or leg is turned the way
 * its lower half points. Torso bends, scaling, held items and
 * Molang expressions have no .fbani equivalent. No Minecraft imports.
 */
final class AnimationImport {

    static final String EXTENSION = ".json";
    /** Emotecraft's own binary format. */
    static final String BINARY_EXTENSION = ".emotecraft";

    /** Whether this file name is something load() can read. */
    static boolean handles(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(EXTENSION) || name.endsWith(BINARY_EXTENSION);
    }

    /** One animation from a file, which can hold several. */
    record Imported(String name, FbaniAnimation animation) {}

    // The channels of a track, as playerAnimator numbers them: a position, three angles, then the
    // direction and amount of a bend. All angles are in radians
    private static final String[] CHANNELS = {"x", "y", "z", "pitch", "yaw", "roll", "axis", "bend"};
    private static final int BEND_AXIS = 6;
    private static final int BEND = 7;

    private static final String[] NAMES = {"head", "torso", "rightArm", "leftArm", "rightLeg", "leftLeg"};
    /** Where each part's pivot rests, in model pixels, in FbaniAnimation.PARTS order. */
    private static final float[][] REST = {
            {0, 0, 0}, {0, 0, 0}, {-5, 2, 0}, {5, 2, 0}, {-1.9F, 12, 0.1F}, {1.9F, 12, 0.1F}};

    private static final float HIPS = 12.0F;
    private static final float PIXELS_PER_BLOCK = 16.0F / 0.9375F;
    private static final float DEG = (float) (Math.PI / 180.0);
    private static final DoubleUnaryOperator LINEAR = t -> t;

    /** A value at a time in ticks. It can arrive as one number and leave as another. */
    private static final class Point {
        final float time;
        final float in;
        float out;
        DoubleUnaryOperator easeIn;            // for the stretch ending here, if set
        DoubleUnaryOperator easeOut = LINEAR;  // otherwise for the stretch starting here

        Point(float time, float in, float out) {
            this.time = time;
            this.in = in;
            this.out = out;
        }
    }

    /** Everything one source animation moves, before it is baked. */
    private static final class Source {
        final Map<String, List<Point>[]> parts = new HashMap<>();
        float start;
        float end;
        boolean wraps; // Emotecraft loops run from the last key round to the first

        @SuppressWarnings("unchecked")
        List<Point> track(String part, int channel) {
            List<Point>[] tracks = parts.computeIfAbsent(part, p -> new List[CHANNELS.length]);
            if (tracks[channel] == null) {
                tracks[channel] = new ArrayList<>();
            }
            return tracks[channel];
        }

        void add(String part, int channel, Point point) {
            List<Point> track = track(part, channel);
            int i = track.size();
            while (i > 0 && track.get(i - 1).time > point.time) {
                i--;
            }
            track.add(i, point);
        }
    }

    private AnimationImport() {}

    static List<Imported> load(Path file) throws IOException {
        if (Files.size(file) > 4_000_000) {
            throw new IOException("File is too big");
        }
        String fileName = file.getFileName().toString();
        String stem = fileName.substring(0, fileName.lastIndexOf('.'));
        if (stem.toLowerCase(Locale.ROOT).endsWith(".animation")) {
            stem = stem.substring(0, stem.length() - ".animation".length());
        }
        if (fileName.toLowerCase(Locale.ROOT).endsWith(BINARY_EXTENSION)) {
            FbaniAnimation baked = bake(binary(Files.readAllBytes(file)));
            baked.canMove = emotecraftAllowsMoving();
            return List.of(new Imported(stem, baked));
        }
        return parse(Files.readString(file, StandardCharsets.UTF_8), stem);
    }

    static List<Imported> parse(String text, String stem) throws IOException {
        try {
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            List<Imported> found = new ArrayList<>();
            RuntimeException unreadable = null;
            if (root.has("emote")) {
                FbaniAnimation baked = bake(emotecraft(root));
                // Not part of Emotecraft's own format, but read if a file has it
                JsonObject emote = root.getAsJsonObject("emote");
                baked.canMove = emotecraftAllowsMoving()
                        || emote.has("canMove") && emote.get("canMove").getAsBoolean();
                found.add(new Imported(stem, baked));
            } else if (root.has("animations")) {
                JsonObject animations = root.getAsJsonObject("animations");
                for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
                    String id = entry.getKey();
                    String name = animations.size() == 1 ? stem
                            : stem + " " + id.substring(id.lastIndexOf('.') + 1);
                    try {
                        FbaniAnimation baked = bake(bedrock(entry.getValue().getAsJsonObject()));
                        if (baked.movedParts() != 0) {
                            found.add(new Imported(name, baked));
                        }
                    } catch (RuntimeException e) {
                        unreadable = e; // the others may still be fine
                    }
                }
            }
            if (found.isEmpty()) {
                if (unreadable != null) {
                    throw unreadable;
                }
                throw new IOException("Not an Emotecraft or Blockbench player animation");
            }
            return found;
        } catch (RuntimeException e) {
            // Gson reports wrong shapes and bad numbers as assorted unchecked exceptions
            throw new IOException("Damaged file, or it uses Molang expressions");
        }
    }

    // ---------------------------------------------------------------- Emotecraft

    /**
     * Emotecraft's "emote stop speed" setting: raised above its default, walking no longer stops an emote.
     * It is one setting for every emote, not something stored in the emote file.
     */
    private static boolean emotecraftAllowsMoving() {
        Path config = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("emotecraft.json");
        if (!Files.exists(config)) {
            return false;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(config, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonElement value = root.has("stopthreshold") ? root.get("stopthreshold") : root.get("stopThreshold");
            return value != null && value.getAsFloat() > 0.05F;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static Source emotecraft(JsonObject root) {
        int version = root.has("version") ? root.get("version").getAsInt() : 1;
        JsonObject emote = root.getAsJsonObject("emote");
        Source source = new Source();
        int end = emote.get("endTick").getAsInt();
        source.wraps = emote.has("isLoop") && emote.get("isLoop").getAsBoolean() && emote.has("returnTick");
        // A loop plays its lead-in, then repeats from returnTick; anything else plays up to where it starts fading out
        source.start = source.wraps ? Math.max(0, Math.min(end, emote.get("returnTick").getAsInt())) : 0;
        source.end = source.wraps ? end + 1 : end;
        boolean degrees = !emote.has("degrees") || emote.get("degrees").getAsBoolean();
        boolean easeBefore = emote.has("easeBeforeKeyframe") && emote.get("easeBeforeKeyframe").getAsBoolean();

        for (JsonElement element : emote.getAsJsonArray("moves")) {
            JsonObject move = element.getAsJsonObject();
            float tick = move.get("tick").getAsInt();
            DoubleUnaryOperator ease = ease(move.has("easing") ? move.get("easing").getAsString() : "linear");
            int turns = move.has("turn") ? move.get("turn").getAsInt() : 0;
            for (Map.Entry<String, JsonElement> entry : move.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue; // tick, easing, comment and the like
                }
                // Before version 3, "torso" meant what "body" does now: the whole player
                String part = version < 3 && entry.getKey().equals("torso") ? "body" : entry.getKey();
                JsonObject values = entry.getValue().getAsJsonObject();
                for (int c = 0; c < CHANNELS.length; c++) {
                    if (!values.has(CHANNELS[c])) {
                        continue;
                    }
                    float value = finite(values.get(CHANNELS[c]).getAsFloat());
                    if (c >= 3 && degrees) {
                        value *= DEG;
                    }
                    Point point = new Point(tick, value, value);
                    if (easeBefore) {
                        point.easeIn = ease;
                    } else {
                        point.easeOut = ease;
                    }
                    source.add(part, c, point);
                    if (c >= 3 && turns != 0) {
                        float turned = value + turns * (float) (Math.PI * 2);
                        Point extra = new Point(tick, turned, turned);
                        extra.easeOut = point.easeOut;
                        extra.easeIn = point.easeIn;
                        source.add(part, c, extra);
                    }
                }
            }
        }
        return source;
    }

    // ---------------------------------------------------------------- .emotecraft

    /** Emotecraft's easing numbers, as the names ease() knows. */
    private static String easeName(int id) {
        if (id == 1 || id == 37) {
            return "constant";
        }
        if (id == 36) {
            return "catmullrom";
        }
        String[] curves = {"sine", "cubic", "quad", "quart", "quint", "expo", "circ", "back", "elastic", "bounce"};
        String[] ways = {"in", "out", "inout"};
        return id >= 6 && id <= 35 ? ways[(id - 6) % 3] + curves[(id - 6) / 3] : "linear";
    }

    /**
     * A .emotecraft file: a version, a purpose and a count, then that many sections, each with an id,
     * a version and a length. Section 0 holds the movement; names, icon and song are skipped.
     */
    private static Source binary(byte[] bytes) throws IOException {
        try {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            buf.getInt();
            buf.get();
            int sections = buf.get();
            for (int i = 0; i < sections; i++) {
                int id = buf.get();
                int version = buf.get();
                int size = buf.getInt();
                if (id == 0) {
                    return movement(buf.slice(buf.position(), size), version);
                }
                if (id == NEW_MOVEMENT) {
                    return newMovement(buf.slice(buf.position(), size), version);
                }
                buf.position(buf.position() + size);
            }
            throw new IOException("No movement in the file");
        } catch (RuntimeException e) {
            throw new IOException("Damaged .emotecraft file");
        }
    }

    private static Source movement(ByteBuffer buf, int version) throws IOException {
        if (version < 1 || version > 4) {
            throw new IOException("This .emotecraft version isn't supported");
        }
        buf.getInt(); // the tick it was sent at
        buf.getInt(); // begin tick
        int end = buf.getInt();
        buf.getInt(); // stop tick
        boolean loop = buf.get() != 0;
        int returnTick = buf.getInt();
        boolean easeBefore = buf.get() != 0;
        buf.get(); // nsfw
        int keySize = buf.get();
        if (keySize < 9) {
            throw new IOException("Damaged .emotecraft file");
        }

        Source source = new Source();
        source.wraps = loop;
        source.start = loop ? Math.max(0, Math.min(end, returnTick)) : 0;
        source.end = loop ? end + 1 : end;

        String[] old = {"head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg"};
        int parts = version >= 2 ? buf.getInt() : old.length;
        for (int p = 0; p < parts; p++) {
            String name;
            if (version >= 2) {
                byte[] text = new byte[buf.getInt()];
                buf.get(text);
                name = new String(text, StandardCharsets.UTF_8);
            } else {
                name = old[p];
            }
            boolean bendable = !name.equals("head") && !name.equals("leftItem") && !name.equals("rightItem");
            // x y z pitch yaw roll, then bend direction and bend, then three scales
            int tracks = 6 + (bendable ? 2 : 0) + (version >= 3 ? 3 : 0);
            for (int t = 0; t < tracks; t++) {
                boolean enabled = version < 2 || buf.get() != 0;
                int keys = buf.getInt();
                for (int k = 0; k < keys; k++) {
                    int next = buf.position() + keySize;
                    int tick = buf.getInt();
                    float value = buf.getFloat();
                    DoubleUnaryOperator ease = ease(easeName(buf.get()));
                    // Parts that can't bend have their scales where the bend tracks would be
                    if (t < (bendable ? CHANNELS.length : BEND_AXIS) && enabled) {
                        Point point = new Point(tick, finite(value), value);
                        if (easeBefore) {
                            point.easeIn = ease;
                        } else {
                            point.easeOut = ease;
                        }
                        source.add(name, t, point);
                    }
                    buf.position(next);
                }
            }
        }
        return source;
    }

    // ---------------------------------------------------------------- newer .emotecraft

    private static final byte NEW_MOVEMENT = (byte) 0x99;

    /**
     * The movement as newer Emotecraft versions save it (PlayerAnimationLibrary, versions 1 to 5).
     * It is turned into the older format's axes, which the rest of this class works in.
     */
    private static Source newMovement(ByteBuffer buf, int version) throws IOException {
        if (version < 1 || version > 5) {
            throw new IOException("This .emotecraft version isn't supported");
        }
        buf.getInt(); // the tick it was sent at
        float length = finite(buf.getFloat());
        Source source = new Source();
        source.end = length;
        if (buf.get() != 0 && buf.get() == 0) { // plays again, and doesn't just hold the last frame
            source.wraps = true;
            source.start = Math.max(0, Math.min(length, finite(buf.getFloat())));
            source.end = length + 1;
        }
        buf.get(); // format
        buf.getFloat(); // begin tick
        buf.getFloat(); // end tick
        if (version > 1) {
            buf.get(); // bend carries to other parts
            buf.get(); // ease before, already applied to the keys
        }
        buf.position(buf.position() + 16); // id

        int bones = varInt(buf);
        for (int b = 0; b < bones; b++) {
            String part = camel(text(buf));
            boolean body = part.equals("body");
            float[] def = new float[3];
            int known = java.util.Arrays.asList(NAMES).indexOf(part);
            if (known >= 0) {
                def = REST[known];
            }
            // Rotation, position and scale on three axes each, then bend
            for (int t = 0; t < 10; t++) {
                int keys = varInt(buf);
                float time = 0;
                for (int k = 0; k < keys; k++) {
                    time += finite(buf.getFloat());
                    float value = constant(buf);
                    int easing = buf.get();
                    int arguments = varInt(buf);
                    boolean flat = true;
                    for (int a = 0; a < arguments; a++) {
                        float argument = constant(buf);
                        flat &= a % 2 != 0 || argument == 0; // the handles' heights
                    }
                    DoubleUnaryOperator ease = easing == 38
                            ? (flat ? x -> x * x * (3 - 2 * x) : LINEAR)
                            : ease(easeName(easing));
                    if (t >= 6 && t <= 8) {
                        continue; // scale
                    }
                    int channel;
                    if (t == 9) {
                        channel = BEND;
                    } else if (t < 3) {
                        channel = 3 + t;
                        if (body && t < 2) {
                            value = -value;
                        }
                    } else {
                        channel = t - 3;
                        if (body) {
                            value = (channel == 0 ? -value : value) / 16.0F;
                        } else {
                            value = (channel == 1 ? -value : value) + def[channel];
                        }
                    }
                    Point point = new Point(time, value, value);
                    point.easeIn = ease;
                    source.add(part, channel, point);
                }
            }
        }
        return source;
    }

    private static int varInt(ByteBuffer buf) throws IOException {
        int result = 0;
        for (int shift = 0; shift < 32; shift += 7) {
            int next = buf.get();
            result |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) {
                if (result < 0 || result > buf.capacity()) {
                    break;
                }
                return result;
            }
        }
        throw new IOException("Damaged .emotecraft file");
    }

    private static String text(ByteBuffer buf) throws IOException {
        byte[] bytes = new byte[varInt(buf)];
        buf.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** A value written as an expression; only plain numbers are read. */
    private static float constant(ByteBuffer buf) throws IOException {
        if (varInt(buf) != 1 || buf.get() != 5) {
            throw new IOException("This emote uses Molang expressions");
        }
        return finite(buf.getFloat());
    }

    // ---------------------------------------------------------------- Bedrock / GeckoLib

    private static Source bedrock(JsonObject animation) {
        Source source = new Source();
        float last = 0;
        if (animation.has("bones")) {
            for (Map.Entry<String, JsonElement> bone : animation.getAsJsonObject("bones").entrySet()) {
                String part = camel(bone.getKey());
                JsonObject channels = bone.getValue().getAsJsonObject();
                // A limb's bend can be its own bone, such as right_arm_bend
                if (part.endsWith("Bend")) {
                    String limb = part.substring(0, part.length() - "Bend".length());
                    if (java.util.Arrays.asList(NAMES).contains(limb) && channels.has("rotation")) {
                        last = Math.max(last, bedrockChannel(source, limb, BEND, channels.get("rotation")));
                    }
                    continue;
                }
                if (!part.equals("body") && !java.util.Arrays.asList(NAMES).contains(part)) {
                    continue; // items and bones players don't have
                }
                if (channels.has("rotation")) {
                    last = Math.max(last, bedrockChannel(source, part, 3, channels.get("rotation")));
                }
                if (channels.has("position")) {
                    last = Math.max(last, bedrockChannel(source, part, 0, channels.get("position")));
                }
            }
        }
        source.end = animation.has("animation_length")
                ? finite(animation.get("animation_length").getAsFloat()) * 20 : last;
        return source;
    }

    /**
     * Adds one bone's rotation (first channel 3), position (0) or bend (BEND) and returns the time of its last key, in ticks.
     */
    private static float bedrockChannel(Source source, String part, int first, JsonElement value) {
        if (!value.isJsonObject() || value.getAsJsonObject().has("vector")) {
            bedrockKey(source, part, first, 0, value);
            return 0;
        }
        float last = 0;
        for (Map.Entry<String, JsonElement> key : value.getAsJsonObject().entrySet()) {
            float tick = finite(Float.parseFloat(key.getKey()) * 20);
            bedrockKey(source, part, first, tick, key.getValue());
            last = Math.max(last, tick);
        }
        return last;
    }

    private static void bedrockKey(Source source, String part, int first, float tick, JsonElement key) {
        boolean position = first == 0;
        JsonElement before = key;
        JsonElement after = key;
        String easing = null;
        if (key.isJsonObject()) {
            JsonObject object = key.getAsJsonObject();
            before = object.has("pre") ? object.get("pre") : object.has("vector") ? object.get("vector")
                    : object.get("post");
            after = object.has("post") ? object.get("post") : before;
            if (object.has("lerp_mode")) {
                easing = object.get("lerp_mode").getAsString();
            }
            if (object.has("easing")) {
                easing = object.get("easing").getAsString();
            }
        }
        float[] in = vector(before);
        float[] out = vector(after);
        // A bend is one angle, the X of its bone
        for (int i = 0; i < (first == BEND ? 1 : 3); i++) {
            int channel = first + i;
            float base = 0;
            float scale;
            if (part.equals("body")) {
                // The whole player: moves are in blocks, and two axes of each run the other way
                scale = position ? (i == 0 ? -1 : 1) / 16.0F : (i == 2 ? 1 : -1) * DEG;
            } else {
                scale = position ? (i == 1 ? -1 : 1) : DEG;
                if (position) {
                    int index = java.util.Arrays.asList(NAMES).indexOf(part);
                    base = REST[index][i];
                }
            }
            Point point = new Point(tick, base + in[i] * scale, base + out[i] * scale);
            if (easing != null) {
                point.easeIn = ease(easing);
            }
            source.add(part, channel, point);
        }
    }

    private static float[] vector(JsonElement element) {
        if (element.isJsonObject()) {
            element = element.getAsJsonObject().get("vector");
        }
        float[] out = new float[3];
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < 3; i++) {
                out[i] = finite(array.get(i).getAsFloat());
            }
        } else {
            java.util.Arrays.fill(out, finite(element.getAsFloat())); // one number for all three
        }
        return out;
    }

    // ---------------------------------------------------------------- baking

    /**
     * Samples the source into ticks. Longer than MAX_TICK, the keys are squeezed together and the
     * playback speed lowered, so it still lasts as long.
     */
    private static FbaniAnimation bake(Source source) {
        // Baked from the very beginning, so a loop's lead-in is kept
        float length = Math.max(0, source.end);
        int ticks = (int) Math.min(FbaniAnimation.MAX_TICK, Math.ceil(length));
        FbaniAnimation animation = new FbaniAnimation();
        if (ticks > 0) {
            animation.speed = Math.max(FbaniAnimation.MIN_SPEED, Math.min(FbaniAnimation.MAX_SPEED, ticks / length));
        }
        int back = source.wraps && ticks > 0
                ? Math.max(0, Math.min(ticks - 1, Math.round(source.start * ticks / length))) : 0;
        animation.loopFrom = back;
        float[][] poses = new float[ticks + 1][];
        for (int tick = 0; tick <= ticks; tick++) {
            float time = ticks == 0 ? source.start : length * tick / ticks;
            if (source.wraps && tick == ticks) {
                time = length * back / ticks; // a loop ends where it began repeating
            }
            poses[tick] = pose(source, time, tick == 0 ? null : poses[tick - 1]);
        }
        // A key is only needed where a straight line from the last one would go wrong
        int kept = 0;
        put(animation, 0, poses[0]);
        for (int tick = 1; tick <= ticks; tick++) {
            if (tick == ticks || tick == back || !straight(poses, kept, tick + 1)) {
                put(animation, tick, poses[tick]);
                kept = tick;
            }
        }
        List<Point>[] whole = source.parts.get("body");
        animation.ownLean = whole != null && (whole[3] != null || whole[4] != null || whole[5] != null);
        return animation;
    }

    private static void put(FbaniAnimation animation, int tick, float[] pose) {
        System.arraycopy(pose, 0, animation.keyAt(tick).pose, 0, FbaniAnimation.POSE_SIZE);
    }

    private static boolean straight(float[][] poses, int from, int to) {
        for (int tick = from + 1; tick < to; tick++) {
            float f = (tick - from) / (float) (to - from);
            for (int i = 0; i < FbaniAnimation.POSE_SIZE; i++) {
                boolean angle = FbaniAnimation.isAngle(i);
                float change = poses[to][i] - poses[from][i];
                float off = poses[from][i] - poses[tick][i];
                if (angle) {
                    change = wrap(change);
                    off += change * f;
                    off = wrap(off);
                } else {
                    off += change * f;
                }
                if (Math.abs(off) > (angle ? 0.5F : 0.1F)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The .fbani pose at one time. Other formats place every part separately, with "body" turning the
     * whole player. Here the body carries the rest, so each part is worked out relative to the torso.
     */
    private static float[] pose(Source source, float time, float[] previous) {
        Vector3f hips = new Vector3f(0, HIPS, 0);
        Vector3f shift = new Vector3f(
                -value(source, "body", 0, 0, time) * PIXELS_PER_BLOCK,
                -value(source, "body", 1, 0, time) * PIXELS_PER_BLOCK,
                value(source, "body", 2, 0, time) * PIXELS_PER_BLOCK);
        Quaternionf whole = new Quaternionf().rotationZYX(value(source, "body", 5, 0, time),
                -value(source, "body", 4, 0, time), -value(source, "body", 3, 0, time));

        float[] pose = new float[FbaniAnimation.POSE_SIZE];
        Quaternionf torso = new Quaternionf();
        Vector3f carried = new Vector3f();
        // The torso first, because the others are measured from it
        for (int part : new int[]{1, 0, 2, 3, 4, 5}) {
            String name = NAMES[part];
            float[] rest = REST[part];
            Vector3f at = new Vector3f(value(source, name, 0, rest[0], time),
                    value(source, name, 1, rest[1], time), value(source, name, 2, rest[2], time));
            Quaternionf own = new Quaternionf().rotationZYX(
                    value(source, name, 5, 0, time), value(source, name, 4, 0, time),
                    value(source, name, 3, 0, time));
            // Newer emotes turn the upper body about the hips with a "waist" bone
            if (part < 4 && source.parts.containsKey("waist")) {
                Quaternionf waist = new Quaternionf().rotationZYX(value(source, "waist", 5, 0, time),
                        value(source, "waist", 4, 0, time), value(source, "waist", 3, 0, time));
                waist.transform(at.sub(hips)).add(hips).add(value(source, "waist", 0, 0, time),
                        value(source, "waist", 1, 0, time), value(source, "waist", 2, 0, time));
                waist.mul(own, own);
            }
            whole.transform(at.sub(hips)).add(hips).add(shift);
            Quaternionf turn = new Quaternionf(whole).mul(own);
            // A limb here is one piece, so a bent one is laid where its lower half is: turned the
            // same way, and moved so the elbow or knee, and so the hand or foot, stay put
            float bend = part >= 2 ? value(source, name, BEND, 0, time) : 0;
            if (bend != 0) {
                float axis = value(source, name, BEND_AXIS, 0, time);
                // From the pivot to the middle of the limb, where it bends
                Vector3f joint = part == 2 ? new Vector3f(-1, 4, 0)
                        : part == 3 ? new Vector3f(1, 4, 0) : new Vector3f(0, 6, 0);
                at.add(turn.transform(new Vector3f(joint)));
                turn.rotateAxis(bend, (float) Math.cos(axis), 0, (float) Math.sin(axis));
                at.sub(turn.transform(joint));
            }

            Vector3f move;
            if (part == 1) {
                torso.set(turn);
                carried.set(at).sub(hips).add(torso.transform(new Vector3f(hips)));
                move = new Vector3f(carried).negate();
            } else {
                Vector3f local = new Vector3f(at).sub(hips).sub(carried);
                new Quaternionf(torso).conjugate().transform(local);
                move = new Vector3f(rest[0], rest[1], rest[2]).sub(hips).sub(local);
                turn = new Quaternionf(torso).conjugate().mul(turn);
            }

            int base = part * FbaniAnimation.CHANNELS;
            angles(turn, pose, base, previous);
            pose[base + 3] = tidy(base + 3, move.x);
            pose[base + 4] = tidy(base + 4, move.y);
            pose[base + 5] = tidy(base + 5, move.z);
        }
        return pose;
    }

    /** Two sets of angles give the same turn: keeps the one nearer the last tick's. */
    private static void angles(Quaternionf turn, float[] pose, int base, float[] previous) {
        Vector3f a = Angles.zyx(turn, new Vector3f()).div(DEG);
        float[] first = {a.x, a.y, a.z};
        float[] second = {a.x + 180, 180 - a.y, a.z + 180};
        float[] best = first;
        if (previous != null) {
            float toFirst = 0;
            float toSecond = 0;
            for (int i = 0; i < 3; i++) {
                toFirst += Math.abs(wrap(first[i] - previous[base + i]));
                toSecond += Math.abs(wrap(second[i] - previous[base + i]));
            }
            best = toFirst <= toSecond ? first : second;
        }
        for (int i = 0; i < 3; i++) {
            pose[base + i] = tidy(base + i, wrap(best[i]));
        }
    }

    private static float tidy(int index, float value) {
        return FbaniAnimation.limit(index, Math.round(value * 100) / 100.0F);
    }

    private static float wrap(float degrees) {
        degrees %= 360;
        return degrees >= 180 ? degrees - 360 : degrees < -180 ? degrees + 360 : degrees;
    }

    private static float value(Source source, String part, int channel, float rest, float time) {
        List<Point>[] tracks = source.parts.get(part);
        List<Point> track = tracks == null ? null : tracks[channel];
        if (track == null || track.isEmpty()) {
            return rest;
        }
        int next = 0;
        while (next < track.size() && track.get(next).time <= time) {
            next++;
        }
        Point before = next > 0 ? track.get(next - 1) : null;
        Point after = next < track.size() ? track.get(next) : null;
        float beforeTime = before == null ? 0 : before.time;
        float afterTime = after == null ? 0 : after.time;
        float loop = source.end - source.start;

        if (source.wraps && after == null) {
            for (Point point : track) {
                if (point.time >= source.start) {
                    after = point;
                    afterTime = point.time + loop;
                    break;
                }
            }
        }
        if (after == null) {
            return before == null ? rest : before.out;
        }
        float from = before == null ? rest : before.out;
        if (before == null) {
            beforeTime = 0; // from the rest pose at the start
        }
        if (afterTime <= beforeTime) {
            return after.in;
        }
        float t = Math.max(0, Math.min(1, (time - beforeTime) / (afterTime - beforeTime)));
        DoubleUnaryOperator ease = after.easeIn != null ? after.easeIn
                : before != null ? before.easeOut : LINEAR;
        return from + (after.in - from) * (float) ease.applyAsDouble(t);
    }

    // ---------------------------------------------------------------- helpers

    /** The curves from easings.net, by the names both formats use. */
    private static DoubleUnaryOperator ease(String name) {
        String key = name.toLowerCase(Locale.ROOT).replace("_", "");
        if (key.startsWith("ease")) {
            key = key.substring(4);
        }
        if (key.equals("constant") || key.equals("step")) {
            return t -> t < 1 ? 0 : 1;
        }
        if (key.equals("catmullrom")) {
            return t -> t * t * (3 - 2 * t);
        }
        boolean inOut = key.startsWith("inout");
        boolean out = !inOut && key.startsWith("out");
        if (!inOut && !out && !key.startsWith("in")) {
            return LINEAR;
        }
        DoubleUnaryOperator in = switch (key.substring(inOut ? 5 : out ? 3 : 2)) {
            case "sine" -> t -> 1 - Math.cos(t * Math.PI / 2);
            case "quad" -> t -> t * t;
            case "cubic" -> t -> t * t * t;
            case "quart" -> t -> t * t * t * t;
            case "quint" -> t -> t * t * t * t * t;
            case "expo" -> t -> t <= 0 ? 0 : Math.pow(2, 10 * (t - 1));
            case "circ" -> t -> 1 - Math.sqrt(Math.max(0, 1 - t * t));
            case "back" -> t -> t * t * (2.70158 * t - 1.70158);
            case "elastic" -> t -> 1 - Math.pow(Math.cos(t * Math.PI / 2), 3) * Math.cos(t * Math.PI);
            case "bounce" -> t -> 1 - bounce(1 - t);
            default -> LINEAR;
        };
        if (inOut) {
            return t -> t < 0.5 ? in.applyAsDouble(t * 2) / 2 : 1 - in.applyAsDouble((1 - t) * 2) / 2;
        }
        return out ? t -> 1 - in.applyAsDouble(1 - t) : in;
    }

    private static double bounce(double t) {
        if (t < 4 / 11.0) {
            return 121 / 16.0 * t * t;
        }
        if (t < 8 / 11.0) {
            double u = t - 6 / 11.0;
            return 121 / 16.0 * u * u + 0.75;
        }
        if (t < 10 / 11.0) {
            double u = t - 9 / 11.0;
            return 121 / 16.0 * u * u + 0.9375;
        }
        double u = t - 21 / 22.0;
        return 121 / 16.0 * u * u + 0.984375;
    }

    private static float finite(float value) {
        if (!Float.isFinite(value)) {
            throw new NumberFormatException("Not a finite number");
        }
        return value;
    }

    /** right_arm and RightArm both become rightArm. */
    private static String camel(String name) {
        StringBuilder out = new StringBuilder(name.length());
        boolean upper = false;
        for (char c : name.toCharArray()) {
            if (c == '_') {
                upper = true;
            } else {
                out.append(out.isEmpty() ? Character.toLowerCase(c) : upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return out.toString();
    }
}
