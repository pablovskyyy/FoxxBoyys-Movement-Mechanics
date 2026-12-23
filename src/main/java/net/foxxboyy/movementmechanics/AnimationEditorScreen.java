package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;

/** Main menu keyframe editor for .fbani animations. Needs no world: it draws its own player model. */
public class AnimationEditorScreen extends Screen {

    private static final String[] PART_NAMES = {"Head", "Body", "Right arm", "Left arm", "Right leg", "Left leg", "Tool"};
    private static final String[] CHANNEL_NAMES = {"X", "Y", "Z", "Right", "Up", "Forward"};
    private static final int UNDO_LIMIT = 100;
    private static final int DRAG_NONE = 0, DRAG_VIEW = 1, DRAG_TIME = 2, DRAG_KEY = 3;

    private final Screen parent;

    // The document. Kept in fields, so resizing the window (which re-runs init) loses nothing.
    private FbaniAnimation animation = blank();
    private final ArrayDeque<FbaniAnimation> undo = new ArrayDeque<>();
    private String name = "animation";
    private Path openFile;
    private boolean dirty;
    private int length = 20;

    private float time;
    private boolean playing;
    private boolean loop = true;
    private long lastFrame;
    private int selected = 2;
    private float[] clipboard;
    private boolean editPending;
    private float yaw = 25.0F, pitch = -10.0F, zoom = 1.0F;
    private int drag = DRAG_NONE;
    private int dragTick;
    private String status = "";
    private long statusSince;
    private int statusHold; // ms at full strength
    private static final int STATUS_FADE = 800;
    private boolean mirror;
    private static final int TEST_OFF = 0, TEST_WALK = 1, TEST_RUN = 2;
    /** The game draws players a little smaller than their model, so the floor allows for that. */
    private static final float PIXELS_PER_BLOCK = 16.0F / 0.9375F;
    private int walkTest = TEST_OFF;
    private long testStart;
    private float yawBeforeTest, pitchBeforeTest;
    private Button testButton;

    // The view panel: a reference block or wall, and which way to pretend to move. Not saved
    private static final String[] PROPS = {"none", "block", "wall"};
    private static final String[] SIDES = {"front", "right", "back", "left"};
    private static final String[] MOVES = {"still", "forward", "back", "left", "right"};
    private boolean viewPanel;
    private int prop;
    private int propSide;
    private int propGap = 6; // pixels from the middle of the player to the near face
    private int moving;
    private static final String[] TOOLS = {"nothing", "sword", "pickaxe", "axe", "shovel", "hoe", "katana"};
    private int tool;
    private ItemStack toolStack = ItemStack.EMPTY;
    private SwaySlider swaySlider;
    private Button toolButton;

    private final float[] pose = new float[FbaniAnimation.POSE_SIZE];
    private final Button[] partButtons = new Button[PART_NAMES.length];
    private Button playButton;
    private Button loopButton;

    private PlayerModel<LivingEntity> model;
    private PlayerSkin shownSkin;
    private RenderType skin;
    private ModelPart[] parts;

    public AnimationEditorScreen(Screen parent) {
        super(Component.literal("Animation Editor"));
        this.parent = parent;
    }

    /** "fbanim saves" in the folder this game runs from, whichever launcher started it. */
    public static Path saveFolder() {
        return FMLPaths.GAMEDIR.get().resolve("fbanim saves");
    }

