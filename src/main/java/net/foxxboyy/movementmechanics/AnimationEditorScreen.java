package net.foxxboyy.movementmechanics;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import org.lwjgl.glfw.GLFW;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;

public class AnimationEditorScreen extends Screen {
    private static final String[] PART_NAMES = {"Head", "Body", "Right arm", "Left arm", "Right leg", "Left leg", "Tool"};
    private static final String[] CHANNEL_NAMES = {"X", "Y", "Z", "Right", "Up", "Forward"};
    private static final int UNDO_LIMIT = 100;
    private static final int DRAG_NONE = 0, DRAG_VIEW = 1, DRAG_TIME = 2, DRAG_KEY = 3;
    private static final String[] LAYER_NAMES = {"Head", "Body", "R arm", "L arm", "R leg", "L leg", "Tool"};
    private static final int ROW = 8, TIMELINE_HEIGHT = ROW * 7, TIMELINE_LEFT = 84, LABEL_WIDTH = 30;

    private final Screen parent;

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
    private static final int FLASH_HOLD = 400, FLASH_FADE = 600;
    /** When a part was last clicked; its highlight holds, then fades. */
    private long flashStart;
    private float[] clipboard;
    private boolean editPending;
    private float yaw = 25.0F, pitch = 10.0F, zoom = 1.0F;
    private int drag = DRAG_NONE;
    /** Where the view was pressed: letting go close to here is a click, further away was a turn. */
    private double pressX, pressY;
    private int dragTick;
    /** The layers whose keys are being dragged. */
    private int dragParts;
    private String status = "";
    private long statusSince;
    private int statusHold;
    private static final int STATUS_FADE = 800;
    private boolean mirror;
    private static final int TEST_OFF = 0, TEST_WALK = 1, TEST_RUN = 2, TEST_LADDER = 3;
    /** Forward or up; everything rewound, or climbing down; moving back with the animation playing normally. */
    private static final int AHEAD = 0, REWOUND = 1, WALK_BACKWARDS = 2;
    /** Vanilla ladder speeds in blocks a tick, and the animation ticks a climbed block plays in game. */
    private static final float CLIMB_UP_SPEED = 2.35F / 20.0F, CLIMB_DOWN_SPEED = 3.0F / 20.0F;
    private static final float TICKS_PER_CLIMBED_BLOCK = 12.0F;

    private static final float PIXELS_PER_BLOCK = 16.0F / 0.9375F;
    private int walkTest = TEST_OFF;
    private long testStart;
    private float yawBeforeTest, pitchBeforeTest;
    private Button testButton;
    private Button ladderButton;
    private Button directionButton;
    private int direction = AHEAD;

    private static final String[] PROPS = {"none", "block", "wall"};
    private static final String[] SIDES = {"front", "right", "back", "left"};
    private static final String[] MOVES = {"still", "forward", "back", "left", "right"};
    private boolean viewPanel;
    private boolean floor = true;
    private int prop;
    private int propSide;
    private int propGap = 6;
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

    public static Path saveFolder() {
        return FMLPaths.GAMEDIR.get().resolve("fbanim saves");
    }

    private static FbaniAnimation blank() {
        FbaniAnimation animation = new FbaniAnimation();
        animation.keyAt(0);
        return animation;
    }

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
                new FbaniScreens.Picker(this, "Open animation", false, this::load,
                (from, imported) -> loadImport(imported)))));
        x = topButton(x, 34, "New", () -> confirmDiscard(this::newDocument));
        topButton(x, 46, "Actions", () -> {
            setPlaying(false);
            minecraft.setScreen(new FbaniScreens.Actions(this));
        });

        for (int i = 0; i < PART_NAMES.length; i++) {
            int part = i;
            partButtons[i] = button(4, 28 + i * 13, 76, 12, PART_NAMES[i], () -> {
                select(part);
                flash();
            });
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
            addRenderableWidget(Button.builder(Component.literal(floorLabel()), b -> {
                floor = !floor;
                b.setMessage(Component.literal(floorLabel()));
            }).bounds(width - 104, 126, 100, 16).build());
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

        // Drawn by render() after the model, which would otherwise cover them
        ladderButton = addWidget(Button.builder(Component.literal(ladderLabel()), b -> toggleLadderTest())
                .bounds(viewRight() - 68, viewBottom() - 28, 66, 12).build());
        directionButton = addWidget(Button.builder(Component.literal(directionLabel()), b -> cycleDirection())
                .bounds(viewRight() - 68, viewBottom() - 14, 66, 12).build());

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

    @Override
    public void tick() {
        loadModel();
    }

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
        model.young = false;
        skin = RenderType.entityTranslucent(playerSkin.texture());

        parts = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm,
                model.rightLeg, model.leftLeg};
    }

    private int currentTick() {
        return Math.round(time);
    }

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
            animation.keyAt(currentTick(), 1 << selected).pose[index] = value;
            mirrorSelected();
        }
    }

    private String mirrorLabel() {
        return mirror ? "Mirror: on" : "Mirror: off";
    }

    private void toggleMirror() {
        mirror = !mirror;
    }

    private void mirrorSelected() {
        int other = FbaniAnimation.partner(selected);
        if (!mirror || other < 0) {
            return;
        }
        // The partner's layer gets a key wherever this one has one, so the two move alike
        if (animation.keyed(currentTick(), 1 << selected) != 0 && animation.keyed(currentTick(), 1 << other) == 0) {
            changing();
            animation.keyAt(currentTick(), 1 << other);
        }
        animation.sample(time, pose);
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            float wanted = FbaniAnimation.mirrored(c, pose[selected * FbaniAnimation.CHANNELS + c]);
            int index = other * FbaniAnimation.CHANNELS + c;
            if (pose[index] != wanted) {
                changing();
                animation.keyAt(currentTick(), 1 << other).pose[index] = wanted;
            }
        }
    }

    private void turn(int axis, float degrees) {
        if (degrees == 0.0F) {
            return;
        }
        animation.sample(time, pose);
        int base = selected * FbaniAnimation.CHANNELS;
        int body = FbaniAnimation.CHANNELS;
        float rad = (float) (Math.PI / 180.0);
        org.joml.Quaternionf parent = new org.joml.Quaternionf();
        if (base != body) {
            parent.rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad);
        }
        if (selected == FbaniAnimation.TOOL) {
            int arm = 2 * FbaniAnimation.CHANNELS;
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
        float[] key = animation.keyAt(currentTick(), 1 << selected).pose;
        for (int i = 0; i < 3; i++) {
            key[base + i] = FbaniAnimation.limit(base + i, net.minecraft.util.Mth.wrapDegrees(best[i]));
        }
        mirrorSelected();
    }

    /** The layers a key command works on: the selected one, its partner with Mirror, or all with Shift. */
    private int keyParts() {
        if (hasShiftDown()) {
            return FbaniAnimation.ALL_PARTS;
        }
        int other = FbaniAnimation.partner(selected);
        return 1 << selected | (mirror && other >= 0 ? 1 << other : 0);
    }

    private void addKey() {
        beginEdit();
        int wanted = keyParts();
        if (animation.keyed(currentTick(), wanted) != wanted) {
            changing();
            animation.keyAt(currentTick(), wanted);
        }
    }

    private void deleteKey() {
        beginEdit();
        int found = animation.keyed(currentTick(), keyParts());
        boolean last = animation.keys().size() == 1 && animation.keyed(currentTick(), ~found) == 0;
        if (found != 0 && !last) {
            changing();
            animation.remove(currentTick(), found);
        }
    }

    private void resetPart() {
        beginEdit();
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            setValue(c, 0.0F);
        }
        mirrorSelected();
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
            partButtons[i].active = i != part;
        }
        if (part == FbaniAnimation.TOOL && tool == 0) {
            holdTool(1);
        }
    }

    private void flash() {
        flashStart = Util.getMillis();
    }

    /** To the next key on the selected layer, or on any layer with Shift. */
    private void jumpKey(int direction) {
        setPlaying(false);
        int wanted = hasShiftDown() ? FbaniAnimation.ALL_PARTS : 1 << selected;
        for (int tick = currentTick() + direction; tick >= 0 && tick <= FbaniAnimation.MAX_TICK; tick += direction) {
            if (animation.keyed(tick, wanted) != 0) {
                time = tick;
                return;
            }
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
            walkTest = TEST_OFF;
            yaw = yawBeforeTest;
            pitch = pitchBeforeTest;
            updateTestLabels();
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

    private void cycleWalkTest() {
        if (walkTest == TEST_RUN) {
            setPlaying(false);
            return;
        }
        startTest(walkTest == TEST_WALK ? TEST_RUN : TEST_WALK);
    }

    private void toggleLadderTest() {
        if (walkTest == TEST_LADDER) {
            setPlaying(false);
            return;
        }
        startTest(TEST_LADDER);
    }

    private void startTest(int test) {
        if (animation.lastTick() == 0) {
            showStatus("Add a second key first");
            return;
        }
        if (walkTest == TEST_OFF) {
            yawBeforeTest = yaw;
            pitchBeforeTest = pitch;
            setPlaying(true);
        }
        // Walking is seen from the side, climbing from behind and to the side so the ladder is not in the way
        if (walkTest == TEST_OFF || walkTest == TEST_LADDER || test == TEST_LADDER) {
            yaw = test == TEST_LADDER ? 130.0F : 90.0F;
            pitch = 10.0F;
        }
        walkTest = test;
        testStart = Util.getMillis();
        updateTestLabels();
    }

    private void cycleDirection() {
        if (walkTest == TEST_LADDER) {
            direction = direction == AHEAD ? REWOUND : AHEAD;
        } else {
            direction = (direction + 1) % 3;
        }
        testStart = Util.getMillis();
        updateTestLabels();
    }

    private String ladderLabel() {
        return walkTest == TEST_LADDER ? "Climbing" : "Ladder test";
    }

    private String directionLabel() {
        if (walkTest == TEST_LADDER) {
            return direction == AHEAD ? "Up" : "Down";
        }
        return direction == AHEAD ? "Forward" : direction == REWOUND ? "Reversed" : "Walk back";
    }

    private void updateTestLabels() {
        testButton.setMessage(Component.literal(testLabel()));
        ladderButton.setMessage(Component.literal(ladderLabel()));
        directionButton.setMessage(Component.literal(directionLabel()));
    }

    /** How far the climb in the ladder test has got, in blocks; going down counts below zero. */
    private float climbedBlocks() {
        float ticks = (Util.getMillis() - testStart) / 50.0F;
        return ticks * (direction == AHEAD ? CLIMB_UP_SPEED : -CLIMB_DOWN_SPEED);
    }

    private static float wrap(float value, float size) {
        return (value % size + size) % size;
    }

    private void changeSpeed(int direction) {
        int hundredths = Math.round(animation.speed * 100.0F) + direction * (hasShiftDown() ? 1 : 5);
        float speed = Math.max(FbaniAnimation.MIN_SPEED, Math.min(FbaniAnimation.MAX_SPEED, hundredths / 100.0F));
        if (speed == animation.speed) {
            return;
        }
        if (walkTest == TEST_OFF) {
            setPlaying(false);
        }
        editPending = true;
        changing();
        animation.speed = speed;
    }

    private class SwaySlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        SwaySlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), 0.0);
            sync();
        }

        void sync() {
            active = selected != FbaniAnimation.TOOL;
            value = animation.sway[selected] / FbaniAnimation.MAX_SWAY;
            updateMessage();
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            beginEdit();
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
            if (last == 0) {
                time = 0.0F;
                return;
            }
            float played;
            if (walkTest == TEST_LADDER) {
                played = climbedBlocks() * TICKS_PER_CLIMBED_BLOCK;
            } else {
                float ticks = (now - testStart) / 50.0F;
                played = direction == REWOUND ? -ticks : ticks;
            }
            time = wrap(played * animation.speed, last);
            return;
        }
        time += (now - lastFrame) / 50.0F * animation.speed;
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

    private void showStatus(String text) {
        status = text;
        statusSince = Util.getMillis();
        statusHold = 1500;
    }

    private void showError(String text) {
        showStatus(text);
        statusHold = 5000;
    }

    private void drawStatus(GuiGraphics graphics) {
        long left = statusHold + STATUS_FADE - (Util.getMillis() - statusSince);
        int alpha = (int) (255 * Math.min(left, STATUS_FADE) / STATUS_FADE);

        if (!status.isEmpty() && alpha >= 4) {
            graphics.drawString(font, status, 86, 29, alpha << 24 | 0xFFFF55);
        }
    }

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
        if (Files.exists(file)) {
            setPlaying(false);
            String warning = file.equals(openFile)
                    ? "The saved version will be replaced. This cannot be undone."
                    : "A different animation already has this name. It will be lost.";
            minecraft.setScreen(new ConfirmScreen(yes -> {
                if (yes) {
                    write(file);
                }
                minecraft.setScreen(this);
            }, Component.literal("Warning: overwrite " + file.getFileName() + "?"), Component.literal(warning),
                    Component.literal("Yes, I'm sure"), Component.literal("Cancel")));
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
            animation.trimLayers();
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

    /** Another format, converted. No file is written until Save. */
    private void loadImport(AnimationImport.Imported imported) {
        animation = imported.animation();
        animation.trimLayers();
        undo.clear();
        name = imported.name();
        openFile = null;
        dirty = true;
        length = Math.max(20, animation.lastTick());
        time = 0.0F;
        showStatus("Imported " + name + ", not saved yet");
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

    private int viewRight() {
        return width - 108;
    }

    private int timelineTop() {
        return height - 28 - TIMELINE_HEIGHT;
    }

    private int viewBottom() {
        return timelineTop() - 4;
    }

    private int trackStart() {
        return TIMELINE_LEFT + LABEL_WIDTH + 3;
    }

    private int trackWidth() {
        return Math.max(1, viewRight() - 3 - trackStart());
    }

    private int timelineX(float tick) {
        return trackStart() + Math.round(trackWidth() * tick / length);
    }

    private int tickAtX(double x) {
        double tick = (x - trackStart()) * length / trackWidth();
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
        graphics.drawManaged(() -> drawTimeline(graphics));

        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(0.0F, 0.0F, 2500.0F);
        ladderButton.render(graphics, mouseX, mouseY, partialTick);
        directionButton.render(graphics, mouseX, mouseY, partialTick);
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
        stack.translate((left + right) / 2.0F, (top + bottom) / 2.0F, 1000.0F);
        float scale = (bottom - top) / 3.0F * zoom;

        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.XP.rotationDegrees(pitch));
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.translate(0.0F, -0.5F, 0.0F);
        Lighting.setupForEntityInInventory();
        VertexConsumer buffer = graphics.bufferSource().getBuffer(skin);
        model.renderToBuffer(stack, buffer, 0xF000F0, OverlayTexture.NO_OVERLAY);
        if (!toolStack.isEmpty()) {
            drawTool(graphics);
        }
        graphics.flush();
        drawFlash(graphics);

        if (walkTest == TEST_LADDER) {
            drawLadder(graphics);
        } else {
            if (floor && pitch >= 0.0F) {
                drawFloor(graphics);
            }
            if (prop != 0) {
                drawProp(graphics);
            }
        }
        stack.popPose();
        Lighting.setupFor3DItems();
        graphics.disableScissor();
    }

    /** The part drawn under this point of the view, or -1. The body's parts win over the tool. */
    private int partAt(double x, double y) {
        int left = 84, top = 28, right = viewRight(), bottom = viewBottom();
        // The same placing as drawModel, so the hit boxes sit where the model is seen
        PoseStack stack = new PoseStack();
        stack.translate((left + right) / 2.0F, (top + bottom) / 2.0F, 1000.0F);
        float scale = (bottom - top) / 3.0F * zoom;
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.XP.rotationDegrees(pitch));
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.translate(0.0F, -0.5F, 0.0F);

        int[] hit = {-1};
        float[] nearest = {Float.MAX_VALUE};
        for (int i = 0; i < parts.length; i++) {
            int part = i;
            parts[i].visit(stack, (pose, path, index, cube) -> {
                float distance = rayHit(pose.pose(), x, y,
                        new org.joml.Vector3f(cube.minX, cube.minY, cube.minZ).div(16.0F),
                        new org.joml.Vector3f(cube.maxX, cube.maxY, cube.maxZ).div(16.0F));
                if (distance < nearest[0]) {
                    nearest[0] = distance;
                    hit[0] = part;
                }
            });
        }
        if (hit[0] < 0 && !toolStack.isEmpty()) {
            placeTool(stack);
            float distance = rayHit(stack.last().pose(), x, y,
                    new org.joml.Vector3f(0.0F, 0.0F, 7.0F / 16.0F), new org.joml.Vector3f(1.0F, 1.0F, 9.0F / 16.0F));
            if (distance < Float.MAX_VALUE) {
                return FbaniAnimation.TOOL;
            }
        }
        return hit[0];
    }

    /** The same steps as drawTool, then the item model's own placing. */
    private void placeTool(PoseStack stack) {
        model.translateToHand(HumanoidArm.RIGHT, stack);
        FbaniTool.apply(pose, stack);
        stack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        stack.mulPose(Axis.YP.rotationDegrees(180.0F));
        stack.translate(1.0F / 16.0F, 0.125F, -0.625F);
        Minecraft.getInstance().getItemRenderer().getModel(toolStack, null, null, 0).getTransforms()
                .getTransform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND).apply(false, stack);
        stack.translate(-0.5F, -0.5F, -0.5F);
    }

    /** A see-through shell over the part that was just clicked. */
    private void drawFlash(GuiGraphics graphics) {
        long left = FLASH_HOLD + FLASH_FADE - (Util.getMillis() - flashStart);
        if (left <= 0) {
            return;
        }
        int alpha = (int) (150 * Math.min(left, FLASH_FADE) / FLASH_FADE);
        if (alpha <= 0) {
            return;
        }
        int color = alpha << 24 | 0xFFFF55;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        PoseStack stack = graphics.pose();
        if (selected < parts.length) {
            // Just outside the skin's outer layer; the hat stands further out than the rest
            float grow = (selected == 0 ? 0.6F : 0.35F) / 16.0F;
            parts[selected].visit(stack, (placed, path, index, cube) -> box(buffer, placed.pose(),
                    cube.minX / 16.0F - grow, cube.minY / 16.0F - grow, cube.minZ / 16.0F - grow,
                    cube.maxX / 16.0F + grow, cube.maxY / 16.0F + grow, cube.maxZ / 16.0F + grow, color));
        } else if (!toolStack.isEmpty()) {
            stack.pushPose();
            placeTool(stack);
            box(buffer, stack.last().pose(), 0.0F, 0.0F, 7.0F / 16.0F, 1.0F, 1.0F, 9.0F / 16.0F, color);
            stack.popPose();
        }
        graphics.flush();
    }

    private static void box(VertexConsumer buffer, org.joml.Matrix4f matrix, float x0, float y0, float z0,
                            float x1, float y1, float z1, int color) {
        int[][] faces = {{0, 1, 3, 2}, {4, 6, 7, 5}, {0, 2, 6, 4}, {1, 5, 7, 3}, {0, 4, 5, 1}, {2, 3, 7, 6}};
        for (int[] face : faces) {
            for (int corner : face) {
                buffer.addVertex(matrix, (corner & 1) == 0 ? x0 : x1, (corner & 2) == 0 ? y0 : y1,
                        (corner & 4) == 0 ? z0 : z1).setColor(color);
            }
        }
    }

    /** How far into the screen a box is under this point, or MAX_VALUE if it isn't there. */
    private static float rayHit(org.joml.Matrix4f placed, double x, double y,
                                org.joml.Vector3f min, org.joml.Vector3f max) {
        org.joml.Matrix4f back = new org.joml.Matrix4f(placed).invert();
        org.joml.Vector3f from = back.transformPosition(new org.joml.Vector3f((float) x, (float) y, 5000.0F));
        org.joml.Vector3f towards = back.transformDirection(new org.joml.Vector3f(0.0F, 0.0F, -1.0F));
        org.joml.Vector2f span = new org.joml.Vector2f();
        return org.joml.Intersectionf.intersectRayAab(from, towards, min, max, span) ? span.x : Float.MAX_VALUE;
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
            case 6 -> new ItemStack(ModItems.HOOK);
            default -> ItemStack.EMPTY;
        };
        if (toolButton != null) {
            toolButton.setMessage(Component.literal(toolLabel()));
        }
    }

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

    private String floorLabel() {
        return floor ? "Floor: on" : "Floor: off";
    }

    private void drawFloor(GuiGraphics graphics) {
        float block = PIXELS_PER_BLOCK / 16.0F;
        float tile = block / 2.0F;
        float moved = 0.0F;
        if (walkTest != TEST_OFF) {
            float speed = walkTest == TEST_RUN ? FbaniPlayback.RUN_SPEED : FbaniPlayback.WALK_SPEED;
            float distance = (Util.getMillis() - testStart) / 50.0F * speed * block;
            moved = wrap(direction == AHEAD ? distance : -distance, block);
        }
        float edge = 4.5F * tile;
        float y = 1.5F;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        org.joml.Matrix4f matrix = graphics.pose().last().pose();
        for (int across = -4; across <= 4; across++) {
            float x0 = (across - 0.5F) * tile;
            float x1 = x0 + tile;
            for (int along = -6; along <= 4; along++) {
                float z0 = Math.max(-edge, (along - 0.5F) * tile + moved);
                float z1 = Math.min(edge, (along + 0.5F) * tile + moved);
                if (z0 >= z1) {
                    continue;
                }
                int color = ((across + along) & 1) == 0 ? 0xFF4A7A3A : 0xFF6FA354;
                buffer.addVertex(matrix, x0, y, z0).setColor(color);
                buffer.addVertex(matrix, x0, y, z1).setColor(color);
                buffer.addVertex(matrix, x1, y, z1).setColor(color);
                buffer.addVertex(matrix, x1, y, z0).setColor(color);
            }
        }
        graphics.flush();
    }

    /** A ladder against the front of the player, sliding past as they climb. */
    private void drawLadder(GuiGraphics graphics) {
        float block = PIXELS_PER_BLOCK / 16.0F;
        float pixel = block / 16.0F;
        float spacing = 4.0F * pixel;
        float moved = wrap(climbedBlocks() * block, spacing);
        float top = -1.5F, bottom = 2.5F;
        // The player's hitbox is 0.6 wide, so the ladder is 0.3 of a block in front of the middle
        float near = -0.3F * block;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        org.joml.Matrix4f matrix = graphics.pose().last().pose();
        for (float y = top + moved; y < bottom; y += spacing) {
            box(buffer, matrix, -7.0F * pixel, y, near - pixel, 7.0F * pixel, y + pixel, near, 0xFFB08850);
        }
        for (int side = -1; side <= 1; side += 2) {
            float x = side * 5.0F * pixel;
            box(buffer, matrix, x - pixel, top, near - 2.0F * pixel, x + pixel, bottom, near - pixel, 0xFF7A5A30);
        }
        graphics.flush();
    }

    private void drawProp(GuiGraphics graphics) {
        float size = PIXELS_PER_BLOCK / 16.0F;
        float out = propGap / 16.0F + size / 2.0F;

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
                float bottom = 1.5F - up * size;
                cube(graphics, buffer, x, bottom - size, z, size, (across + up) % 2 == 0 ? 0 : 20, alpha);
            }
        }
        graphics.flush();
    }

    private void cube(GuiGraphics graphics, VertexConsumer buffer, float x, float y, float z,
                      float size, int tint, int alpha) {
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
        float way = direction == AHEAD ? 1.0F : -1.0F;
        float forward = walkTest == TEST_WALK ? way * FbaniPlayback.WALK_SPEED / FbaniPlayback.RUN_SPEED
                : walkTest == TEST_RUN ? way : walkTest == TEST_LADDER ? 0.0F
                : moving == 1 ? 1.0F : moving == 2 ? -1.0F : 0.0F;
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

        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }

    private void drawTimeline(GuiGraphics graphics) {
        int top = timelineTop(), bottom = top + TIMELINE_HEIGHT;
        graphics.fill(TIMELINE_LEFT, top, viewRight(), bottom, 0x90000000);

        int step = Math.max(1, (int) Math.ceil(4.0 * length / trackWidth()));
        if (step > 1) {
            step = (step + 4) / 5 * 5;
        }
        for (int t = 0; t <= length; t += step) {
            int x = timelineX(t);
            graphics.fill(x, top, x + 1, bottom, t % 20 == 0 ? 0x60FFFFFF : 0x20FFFFFF);
        }
        List<FbaniAnimation.Key> keys = animation.keys();
        int current = currentTick();
        for (int part = 0; part < LAYER_NAMES.length; part++) {
            int y = top + part * ROW;
            if (part == selected) {
                graphics.fill(TIMELINE_LEFT, y, viewRight(), y + ROW, 0x40FFFFFF);
            }
            graphics.drawString(font, LAYER_NAMES[part], TIMELINE_LEFT + 2, y,
                    part == selected ? 0xFFFF55 : 0xAAAAAA);
            for (FbaniAnimation.Key key : keys) {
                if (key.has(part)) {
                    int x = timelineX(key.tick);
                    graphics.fill(x - 2, y + 1, x + 3, y + 7, key.tick == current ? 0xFFFFFF55 : 0xFFDD8800);
                }
            }
        }
        int x = timelineX(time);
        graphics.fill(x, top, x + 1, bottom, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        setFocused(null);
        if (button != 0) {
            return false;
        }
        if (x >= TIMELINE_LEFT && x < viewRight() && y >= timelineTop() && y < timelineTop() + TIMELINE_HEIGHT) {
            int part = Math.min(LAYER_NAMES.length - 1, (int) ((y - timelineTop()) / ROW));
            if (part != selected) {
                select(part);
                flash();
            }
            if (x < TIMELINE_LEFT + LABEL_WIDTH) {
                return true;
            }
            int tick = tickAtX(x);
            seek(tick);
            drag = DRAG_TIME;

            int reach = Math.max(1, 4 * length / trackWidth() + 1);
            for (int d = 0; d <= reach; d++) {
                int near = animation.keyed(tick - d, 1 << part) != 0 ? tick - d
                        : animation.keyed(tick + d, 1 << part) != 0 ? tick + d : -1;
                if (near >= 0 && Math.abs(timelineX(near) - x) <= 4) {
                    seek(near);
                    beginEdit();
                    dragTick = near;
                    dragParts = animation.keyed(near, keyParts());
                    drag = DRAG_KEY;
                    break;
                }
            }
            return true;
        }
        if (x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            drag = DRAG_VIEW;
            pressX = x;
            pressY = y;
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
            if (to != dragTick && animation.keyed(to, dragParts) == 0) {
                changing();
                animation.move(dragTick, to, dragParts);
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
        if (drag == DRAG_VIEW && button == 0 && Math.abs(x - pressX) <= 3 && Math.abs(y - pressY) <= 3) {
            int part = partAt(x, y);
            if (part >= 0) {
                select(part);
                flash();
            }
        }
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
                    rebuildWidgets();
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

    private class DragField extends AbstractWidget {
        private final int channel;
        private float shown = Float.NaN;
        private float raw;
        private float applied;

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

            raw = Math.max(-FbaniAnimation.MAX_MOVE, Math.min(FbaniAnimation.MAX_MOVE, raw));
            set(Math.round(raw / step) * step);
        }

        @Override
        public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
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

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
    public static class MenuButton {
        @SubscribeEvent
        public static void onScreenInit(ScreenEvent.Init.Post event) {
            if (event.getScreen() instanceof TitleScreen title) {
                event.addListener(Button.builder(Component.literal("Animation Editor"),
                                button -> Minecraft.getInstance().setScreen(new AnimationEditorScreen(title)))
                        .bounds(4, 4, 100, 20)
                        .build());
            } else if (event.getScreen() instanceof PauseScreen pause) {
                event.addListener(Button.builder(Component.literal("Animations"),
                                button -> Minecraft.getInstance().setScreen(new FbaniScreens.Actions(pause)))
                        .bounds(4, 4, 100, 20)
                        .build());
            }
        }
    }
}