    private static FbaniAnimation blank() {
        FbaniAnimation animation = new FbaniAnimation();
        animation.keyAt(0);
        return animation;
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void init() {
        loadModel();

        EditBox nameBox = new EditBox(font, 5, 5, Math.min(140, width - 252), 16, Component.literal("Name"));
        nameBox.setMaxLength(60);
        nameBox.setValue(name);
        nameBox.setResponder(value -> name = value);
        addRenderableWidget(nameBox);

        int x = width - 4;
        x = topButton(x, 34, "Done", this::onClose);
        x = topButton(x, 46, "Folder", this::openFolder);
        x = topButton(x, 34, "Save", this::save);
        x = topButton(x, 34, "Open", () -> confirmDiscard(() -> minecraft.setScreen(
                new FbaniScreens.Picker(this, "Open animation", false, this::load))));
        x = topButton(x, 34, "New", () -> confirmDiscard(this::newDocument));
        topButton(x, 46, "Actions", () -> {
            setPlaying(false);
            minecraft.setScreen(new FbaniScreens.Actions(this));
        });

        for (int i = 0; i < PART_NAMES.length; i++) {
            int part = i;
            partButtons[i] = button(4, 28 + i * 13, 76, 12, PART_NAMES[i], () -> select(part));
        }
        toolButton = button(4, 120, 76, 12, toolLabel(), () -> holdTool((tool + 1) % TOOLS.length));
        button(4, 133, 37, 12, "Copy", this::copyPose);
        button(43, 133, 37, 12, "Paste", this::pastePose);
        button(4, 146, 76, 12, "Reset part", this::resetPart);
        swaySlider = addRenderableWidget(new SwaySlider(4, 160, 76, 13));
        addRenderableWidget(Button.builder(Component.literal(mirrorLabel()), b -> {
            toggleMirror();
            b.setMessage(Component.literal(mirrorLabel()));
        }).bounds(4, 175, 76, 13).build());
        select(selected);

        if (viewPanel) {
            cycle(38, "Prop: ", PROPS, () -> prop, v -> prop = v);
            cycle(56, "Side: ", SIDES, () -> propSide, v -> propSide = v);
            button(width - 104, 74, 49, 16, "Closer", () -> propGap = Math.max(0, propGap - 1));
            button(width - 53, 74, 49, 16, "Farther", () -> propGap = Math.min(32, propGap + 1));
            cycle(108, "Move: ", MOVES, () -> moving, v -> moving = v);
        } else {
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            int y = c < 3 ? 38 + c * 16 : 98 + (c - 3) * 16;
            addRenderableWidget(new DragField(width - 104, y, 100, 15, c));
        }
        }

        button(width - 104, 148, 18, 16, "-", () -> changeSpeed(-1));
        button(width - 22, 148, 18, 16, "+", () -> changeSpeed(1));
        testButton = button(width - 104, 166, 62, 16, testLabel(), this::cycleWalkTest);
        button(width - 40, 166, 36, 16, viewPanel ? "Back" : "View", () -> {
            viewPanel = !viewPanel;
            rebuildWidgets();
        });

        int y = height - 24;
        int left = Math.max(4, (width - 278) / 2);
        button(left, y, 22, 20, "|<", () -> jumpKey(-1));
        playButton = button(left + 24, y, 40, 20, playing ? "Pause" : "Play", this::togglePlay);
        button(left + 66, y, 22, 20, ">|", () -> jumpKey(1));
        button(left + 92, y, 40, 20, "+ Key", this::addKey);
        button(left + 134, y, 40, 20, "- Key", this::deleteKey);
        loopButton = button(left + 178, y, 56, 20, loop ? "Loop: on" : "Loop: off", this::toggleLoop);
        button(left + 236, y, 20, 20, "-", () -> length = Math.max(Math.max(10, animation.lastTick()), length - 10));
        button(left + 258, y, 20, 20, "+", () -> length = Math.min(FbaniAnimation.MAX_TICK, length + 10));
    }

    private Button button(int x, int y, int w, int h, String label, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(x, y, w, h).build());
    }

    private void cycle(int y, String label, String[] names, java.util.function.IntSupplier get,
                       java.util.function.IntConsumer set) {
        addRenderableWidget(Button.builder(Component.literal(label + names[get.getAsInt()]), b -> {
            set.accept((get.getAsInt() + 1) % names.length);
            b.setMessage(Component.literal(label + names[get.getAsInt()]));
        }).bounds(width - 104, y, 100, 16).build());
    }

    private int topButton(int right, int w, String label, Runnable action) {
        button(right - w, 4, w, 18, label, action);
        return right - w - 2;
    }

    // The player's own skin may still be downloading when the editor opens
    @Override
    public void tick() {
        loadModel();
    }

    /** Builds the model again only when the skin has changed. */
    private void loadModel() {
        Minecraft mc = Minecraft.getInstance();
        PlayerSkin playerSkin = mc.getSkinManager().getInsecureSkin(mc.getGameProfile());
        if (playerSkin.equals(shownSkin)) {
            return;
        }
        shownSkin = playerSkin;
        boolean slim = playerSkin.model() == PlayerSkin.Model.SLIM;
        model = new PlayerModel<>(mc.getEntityModels()
                .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.young = false; // otherwise it draws with a baby's big head
        skin = RenderType.entityTranslucent(playerSkin.texture());
        // Same order as FbaniAnimation.PARTS
        parts = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm,
                model.rightLeg, model.leftLeg};
    }

    // ---------------------------------------------------------------- editing

    private int currentTick() {
        return Math.round(time);
    }

    /** Call before a change. The undo copy is only taken if something then really changes. */
    private void beginEdit() {
        editPending = true;
        setPlaying(false);
        time = currentTick();
    }

    private void changing() {
        if (editPending) {
            editPending = false;
            undo.push(animation.copy());
            if (undo.size() > UNDO_LIMIT) {
                undo.removeLast();
            }
        }
        dirty = true;
    }

    private void setValue(int channel, float value) {
        int index = selected * FbaniAnimation.CHANNELS + channel;
        value = FbaniAnimation.limit(index, value);
        animation.sample(time, pose);
        if (pose[index] != value) {
            changing();
            animation.keyAt(currentTick()).pose[index] = value;
            mirrorSelected();
        }
    }

    private String mirrorLabel() {
        return mirror ? "Mirror: on" : "Mirror: off";
    }

    private void toggleMirror() {
        mirror = !mirror;
    }

    /** In mirror mode, makes the opposite limb a reflection of the selected one on this tick. */
    private void mirrorSelected() {
        int other = FbaniAnimation.partner(selected);
        if (!mirror || other < 0) {
            return;
        }
        animation.sample(time, pose);
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            float wanted = FbaniAnimation.mirrored(c, pose[selected * FbaniAnimation.CHANNELS + c]);
            int index = other * FbaniAnimation.CHANNELS + c;
            if (pose[index] != wanted) {
                changing();
                animation.keyAt(currentTick()).pose[index] = wanted;
            }
        }
    }

    /**
     * Turns the selected part about one of the model's own fixed axes. The file keeps three angles
     * that are applied one after another, on top of the body's, so changing just one of them would
     * turn the part about a tilted axis. All three are worked out again instead.
     */
    private void turn(int axis, float degrees) {
        if (degrees == 0.0F) {
            return;
        }
        animation.sample(time, pose);
        int base = selected * FbaniAnimation.CHANNELS;
        int body = FbaniAnimation.CHANNELS; // the second part
        float rad = (float) (Math.PI / 180.0);
        org.joml.Quaternionf parent = new org.joml.Quaternionf();
        if (base != body) {
            parent.rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad);
        }
        if (selected == FbaniAnimation.TOOL) {
            int arm = 2 * FbaniAnimation.CHANNELS; // the tool turns inside the right arm
            parent.mul(new org.joml.Quaternionf().rotationZYX(
                    pose[arm + 2] * rad, pose[arm + 1] * rad, pose[arm] * rad));
        }
        org.joml.Quaternionf turned = new org.joml.Quaternionf(parent).conjugate()
                .mul(new org.joml.Quaternionf().rotationAxis(degrees * rad,
                        axis == 0 ? 1.0F : 0.0F, axis == 1 ? 1.0F : 0.0F, axis == 2 ? 1.0F : 0.0F))
                .mul(parent)
                .mul(new org.joml.Quaternionf().rotationZYX(
                        pose[base + 2] * rad, pose[base + 1] * rad, pose[base] * rad));
        org.joml.Vector3f found = net.foxxboyy.movementmechanics.Angles.zyx(turned, new org.joml.Vector3f()).div(rad);
        // Two sets of angles give the same rotation: keep the nearer, so keys blend the short way
        float[] a = {found.x, found.y, found.z};
        float[] b = {found.x + 180.0F, 180.0F - found.y, found.z + 180.0F};
        float toA = 0.0F;
        float toB = 0.0F;
        for (int i = 0; i < 3; i++) {
            toA += Math.abs(net.minecraft.util.Mth.wrapDegrees(a[i] - pose[base + i]));
            toB += Math.abs(net.minecraft.util.Mth.wrapDegrees(b[i] - pose[base + i]));
        }
        float[] best = toA <= toB ? a : b;
        changing();
        float[] key = animation.keyAt(currentTick()).pose;
        for (int i = 0; i < 3; i++) {
            key[base + i] = FbaniAnimation.limit(base + i, net.minecraft.util.Mth.wrapDegrees(best[i]));
        }
        mirrorSelected();
    }

    private void addKey() {
        beginEdit();
        if (animation.find(currentTick()) < 0) {
            changing();
            animation.keyAt(currentTick());
        }
    }

    private void deleteKey() {
        beginEdit();
        if (animation.keys().size() > 1 && animation.find(currentTick()) >= 0) {
            changing();
            animation.remove(currentTick());
        }
    }

    private void resetPart() {
        beginEdit();
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            setValue(c, 0.0F);
        }
        mirrorSelected(); // the other side may need it even if this one was already at rest
    }

    private void copyPose() {
        clipboard = new float[FbaniAnimation.POSE_SIZE];
        animation.sample(time, clipboard);
        showStatus("Pose copied");
    }

    private void pastePose() {
        if (clipboard == null) {
            return;
        }
        beginEdit();
        changing();
        System.arraycopy(clipboard, 0, animation.keyAt(currentTick()).pose, 0, FbaniAnimation.POSE_SIZE);
    }

    private void undo() {
        if (!undo.isEmpty()) {
            setPlaying(false);
            animation = undo.pop();
            length = Math.max(length, animation.lastTick());
            dirty = true;
        }
    }

    private void select(int part) {
        selected = part;
        for (int i = 0; i < partButtons.length; i++) {
            partButtons[i].active = i != part; // the greyed one is the one being edited
        }
        if (part == FbaniAnimation.TOOL && tool == 0) {
            holdTool(1); // so there is something to see
        }
    }

    private void jumpKey(int direction) {
        setPlaying(false);
        int index = animation.find(currentTick());
        int next = index >= 0 ? index + direction : -index - 1 + (direction > 0 ? 0 : -1);
        if (next >= 0 && next < animation.keys().size()) {
            time = animation.keys().get(next).tick;
        }
    }

    private void seek(int tick) {
        setPlaying(false);
        time = Math.max(0, Math.min(length, tick));
    }

    private void togglePlay() {
        if (!playing && time >= animation.lastTick()) {
            time = 0.0F;
        }
        setPlaying(!playing);
    }

    private void setPlaying(boolean value) {
        if (playing && !value) {
            time = Math.round(time);
        }
        if (!value && walkTest != TEST_OFF) {
            // Anything that pauses, such as editing or scrubbing, also ends the walk test
            walkTest = TEST_OFF;
            yaw = yawBeforeTest;
            pitch = pitchBeforeTest;
            testButton.setMessage(Component.literal(testLabel()));
        }
        playing = value;
        lastFrame = Util.getMillis();
        if (playButton != null) {
            playButton.setMessage(Component.literal(value ? "Pause" : "Play"));
        }
    }

    private String testLabel() {
        return walkTest == TEST_WALK ? "Walking" : walkTest == TEST_RUN ? "Running" : "Walk test";
    }

    /** Off, walking, running, off. */
    private void cycleWalkTest() {
        if (walkTest == TEST_RUN) {
            setPlaying(false);
            return;
        }
        if (animation.lastTick() == 0) {
            showStatus("Add a second key first");
            return;
        }
        if (walkTest == TEST_OFF) {
            yawBeforeTest = yaw;
            pitchBeforeTest = pitch;
            yaw = 90.0F; // from the side, where the feet are easiest to judge
            pitch = -10.0F;
            setPlaying(true);
        }
        walkTest++;
        testStart = Util.getMillis();
        testButton.setMessage(Component.literal(testLabel()));
    }

    /** Steps of 0.05, or 0.01 with shift held. Saved with the animation, so it applies in game. */
    private void changeSpeed(int direction) {
        int hundredths = Math.round(animation.speed * 100.0F) + direction * (hasShiftDown() ? 1 : 5);
        float speed = Math.max(FbaniAnimation.MIN_SPEED, Math.min(FbaniAnimation.MAX_SPEED, hundredths / 100.0F));
        if (speed == animation.speed) {
            return;
        }
        if (walkTest == TEST_OFF) {
            setPlaying(false); // during a walk test keep going, to compare
        }
        editPending = true;
        changing();
        animation.speed = speed;
    }

    /** How much the selected part sways, in steps of 5%. */
    private class SwaySlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        SwaySlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), 0.0);
            sync();
        }

        /** Follows the selected part, undo and opening another file. */
        void sync() {
            active = selected != FbaniAnimation.TOOL;
            value = animation.sway[selected] / FbaniAnimation.MAX_SWAY;
            updateMessage();
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            beginEdit(); // one undo step for the whole drag
            super.onClick(mouseX, mouseY);
        }

        @Override
        protected void updateMessage() {
            int percent = Math.round(animation.sway[selected] * 100.0F);
            setMessage(Component.literal(percent == 0 ? "Sway: off" : "Sway: " + percent + "%"));
        }

        @Override
        protected void applyValue() {
            float amount = (float) Math.round(value * FbaniAnimation.MAX_SWAY * 20.0) / 20.0F;
            if (amount != animation.sway[selected]) {
                changing();
                animation.sway[selected] = amount;
                int other = FbaniAnimation.partner(selected);
                if (mirror && other >= 0) {
                    animation.sway[other] = amount;
                }
            }
        }
    }

    private void toggleLoop() {
        loop = !loop;
        loopButton.setMessage(Component.literal(loop ? "Loop: on" : "Loop: off"));
    }

    private void advance() {
        if (!playing) {
            return;
        }
        long now = Util.getMillis();
        if (walkTest != TEST_OFF) {
            int last = animation.lastTick();
            time = last == 0 ? 0.0F : (now - testStart) / 50.0F * animation.speed % last; // as in game
            return;
        }
        time += (now - lastFrame) / 50.0F * animation.speed; // 50 ms a tick, at any frame rate
        lastFrame = now;
        int end = animation.lastTick();
        if (end == 0) {
            time = 0.0F;
            setPlaying(false);
        } else if (time > end) {
            if (loop) {
                time %= end;
            } else {
                time = end;
                setPlaying(false);
            }
        }
    }

    // ---------------------------------------------------------------- status

    private void showStatus(String text) {
        status = text;
        statusSince = Util.getMillis();
        statusHold = 1500;
    }

    /** Stays longer, so there is time to read it. */
    private void showError(String text) {
        showStatus(text);
        statusHold = 5000;
    }

    private void drawStatus(GuiGraphics graphics) {
        long left = statusHold + STATUS_FADE - (Util.getMillis() - statusSince);
        int alpha = (int) (255 * Math.min(left, STATUS_FADE) / STATUS_FADE);
        // Below 4 the font treats the colour as fully solid
        if (!status.isEmpty() && alpha >= 4) {
            graphics.drawString(font, status, 86, 29, alpha << 24 | 0xFFFF55);
        }
    }

    // ---------------------------------------------------------------- files

    private void newDocument() {
        animation = blank();
        undo.clear();
        name = "animation";
        openFile = null;
        dirty = false;
        length = 20;
        time = 0.0F;
        status = "";
        minecraft.setScreen(this);
        rebuildWidgets();
    }

    private void save() {
        Path file = saveFolder().resolve(FbaniAnimation.fileName(name));
        if (Files.exists(file) && !file.equals(openFile)) {
            minecraft.setScreen(new ConfirmScreen(yes -> {
                if (yes) {
                    write(file);
                }
                minecraft.setScreen(this);
            }, Component.literal("Replace " + file.getFileName() + "?"),
                    Component.literal("A different animation already has this name.")));
        } else {
            write(file);
        }
    }

    private void write(Path file) {
        try {
            animation.save(file);
            openFile = file;
            dirty = false;
            showStatus("Saved " + file.getFileName());
            FbaniChoices.reload(file.getFileName().toString());
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not save {}", file, e);
            showError("Save failed, see the log");
        }
    }

    private void load(Path file) {
        try {
            animation = FbaniAnimation.load(file);
            undo.clear();
            String fileName = file.getFileName().toString();
            name = fileName.substring(0, fileName.length() - FbaniAnimation.EXTENSION.length());
            openFile = file;
            dirty = false;
            length = Math.max(20, animation.lastTick());
            time = 0.0F;
            showStatus("Opened " + fileName);
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not open {}", file, e);
            showError("Can't open: " + e.getMessage());
        }
    }

    private void openFolder() {
        try {
            Path folder = saveFolder();
            Files.createDirectories(folder);
            Util.getPlatform().openFile(folder.toFile());
        } catch (IOException e) {
            showError("Can't open the folder");
        }
    }

    private void confirmDiscard(Runnable action) {
        setPlaying(false);
        if (!dirty) {
            action.run();
            return;
        }
        minecraft.setScreen(new ConfirmScreen(yes -> {
            minecraft.setScreen(this);
            if (yes) {
                action.run();
            }
        }, Component.literal("Discard unsaved changes?"),
                Component.literal("This animation has not been saved.")));
    }

    @Override
    public void onClose() {
        confirmDiscard(() -> minecraft.setScreen(parent));
    }

    // ---------------------------------------------------------------- drawing

    private int viewRight() {
        return width - 108;
    }

    private int viewBottom() {
        return height - 50;
    }

    private int timelineX(float tick) {
        return 8 + Math.round((width - 16) * tick / length);
    }

    private int tickAtX(double x) {
        double tick = (x - 8) * length / (width - 16);
        return (int) Math.max(0, Math.min(length, Math.round(tick)));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        advance();
        animation.sample(time, pose);
        super.render(graphics, mouseX, mouseY, partialTick);

        swaySlider.sync();
        String speed = String.format(java.util.Locale.ROOT, "%.2fx", animation.speed);
        graphics.drawCenteredString(font, speed, width - 54, 152, 0xFFFFFF);
        graphics.drawString(font, viewPanel ? "Block or wall" : "Rotation (deg)", width - 104, 28, 0xFFFFFF);
        graphics.drawString(font, viewPanel ? "Preview sway" : "Move (pixels)", width - 104, viewPanel ? 96 : 88,
                0xFFFFFF);
        drawModel(graphics);
        drawTimeline(graphics);

        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(0.0F, 0.0F, 2500.0F); // in front of the model
        drawStatus(graphics);
        String info = "Tick " + FbaniAnimation.number(Math.round(time)) + " / " + length
                + (dirty ? "  (unsaved)" : "");
        graphics.drawString(font, info, 86, viewBottom() - 10, 0xAAAAAA);
        stack.popPose();
    }

    private void drawModel(GuiGraphics graphics) {
        int left = 84, top = 28, right = viewRight(), bottom = viewBottom();
        if (right <= left || bottom <= top) {
            return;
        }
        graphics.fill(left, top, right, bottom, 0x60000000);
        applyPose();

        graphics.enableScissor(left, top, right, bottom);
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate((left + right) / 2.0F, (top + bottom) / 2.0F, 1000.0F); // deep enough that a wall stays in front of the panel
        float scale = (bottom - top) / 3.0F * zoom;
        // Model space is y down and faces -z; flipping z turns its front to the viewer
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.XP.rotationDegrees(pitch));
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.translate(0.0F, -0.5F, 0.0F); // turn about the middle of the body
        if (walkTest != TEST_OFF) {
            drawFloor(graphics);
        }
        Lighting.setupForEntityInInventory();
        VertexConsumer buffer = graphics.bufferSource().getBuffer(skin);
        model.renderToBuffer(stack, buffer, 0xF000F0, OverlayTexture.NO_OVERLAY);
        if (!toolStack.isEmpty()) {
            drawTool(graphics);
        }
        graphics.flush();
        if (prop != 0) {
            drawProp(graphics); // after the player, so a see-through wall shows them behind it
        }
        stack.popPose();
        Lighting.setupFor3DItems();
        graphics.disableScissor();
    }

    private String toolLabel() {
        return "Show: " + (tool == 0 ? "no tool" : TOOLS[tool]);
    }

    private void holdTool(int choice) {
        tool = choice;
        toolStack = switch (choice) {
            case 1 -> new ItemStack(Items.IRON_SWORD);
            case 2 -> new ItemStack(Items.IRON_PICKAXE);
            case 3 -> new ItemStack(Items.IRON_AXE);
            case 4 -> new ItemStack(Items.IRON_SHOVEL);
            case 5 -> new ItemStack(Items.IRON_HOE);
            case 6 -> new ItemStack(GrappleItem.HOOK);
            default -> ItemStack.EMPTY;
        };
        if (toolButton != null) {
            toolButton.setMessage(Component.literal(toolLabel()));
        }
    }

    /** In the right hand, placed the way the game places held items. */
    private void drawTool(GuiGraphics graphics) {
        PoseStack stack = graphics.pose();
        stack.pushPose();
        model.translateToHand(HumanoidArm.RIGHT, stack);
        FbaniTool.apply(pose, stack);
        stack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        stack.mulPose(Axis.YP.rotationDegrees(180.0F));
        stack.translate(1.0F / 16.0F, 0.125F, -0.625F);
        Minecraft.getInstance().getItemRenderer().renderStatic(toolStack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                0xF000F0, OverlayTexture.NO_OVERLAY, stack, graphics.bufferSource(), null, 0);
        stack.popPose();
    }

    /** A striped floor under the feet, sliding back at the speed the player would be moving. */
    private void drawFloor(GuiGraphics graphics) {
        float speed = walkTest == TEST_RUN ? FbaniPlayback.RUN_SPEED : FbaniPlayback.WALK_SPEED;
        float moved = (Util.getMillis() - testStart) / 50.0F * speed * PIXELS_PER_BLOCK % 16.0F;
        PoseStack stack = graphics.pose();
        // Drawn facing up and facing down, so it shows from both
        for (int side = 1; side >= -1; side -= 2) {
            stack.pushPose();
            stack.translate(0.0F, 1.5F, 0.0F); // the soles of the feet
            stack.mulPose(Axis.XP.rotationDegrees(90.0F * side));
            stack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);
            stack.translate(0.0F, moved * side, 0.0F);
            for (int i = -6; i < 5; i++) {
                int from = i * 8 * side;
                int to = (i + 1) * 8 * side;
                graphics.fill(-10, Math.min(from, to), 10, Math.max(from, to),
                        (i & 1) == 0 ? 0xFF4A7A3A : 0xFF6FA354);
            }
            stack.popPose();
        }
    }

    /** A block, or a wall three blocks wide and high, standing on the floor beside the player. */
    private void drawProp(GuiGraphics graphics) {
        float size = PIXELS_PER_BLOCK / 16.0F; // one block, in model units
        float out = propGap / 16.0F + size / 2.0F;
        // Model space faces -z, and the player's right is -x
        int dx = propSide == 1 ? -1 : propSide == 3 ? 1 : 0;
        int dz = propSide == 0 ? -1 : propSide == 2 ? 1 : 0;
        int blocks = prop == 2 ? 3 : 1;
        int alpha = prop == 2 ? 140 : 255;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        for (int across = 0; across < blocks; across++) {
            float shift = (across - (blocks - 1) / 2.0F) * size;
            float x = dx * out + Math.abs(dz) * shift - size / 2.0F;
            float z = dz * out + Math.abs(dx) * shift - size / 2.0F;
            for (int up = 0; up < blocks; up++) {
                float bottom = 1.5F - up * size; // y points down, and the soles are at 1.5
                cube(graphics, buffer, x, bottom - size, z, size, (across + up) % 2 == 0 ? 0 : 20, alpha);
            }
        }
        graphics.flush();
    }

    private void cube(GuiGraphics graphics, VertexConsumer buffer, float x, float y, float z,
                      float size, int tint, int alpha) {
        // Corner bits: 1 = x, 2 = y, 4 = z. Each face is shaded differently so the edges show
        int[][] faces = {{0, 1, 3, 2}, {4, 6, 7, 5}, {0, 2, 6, 4}, {1, 5, 7, 3}, {0, 4, 5, 1}, {2, 3, 7, 6}};
        int[] shades = {150, 150, 120, 120, 185, 90};
        for (int f = 0; f < faces.length; f++) {
            int shade = shades[f] + tint;
            for (int corner : faces[f]) {
                buffer.addVertex(graphics.pose().last().pose(), x + (corner & 1) * size,
                                y + ((corner >> 1) & 1) * size, z + ((corner >> 2) & 1) * size)
                        .setColor(shade, shade, shade, alpha);
            }
        }
    }

    private void applyPose() {
        // The walk test always moves forward, at the speed its floor shows
        float forward = walkTest == TEST_WALK ? FbaniPlayback.WALK_SPEED / FbaniPlayback.RUN_SPEED
                : walkTest == TEST_RUN || moving == 1 ? 1.0F : moving == 2 ? -1.0F : 0.0F;
        float right = walkTest != TEST_OFF ? 0.0F : moving == 3 ? -1.0F : moving == 4 ? 1.0F : 0.0F;
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            FbaniRig.place(part, i, pose, 0.0F, 0.0F);
            FbaniRig.sway(i, pose, animation.sway, forward, right);
            part.x = FbaniRig.POSITION.x;
            part.y = FbaniRig.POSITION.y;
            part.z = FbaniRig.POSITION.z;
            part.xRot = FbaniRig.ANGLES.x;
            part.yRot = FbaniRig.ANGLES.y;
            part.zRot = FbaniRig.ANGLES.z;
        }
        // The outer skin layer follows its part
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }

    private void drawTimeline(GuiGraphics graphics) {
        int top = height - 46, bottom = height - 28;
        graphics.fill(4, top, width - 4, bottom, 0x90000000);

        // Skip grid lines that would be closer than 4 pixels
        int step = Math.max(1, (int) Math.ceil(4.0 * length / (width - 16)));
        if (step > 1) {
            step = (step + 4) / 5 * 5;
        }
        for (int t = 0; t <= length; t += step) {
            int x = timelineX(t);
            graphics.fill(x, bottom - (t % 20 == 0 ? 8 : 4), x + 1, bottom, 0xFF707070);
        }
        List<FbaniAnimation.Key> keys = animation.keys();
        int current = currentTick();
        for (int i = 0, size = keys.size(); i < size; i++) {
            int tick = keys.get(i).tick;
            int x = timelineX(tick);
            graphics.fill(x - 2, top + 3, x + 3, top + 10, tick == current ? 0xFFFFFF55 : 0xFFDD8800);
        }
        int x = timelineX(time);
        graphics.fill(x, top, x + 1, bottom, 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        setFocused(null); // so shortcuts work again after typing a name
        if (button != 0) {
            return false;
        }
        if (y >= height - 46 && y < height - 28) {
            int tick = tickAtX(x);
            seek(tick);
            drag = DRAG_TIME;
            // Grabbing a marker moves that key
            int reach = Math.max(1, 4 * length / (width - 16));
            for (int d = 0; d <= reach; d++) {
                int near = animation.find(tick - d) >= 0 ? tick - d
                        : animation.find(tick + d) >= 0 ? tick + d : -1;
                if (near >= 0 && Math.abs(timelineX(near) - x) <= 4) {
                    seek(near);
                    beginEdit();
                    dragTick = near;
                    drag = DRAG_KEY;
                    break;
                }
            }
            return true;
        }
        if (x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            drag = DRAG_VIEW;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) {
        if (drag == DRAG_VIEW) {
            yaw += (float) dragX;
            pitch = Math.max(-90.0F, Math.min(90.0F, pitch - (float) dragY));
        } else if (drag == DRAG_TIME) {
            seek(tickAtX(x));
        } else if (drag == DRAG_KEY) {
            int to = tickAtX(x);
            if (to != dragTick && animation.find(to) < 0) {
                changing();
                animation.move(dragTick, to);
                dragTick = to;
                time = to;
            }
        } else {
            return super.mouseDragged(x, y, button, dragX, dragY);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        drag = DRAG_NONE;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (super.mouseScrolled(x, y, scrollX, scrollY)) {
            return true;
        }
        if (x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            zoom = Math.max(0.3F, Math.min(3.0F, zoom * (scrollY > 0 ? 1.1F : 1.0F / 1.1F)));
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!(getFocused() instanceof EditBox)) {
            if (hasControlDown()) {
                switch (key) {
                    case GLFW.GLFW_KEY_S -> save();
                    case GLFW.GLFW_KEY_Z -> undo();
                    case GLFW.GLFW_KEY_C -> copyPose();
                    case GLFW.GLFW_KEY_V -> pastePose();
                    default -> {
                        return super.keyPressed(key, scanCode, modifiers);
                    }
                }
                return true;
            }
            switch (key) {
                case GLFW.GLFW_KEY_SPACE -> togglePlay();
                case GLFW.GLFW_KEY_K -> addKey();
                case GLFW.GLFW_KEY_M -> {
                    toggleMirror();
                    rebuildWidgets(); // to relabel the button
                }
                case GLFW.GLFW_KEY_DELETE -> deleteKey();
                case GLFW.GLFW_KEY_LEFT -> seek(currentTick() - 1);
                case GLFW.GLFW_KEY_RIGHT -> seek(currentTick() + 1);
                default -> {
                    return super.keyPressed(key, scanCode, modifiers);
                }
            }
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    // ---------------------------------------------------------------- widgets

    /**
     * A number box: drag sideways or scroll to change it, right click for zero. Hold shift for
     * fine steps. Angles wrap at 360; moves stop at FbaniAnimation.MAX_MOVE.
     */
    private class DragField extends AbstractWidget {
        private final int channel;
        private float shown = Float.NaN;
        private float raw;
        private float applied; // how far this drag has turned the part so far

        DragField(int x, int y, int w, int h, int channel) {
            super(x, y, w, h, Component.empty());
            this.channel = channel;
        }

        private float current() {
            animation.sample(time, pose);
            return pose[selected * FbaniAnimation.CHANNELS + channel];
        }

        private float step() {
            float step = channel < 3 ? 1.0F : 0.25F;
            return hasShiftDown() ? step / 5.0F : step;
        }

        private void set(float value) {
            setValue(channel, value);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // render() has already sampled the pose for this frame
            float value = pose[selected * FbaniAnimation.CHANNELS + channel];
            if (value != shown) {
                shown = value;
                setMessage(Component.literal(CHANNEL_NAMES[channel] + ": " + FbaniAnimation.number(value)));
            }
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    isHovered() ? 0xC0505050 : 0xA0202020);
            graphics.drawCenteredString(font, getMessage(), getX() + width / 2,
                    getY() + (height - 8) / 2, 0xFFFFFF);
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button == 1 && isMouseOver(x, y)) {
                beginEdit();
                set(0.0F);
                return true;
            }
            return super.mouseClicked(x, y, button);
        }

        @Override
        public void onClick(double x, double y) {
            beginEdit();
            raw = channel < 3 ? 0.0F : current();
            applied = 0.0F;
        }

        @Override
        protected void onDrag(double x, double y, double dragX, double dragY) {
            float step = step();
            raw += (float) dragX * step;
            if (channel < 3) {
                float total = Math.round(raw / step) * step;
                turn(channel, total - applied);
                applied = total;
                return;
            }
            // Without this, dragging past the limit would have to be dragged all the way back
            raw = Math.max(-FbaniAnimation.MAX_MOVE, Math.min(FbaniAnimation.MAX_MOVE, raw));
            set(Math.round(raw / step) * step);
        }

        @Override
        public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
            // Shift turns the wheel sideways on some systems
            double amount = scrollY != 0 ? scrollY : scrollX;
            if (amount == 0) {
                return false;
            }
            beginEdit();
            float change = Math.signum((float) amount) * step();
            if (channel < 3) {
                turn(channel, change);
            } else {
                set(current() + change);
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
