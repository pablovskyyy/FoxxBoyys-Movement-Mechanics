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
    private static final String[] PART_NAMES = {"Head", "Body", "Right arm", "Left arm", "Right leg", "Left leg", "Tool", "Off tool"};
    private static final String[] CHANNEL_NAMES = {"X", "Y", "Z", "Right", "Up", "Forward"};
    private static final int UNDO_LIMIT = 100;
    private static final int DRAG_NONE = 0, DRAG_VIEW = 1, DRAG_TIME = 2, DRAG_KEY = 3, DRAG_GIZMO = 4, DRAG_PAN = 5;
    /** How far the camera has been moved across the screen, in pixels. */
    private float panX, panY;
    /** Handle sizes in screen pixels, and how much Shift slows a drag. */
    private static final float ARROW = 40.0F, RING = 26.0F, FINE = 0.2F;
    private static final int RING_STEPS = 40;
    private static final int[] AXIS_COLORS = {0xFFE04040, 0xFF40C040, 0xFF4080FF};
    private static final String[] LAYER_NAMES = {"Head", "Body", "R arm", "L arm", "R leg", "L leg", "Tool", "Off tool"};
    private static final int HEADER = 18, TIMELINE_LEFT = 84, LABEL_WIDTH = 30;

    private static final String[] BACKDROPS = {"dim", "black", "gray", "white", "sky"};
    private static final int[] BACKDROP_COLORS = {0x60000000, 0xFF000000, 0xFF505050, 0xFFD8D8D8, 0xFF7FB2E5};
    private static final String[] FLOORS = {"grass", "stone", "sand", "dark"};
    private static final int[][] FLOOR_COLORS = {{0xFF4A7A3A, 0xFF6FA354}, {0xFF6E6E6E, 0xFF8C8C8C},
            {0xFFC8B57A, 0xFFDDCC96}, {0xFF202024, 0xFF34343A}};
    private static final String[] KEY_COLOR_NAMES = {"orange", "blue", "green", "pink"};
    private static final int[] KEY_COLORS = {0xFFDD8800, 0xFF3388DD, 0xFF33AA55, 0xFFCC55AA};
    private static final String[] ROWS = {"small", "medium", "large"};
    private static final int[] ROW_HEIGHTS = {8, 10, 12};
    private static final String[] FLASHES = {"quick", "slow", "off"};
    private static final int PANEL_VALUES = 0, PANEL_VIEW = 1, PANEL_STYLE = 2;
    private static final String[] PANEL_BUTTONS = {"View", "Style", "Move"};
    private int backdrop, floorColor, keyColor, rowSize, flashStyle;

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
    /** The layer being worked on, or NONE. */
    private int selected = -1;
    private static final int NONE = -1;
    /** A bit for each part selected along with the main one (Ctrl+click). */
    private int extra;
    private static final int SELECTED_ALPHA = 55;
    private static final int FLASH_HOLD = 60, FLASH_FADE = 190;
    /** When a part was last clicked; its highlight holds, then fades. */
    private long flashStart;
    private record Frame(int offset, int part, float[] values) {}

    private List<Frame> clipboard;
    /** The keys picked on the timeline: tick to a bit for each layer. */
    private final java.util.TreeMap<Integer, Integer> selection = new java.util.TreeMap<>();
    /** What was clicked, to narrow the selection to it if the mouse is let go without dragging. */
    private int clickedParts;
    private boolean dragMoved;
    private EditBox lengthBox;
    /** The handle being dragged: channels 0 to 2 are the rings, 3 to 5 the arrows. */
    private Handle grabbed;
    private float gizmoRaw;
    /** The part's movement when an arrow was grabbed. */
    private final float[] gizmoStart = new float[3];
    /** Every part's movement channels as they were when a move arrow was grabbed. */
    private final float[] moveStart = new float[FbaniAnimation.POSE_SIZE];
    /** How far the timeline is zoomed in, and the tick at its left edge. */
    private float timeZoom = 1.0F, timeScroll;
    private static final int MIN_SHOWN_TICKS = 5;
    /** What a right click does on each button with several choices: go to the one before. */
    private final java.util.Map<Button, Runnable> rightClicks = new java.util.LinkedHashMap<>();
    private Button loopStartButton, loopEndButton;
    private boolean editPending;
    private float yaw = 25.0F, pitch = 10.0F, zoom = 1.0F;
    private int drag = DRAG_NONE;
    /** Where the view was pressed: letting go close to here is a click, further away was a turn. */
    private double pressX, pressY;
    private int dragTick;
    private String status = "";
    private long statusSince;
    private int statusHold;
    private static final int STATUS_FADE = 800;
    private boolean mirror;
    /** In the order the test button goes through them. */
    private static final int TEST_OFF = 0, TEST_WALK = 1, TEST_RUN = 2, TEST_WALK_BACK = 3,
            TEST_CLIMB = 4, TEST_WALL_LEFT = 5, TEST_WALL_RIGHT = 6;
    private static final String[] TEST_NAMES = {"Test", "Walking", "Running", "Walk back",
            "Climbing", "Wall run L", "Wall run R"};
    private static final float MIN_TEST_SPEED = 0.1F, MAX_TEST_SPEED = 2.0F;
    /** Vanilla ladder climbing speed in blocks a tick, and the animation ticks a climbed block plays in game. */
    private static final float CLIMB_SPEED = 2.35F / 20.0F;
    private static final float TICKS_PER_CLIMBED_BLOCK = 12.0F;

    private static final float PIXELS_PER_BLOCK = 16.0F / 0.9375F;
    private int walkTest = TEST_OFF;
    /** Ticks the test has run for, counted faster or slower by the test speed. */
    private float testTicks;
    private float testSpeed = 1.0F;
    private float yawBeforeTest, pitchBeforeTest;
    private Button testButton;
    private TestSpeedSlider testSpeedSlider;

    private static final String[] PROPS = {"none", "block", "wall"};
    private static final String[] SIDES = {"front", "right", "back", "left"};
    private static final String[] MOVES = {"still", "forward", "back", "left", "right"};
    private int panel = PANEL_VALUES;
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
    private int offTool;
    private ItemStack offStack = ItemStack.EMPTY;
    private Button offButton;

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
        loadStyle();
    }

    private static Path styleFile() {
        return saveFolder().resolve("editor.properties");
    }

    private void loadStyle() {
        java.util.Properties saved = new java.util.Properties();
        try (var reader = Files.newBufferedReader(styleFile())) {
            saved.load(reader);
        } catch (IOException e) {
            // Nothing saved yet: keep the defaults
        }
        backdrop = choice(saved, "backdrop", BACKDROPS);
        floorColor = choice(saved, "floor", FLOORS);
        keyColor = choice(saved, "keys", KEY_COLOR_NAMES);
        rowSize = choice(saved, "rows", ROWS);
        flashStyle = choice(saved, "flash", FLASHES);
    }

    private static int choice(java.util.Properties saved, String key, String[] names) {
        return Math.max(0, java.util.Arrays.asList(names).indexOf(saved.getProperty(key, names[0])));
    }

    private void saveStyle() {
        java.util.Properties saved = new java.util.Properties();
        saved.setProperty("backdrop", BACKDROPS[backdrop]);
        saved.setProperty("floor", FLOORS[floorColor]);
        saved.setProperty("keys", KEY_COLOR_NAMES[keyColor]);
        saved.setProperty("rows", ROWS[rowSize]);
        saved.setProperty("flash", FLASHES[flashStyle]);
        try {
            Files.createDirectories(saveFolder());
            try (var writer = Files.newBufferedWriter(styleFile())) {
                saved.store(writer, "Animation editor style");
            }
        } catch (IOException e) {
            showError("Could not save the style");
        }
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
        rightClicks.clear();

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
            partButtons[i] = button(4, 28 + i * 11, 76, 11, PART_NAMES[i], () -> {
                if (hasControlDown()) {
                    togglePart(part);
                } else {
                    pick(selected == part && extra == 0 ? NONE : part);
                }
            });
        }
        toolButton = button(4, 120, 37, 12, toolLabel(), () -> holdTool((tool + 1) % TOOLS.length));
        rightClicks.put(toolButton, () -> holdTool((tool + TOOLS.length - 1) % TOOLS.length));
        offButton = button(43, 120, 37, 12, offLabel(), () -> holdOffTool((offTool + 1) % TOOLS.length));
        rightClicks.put(offButton, () -> holdOffTool((offTool + TOOLS.length - 1) % TOOLS.length));
        button(4, 133, 37, 12, "Copy", this::copyPose);
        button(43, 133, 37, 12, "Paste", this::pastePose);
        button(4, 146, 37, 12, "Reset", this::resetPart);
        button(43, 146, 37, 12, "Flip", this::flipKeys);
        swaySlider = addRenderableWidget(new SwaySlider(4, 160, 76, 13));
        addRenderableWidget(Button.builder(Component.literal(mirrorLabel()), b -> {
            toggleMirror();
            b.setMessage(Component.literal(mirrorLabel()));
        }).bounds(4, 175, 76, 13).build());
        walkButton = button(4, 190, 76, 13, walkLabel(), () -> {
            beginEdit();
            changing();
            animation.canMove = !animation.canMove;
            walkButton.setMessage(Component.literal(walkLabel()));
        });
        // Rebuilding the buttons keeps the other selected parts
        int kept = extra;
        select(selected);
        extra = kept;
        labelParts();

        if (panel == PANEL_STYLE) {
            cycle(38, "Back: ", BACKDROPS, () -> backdrop, v -> { backdrop = v; saveStyle(); });
            cycle(56, "Floor: ", FLOORS, () -> floorColor, v -> { floorColor = v; saveStyle(); });
            cycle(74, "Keys: ", KEY_COLOR_NAMES, () -> keyColor, v -> { keyColor = v; saveStyle(); });
            cycle(108, "Rows: ", ROWS, () -> rowSize, v -> { rowSize = v; saveStyle(); rebuildWidgets(); });
            cycle(126, "Flash: ", FLASHES, () -> flashStyle, v -> { flashStyle = v; saveStyle(); });
        } else if (panel == PANEL_VIEW) {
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
        testButton = button(width - 104, 166, 62, 16, testLabel(), this::cycleTest);
        rightClicks.put(testButton, this::cycleTestBack);
        Button panelButton = button(width - 40, 166, 36, 16, PANEL_BUTTONS[panel], () -> {
            panel = (panel + 1) % 3;
            rebuildWidgets();
        });
        rightClicks.put(panelButton, () -> {
            panel = (panel + 2) % 3;
            rebuildWidgets();
        });

        // Drawn by render() after the model, which would otherwise cover them
        loopStartButton = addWidget(Button.builder(Component.empty(), b -> setLoopPoint(true))
                .bounds(viewRight() - 92, viewBottom() - 28, 44, 12).build());
        loopEndButton = addWidget(Button.builder(Component.empty(), b -> setLoopPoint(false))
                .bounds(viewRight() - 46, viewBottom() - 28, 44, 12).build());
        testSpeedSlider = addWidget(new TestSpeedSlider(viewRight() - 92, viewBottom() - 14, 90, 12));

        int y = height - 24;
        int left = Math.max(4, (width - 278) / 2);
        button(left, y, 22, 20, "|<", () -> jumpKey(-1));
        playButton = button(left + 24, y, 40, 20, playing ? "Pause" : "Play", this::togglePlay);
        button(left + 66, y, 22, 20, ">|", () -> jumpKey(1));
        button(left + 92, y, 40, 20, "+ Key", this::addKey);
        button(left + 134, y, 40, 20, "- Key", this::deleteKey);
        loopButton = button(left + 178, y, 56, 20, loop ? "Loop: on" : "Loop: off", this::toggleLoop);
        lengthBox = new EditBox(font, left + 237, y + 2, 34, 16, Component.literal("Ticks"));
        lengthBox.setMaxLength(3);
        lengthBox.setFilter(text -> text.matches("\\d*"));
        lengthBox.setValue(Integer.toString(length));
        lengthBox.setResponder(this::typeLength);
        addRenderableWidget(lengthBox);
    }

    private Button walkButton;

    private String walkLabel() {
        return animation.canMove ? "Walkable: on" : "Walkable: off";
    }

    @Override
    public void onFilesDrop(java.util.List<Path> paths) {
        showStatus(FbaniScreens.importDropped(paths));
    }

    private void typeLength(String text) {
        if (text.isEmpty()) {
            return;
        }
        int typed = Integer.parseInt(text);
        if (typed > FbaniAnimation.MAX_TICK) {
            lengthBox.setValue(Integer.toString(FbaniAnimation.MAX_TICK));
        } else if (typed >= 1) {
            // Never shorter than the last key, so no key is lost
            length = Math.max(typed, animation.lastTick());
            time = Math.min(time, length);
        }
    }

    private Button button(int x, int y, int w, int h, String label, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(x, y, w, h).build());
    }

    private void cycle(int y, String label, String[] names, java.util.function.IntSupplier get,
                       java.util.function.IntConsumer set) {
        Button button = addRenderableWidget(Button.builder(Component.literal(label + names[get.getAsInt()]), b -> {
            set.accept((get.getAsInt() + 1) % names.length);
            b.setMessage(Component.literal(label + names[get.getAsInt()]));
        }).bounds(width - 104, y, 100, 16).build());
        rightClicks.put(button, () -> {
            set.accept((get.getAsInt() + names.length - 1) % names.length);
            button.setMessage(Component.literal(label + names[get.getAsInt()]));
        });
    }

    private int topButton(int right, int w, String label, Runnable action) {
        button(right - w, 4, w, 18, label, action);
        return right - w - 2;
    }

    @Override
    public void tick() {
        loadModel();
        // Undo and opening a file change the flag too
        walkButton.setMessage(Component.literal(walkLabel()));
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
        if (selected != NONE) {
            setValue(selected, channel, value);
        }
    }

    private void setValue(int part, int channel, float value) {
        int index = part * FbaniAnimation.CHANNELS + channel;
        value = FbaniAnimation.limit(index, value);
        animation.sample(time, pose);
        if (pose[index] != value) {
            changing();
            animation.keyAt(currentTick(), 1 << part).pose[index] = value;
            mirrorPart(part);
        }
    }

    private String mirrorLabel() {
        return mirror ? "Mirror: on" : "Mirror: off";
    }

    private void toggleMirror() {
        mirror = !mirror;
    }

    private void mirrorSelected() {
        mirrorPart(selected);
    }

    /** Copies a part onto its partner, unless the partner is selected and edited for itself. */
    private void mirrorPart(int part) {
        int other = FbaniAnimation.partner(part);
        if (!mirror || other < 0 || isSelected(other)) {
            return;
        }
        // The partner's layer gets a key wherever this one has one, so the two move alike
        if (animation.keyed(currentTick(), 1 << part) != 0 && animation.keyed(currentTick(), 1 << other) == 0) {
            changing();
            animation.keyAt(currentTick(), 1 << other);
        }
        animation.sample(time, pose);
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            float wanted = FbaniAnimation.mirrored(c, pose[part * FbaniAnimation.CHANNELS + c]);
            int index = other * FbaniAnimation.CHANNELS + c;
            if (pose[index] != wanted) {
                changing();
                animation.keyAt(currentTick(), 1 << other).pose[index] = wanted;
            }
        }
    }

    private void turn(int axis, float degrees) {
        if (extra != 0) {
            turnEach(axis, degrees);
        } else if (selected != NONE) {
            turnPart(selected, new org.joml.Vector3f().setComponent(axis, 1.0F), degrees);
        }
    }

    /** Turns every selected part about its own axis. */
    private void turnEach(int axis, float degrees) {
        if (degrees == 0.0F) {
            return;
        }
        org.joml.Vector3f[] axes = new org.joml.Vector3f[PART_NAMES.length];
        for (int part = 0; part < PART_NAMES.length; part++) {
            if (isSelected(part)) {
                axes[part] = ownFrame(part).getColumn(axis, new org.joml.Vector3f());
            }
        }
        // Children before what carries them: the tool, then limbs, and the torso last
        for (int part : new int[]{FbaniAnimation.TOOL, FbaniAnimation.OFF_TOOL, 0, 2, 3, 4, 5, 1}) {
            if (axes[part] != null) {
                turnPart(part, axes[part], degrees);
            }
        }
    }

    /** How the part is turned on the model. */
    private org.joml.Matrix3f ownFrame(int part) {
        animation.sample(time, pose);
        if (part >= FbaniAnimation.TOOL) {
            float rad = (float) (Math.PI / 180.0);
            int base = part * FbaniAnimation.CHANNELS;
            return parentFrame(part).mul(new org.joml.Matrix3f().rotationZYX(
                    pose[base + 2] * rad, pose[base + 1] * rad, pose[base] * rad));
        }
        ModelPart model = parts[part];
        return new org.joml.Matrix3f().rotationZYX(model.zRot, model.yRot, model.xRot);
    }

    /** The frame a part's movement is measured in: the arm for the tool, the torso for head and limbs. */
    private org.joml.Matrix3f parentFrame(int part) {
        org.joml.Matrix3f frame = new org.joml.Matrix3f();
        if (part >= FbaniAnimation.TOOL) {
            ModelPart arm = parts[part == FbaniAnimation.OFF_TOOL ? 3 : 2];
            frame.rotationZYX(arm.zRot, arm.yRot, arm.xRot);
        } else if (part != 1) {
            float rad = (float) (Math.PI / 180.0);
            int body = FbaniAnimation.CHANNELS;
            frame.rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad);
        }
        return frame;
    }

    /** Moves the selected parts one way on the model's unturned axes, from where they were in from. */
    private void moveSelected(org.joml.Vector3f by, float[] from) {
        animation.sample(time, pose);
        for (int part = 0; part < PART_NAMES.length; part++) {
            // What the torso or the right arm carries already follows it
            boolean carried = part != 1 && isSelected(1) || part == FbaniAnimation.TOOL && isSelected(2)
                    || part == FbaniAnimation.OFF_TOOL && isSelected(3);
            if (!isSelected(part) || carried) {
                continue;
            }
            org.joml.Vector3f channels = parentFrame(part).transpose().transform(new org.joml.Vector3f(by));
            for (int c = 0; c < 3; c++) {
                float value = from[part * FbaniAnimation.CHANNELS + 3 + c] + channels.get(c);
                setValue(part, 3 + c, Math.round(value * 100.0F) / 100.0F);
            }
        }
    }

    /** Turns a part about an axis of the model. */
    private void turnPart(int which, org.joml.Vector3f around, float degrees) {
        if (degrees == 0.0F) {
            return;
        }
        animation.sample(time, pose);
        int base = which * FbaniAnimation.CHANNELS;
        int body = FbaniAnimation.CHANNELS;
        float rad = (float) (Math.PI / 180.0);
        org.joml.Quaternionf parent = new org.joml.Quaternionf();
        if (base != body) {
            parent.rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad);
        }
        if (which >= FbaniAnimation.TOOL) {
            int arm = (which == FbaniAnimation.OFF_TOOL ? 3 : 2) * FbaniAnimation.CHANNELS;
            parent.mul(new org.joml.Quaternionf().rotationZYX(
                    pose[arm + 2] * rad, pose[arm + 1] * rad, pose[arm] * rad));
        }
        org.joml.Quaternionf turned = new org.joml.Quaternionf(parent).conjugate()
                .mul(new org.joml.Quaternionf().rotationAxis(degrees * rad, around.x, around.y, around.z))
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
        float[] key = animation.keyAt(currentTick(), 1 << which).pose;
        org.joml.Vector3f before = which == 1 ? torsoMiddle(key) : null;
        for (int i = 0; i < 3; i++) {
            key[base + i] = FbaniAnimation.limit(base + i, net.minecraft.util.Mth.wrapDegrees(best[i]));
        }
        if (before != null) {
            // The rig turns about the hips, so shift it back to keep the middle of the torso where it was
            org.joml.Vector3f shift = torsoMiddle(key).sub(before);
            for (int i = 0; i < 3; i++) {
                int index = base + 3 + i;
                key[index] = FbaniAnimation.limit(index, Math.round((key[index] + shift.get(i)) * 100.0F) / 100.0F);
            }
        }
        mirrorPart(which);
    }

    /** Where the torso's rotation in this pose puts its middle, measured from the hips. */
    private static org.joml.Vector3f torsoMiddle(float[] pose) {
        int body = FbaniAnimation.CHANNELS;
        float rad = (float) (Math.PI / 180.0);
        return new org.joml.Quaternionf()
                .rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad)
                .transform(new org.joml.Vector3f(0.0F, -6.0F, 0.0F));
    }

    /** The layers a key command works on: the selected one, its partner with Mirror, or all with Shift. */
    private int keyParts() {
        if (hasShiftDown()) {
            return FbaniAnimation.ALL_PARTS;
        }
        if (selected == NONE) {
            return 0;
        }
        int mask = selection();
        for (int part = 0; part < PART_NAMES.length; part++) {
            int other = FbaniAnimation.partner(part);
            if (mirror && other >= 0 && isSelected(part)) {
                mask |= 1 << other;
            }
        }
        return mask;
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
        if (selection.isEmpty()) {
            delete(currentTick(), keyParts());
        } else {
            selection.forEach(this::delete);
            selection.clear();
        }
    }

    private void delete(int tick, int mask) {
        int found = animation.keyed(tick, mask);
        boolean last = animation.keys().size() == 1 && animation.keyed(tick, ~found) == 0;
        if (found != 0 && !last) {
            changing();
            animation.remove(tick, found);
        }
    }

    /** Swaps left and right in the picked keyframes, or with none picked the one here. */
    private void flipKeys() {
        beginEdit();
        java.util.Set<Integer> ticks = new java.util.TreeSet<>(selection.keySet());
        if (ticks.isEmpty()) {
            ticks.add(currentTick());
        }
        boolean flipped = false;
        for (int tick : ticks) {
            if (animation.keyed(tick, FbaniAnimation.ALL_PARTS) == 0) {
                continue;
            }
            changing();
            for (FbaniAnimation.Key key : animation.keys()) {
                if (key.tick == tick) {
                    FbaniAnimation.mirror(key.pose);
                    key.parts = flippedParts(key.parts);
                }
            }
            selection.computeIfPresent(tick, (t, mask) -> flippedParts(mask));
            flipped = true;
        }
        if (!flipped) {
            showStatus("No keyframe here to flip");
        }
    }

    /** The same layers on the other side: arms and legs trade places. */
    private static int flippedParts(int mask) {
        int out = 0;
        for (int part = 0; part < LAYER_NAMES.length; part++) {
            if ((mask & 1 << part) != 0) {
                int other = FbaniAnimation.partner(part);
                out |= 1 << (other < 0 ? part : other);
            }
        }
        return out;
    }

    private void resetPart() {
        beginEdit();
        for (int part = 0; part < PART_NAMES.length; part++) {
            if (isSelected(part)) {
                for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
                    setValue(part, c, 0.0F);
                }
                mirrorPart(part);
            }
        }
    }

    /** The picked keys, or with none picked just the selected layer here. */
    private void copyPose() {
        if (selection.isEmpty() && selected == NONE) {
            showStatus("Select a part or a frame first");
            return;
        }
        clipboard = new java.util.ArrayList<>();
        if (selection.isEmpty()) {
            for (int part = 0; part < PART_NAMES.length; part++) {
                if (isSelected(part)) {
                    clipboard.add(frame(time, 0, part));
                }
            }
        } else {
            int first = selection.firstKey();
            selection.forEach((tick, mask) -> {
                for (int part = 0; part < PART_NAMES.length; part++) {
                    if ((mask & 1 << part) != 0) {
                        clipboard.add(frame(tick, tick - first, part));
                    }
                }
            });
        }
        showStatus("Copied " + clipboard.size() + (clipboard.size() == 1 ? " frame" : " frames"));
    }

    private Frame frame(float at, int offset, int part) {
        float[] sampled = new float[FbaniAnimation.POSE_SIZE];
        animation.sample(at, sampled);
        int from = part * FbaniAnimation.CHANNELS;
        return new Frame(offset, part, java.util.Arrays.copyOfRange(sampled, from, from + FbaniAnimation.CHANNELS));
    }

    /** Pastes from this tick on. Frames that all came from one layer go onto the selected layer. */
    private void pastePose() {
        if (clipboard == null || clipboard.isEmpty()) {
            return;
        }
        beginEdit();
        int start = currentTick();
        boolean oneLayer = clipboard.stream().allMatch(f -> f.part() == clipboard.get(0).part());
        selection.clear();
        for (Frame frame : clipboard) {
            int tick = start + frame.offset();
            if (tick > FbaniAnimation.MAX_TICK) {
                continue;
            }
            int part = oneLayer && selected != NONE ? selected : frame.part();
            put(tick, part, frame.values(), false);
            selection.merge(tick, 1 << part, (a, b) -> a | b);
            int other = FbaniAnimation.partner(part);
            if (oneLayer && mirror && other >= 0) {
                put(tick, other, frame.values(), true);
                selection.merge(tick, 1 << other, (a, b) -> a | b);
            }
        }
        length = Math.max(length, animation.lastTick());
    }

    private void put(int tick, int part, float[] values, boolean mirrored) {
        changing();
        float[] key = animation.keyAt(tick, 1 << part).pose;
        for (int c = 0; c < FbaniAnimation.CHANNELS; c++) {
            key[part * FbaniAnimation.CHANNELS + c] = mirrored ? FbaniAnimation.mirrored(c, values[c]) : values[c];
        }
    }

    private void undo() {
        if (!undo.isEmpty()) {
            setPlaying(false);
            animation = undo.pop();
            selection.clear();
            length = Math.max(length, animation.lastTick());
            dirty = true;
        }
    }

    private void select(int part) {
        selected = part;
        extra = 0;
        labelParts();
        if (part == FbaniAnimation.TOOL && tool == 0) {
            holdTool(1);
        }
        if (part == FbaniAnimation.OFF_TOOL && offTool == 0) {
            holdOffTool(1);
        }
    }

    private void labelParts() {
        for (int i = 0; i < partButtons.length; i++) {
            // The selected ones stand out and can be clicked again to deselect
            String label = PART_NAMES[i];
            partButtons[i].setMessage(Component.literal((selection() & 1 << i) != 0 ? "> " + label + " <" : label));
        }
    }

    /** A bit for each selected part. */
    private int selection() {
        return selected == NONE ? 0 : 1 << selected | extra;
    }

    private boolean isSelected(int part) {
        return (selection() & 1 << part) != 0;
    }

    /** Ctrl+click: adds the part to the selected ones, or takes it out. */
    private void togglePart(int part) {
        if (selected == NONE) {
            pick(part);
            return;
        }
        if (part == selected) {
            if (extra == 0) {
                pick(NONE);
                return;
            }
            selected = Integer.numberOfTrailingZeros(extra);
            extra &= ~(1 << selected);
        } else {
            extra ^= 1 << part;
            if (part == FbaniAnimation.TOOL && tool == 0) {
                holdTool(1);
            }
            if (part == FbaniAnimation.OFF_TOOL && offTool == 0) {
                holdOffTool(1);
            }
            flash();
        }
        labelParts();
    }

    private void pick(int part) {
        select(part);
        if (part != NONE) {
            flash();
        }
    }

    private void flash() {
        flashStart = Util.getMillis();
    }

    /** To the next key on the selected layer, or on any layer with Shift. */
    private void jumpKey(int direction) {
        setPlaying(false);
        selection.clear();
        int wanted = hasShiftDown() || selected == NONE ? FbaniAnimation.ALL_PARTS : 1 << selected;
        for (int tick = currentTick() + direction; tick >= 0 && tick <= FbaniAnimation.MAX_TICK; tick += direction) {
            if (animation.keyed(tick, wanted) != 0) {
                time = tick;
                reveal();
                return;
            }
        }
    }

    private void seek(int tick) {
        setPlaying(false);
        selection.clear();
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
            testButton.setMessage(Component.literal(testLabel()));
        }
        playing = value;
        lastFrame = Util.getMillis();
        if (playButton != null) {
            playButton.setMessage(Component.literal(value ? "Pause" : "Play"));
        }
    }

    private String testLabel() {
        return TEST_NAMES[walkTest];
    }

    private void cycleTest() {
        if (walkTest == TEST_WALL_RIGHT) {
            setPlaying(false);
            return;
        }
        startTest(walkTest + 1);
    }

    /** Right click on the test button: the choice before this one, wrapping from off to the last. */
    private void cycleTestBack() {
        if (walkTest == TEST_WALK) {
            setPlaying(false);
        } else {
            startTest(walkTest == TEST_OFF ? TEST_WALL_RIGHT : walkTest - 1);
        }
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
        // Keep the view the user turned to while it still suits the next test
        if (walkTest == TEST_OFF || testYaw(test) != testYaw(walkTest)) {
            yaw = testYaw(test);
            pitch = 10.0F;
        }
        walkTest = test;
        testTicks = 0.0F;
        lastFrame = Util.getMillis();
        testButton.setMessage(Component.literal(testLabel()));
    }

    /** Walking is seen from the side; ladders and walls from behind, so they are not in the way. */
    private static float testYaw(int test) {
        return switch (test) {
            case TEST_CLIMB -> 130.0F;
            case TEST_WALL_LEFT -> -120.0F;
            case TEST_WALL_RIGHT -> 120.0F;
            default -> 90.0F;
        };
    }

    private boolean climbing() {
        return walkTest == TEST_CLIMB;
    }

    private boolean wallRunTest() {
        return walkTest == TEST_WALL_LEFT || walkTest == TEST_WALL_RIGHT;
    }

    /** How far the floor or wall has gone past in the test, in model units. */
    private float travelled() {
        float speed = walkTest == TEST_RUN || wallRunTest() ? FbaniPlayback.RUN_SPEED : FbaniPlayback.WALK_SPEED;
        float distance = testTicks * speed * PIXELS_PER_BLOCK / 16.0F;
        return walkTest == TEST_WALK_BACK ? -distance : distance;
    }

    /** How far the climb in the ladder test has got, in blocks. */
    private float climbedBlocks() {
        return testTicks * CLIMB_SPEED;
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
            active = selected != NONE && selected < FbaniAnimation.TOOL;
            value = selected == NONE ? 0.0 : animation.sway[selected] / FbaniAnimation.MAX_SWAY;
            updateMessage();
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            beginEdit();
            super.onClick(mouseX, mouseY);
        }

        @Override
        protected void updateMessage() {
            if (selected == NONE) {
                setMessage(Component.literal("Sway: -"));
                return;
            }
            int percent = Math.round(animation.sway[selected] * 100.0F);
            setMessage(Component.literal(percent == 0 ? "Sway: off" : "Sway: " + percent + "%"));
        }

        @Override
        protected void applyValue() {
            float amount = (float) Math.round(value * FbaniAnimation.MAX_SWAY * 20.0) / 20.0F;
            if (amount != animation.sway[selected]) {
                changing();
                for (int part = 0; part < PART_NAMES.length; part++) {
                    if (isSelected(part)) {
                        animation.sway[part] = amount;
                        int other = FbaniAnimation.partner(part);
                        if (mirror && other >= 0) {
                            animation.sway[other] = amount;
                        }
                    }
                }
            }
        }
    }

    private class TestSpeedSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        TestSpeedSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(),
                    (testSpeed - MIN_TEST_SPEED) / (MAX_TEST_SPEED - MIN_TEST_SPEED));
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Test speed: " + Math.round(testSpeed * 100.0F) + "%"));
        }

        @Override
        protected void applyValue() {
            double speed = MIN_TEST_SPEED + value * (MAX_TEST_SPEED - MIN_TEST_SPEED);
            testSpeed = Math.round(speed * 20.0) / 20.0F;
        }
    }

    /** Puts a looping point on the current tick. */
    private void setLoopPoint(boolean start) {
        beginEdit();
        int tick = currentTick();
        if (start ? tick >= animation.loopEnd() : tick <= animation.loopStart() || tick > animation.lastTick()) {
            showStatus(start ? "The loop must start before it ends" : "End after the start, at or before the last key");
            return;
        }
        changing();
        if (start) {
            animation.loopFrom = tick;
        } else {
            animation.loopTo = tick == animation.lastTick() ? -1 : tick;
        }
    }

    /** Adds or removes a looping point; of the two, the earlier one is the start. */
    private void toggleLoopPoint(int tick) {
        tick = Math.max(0, Math.min(tick, animation.lastTick()));
        java.util.List<Integer> points = new java.util.ArrayList<>();
        if (animation.loopFrom > 0) {
            points.add(animation.loopFrom);
        }
        if (animation.loopTo > 0) {
            points.add(animation.loopTo);
        }
        if (!points.remove(Integer.valueOf(tick))) {
            // A third point replaces the nearer of the two
            if (points.size() == 2) {
                points.remove(Math.abs(points.get(0) - tick) <= Math.abs(points.get(1) - tick) ? 0 : 1);
            }
            points.add(tick);
        }
        java.util.Collections.sort(points);
        beginEdit();
        changing();
        // With the first point at tick 0, the second is still the end
        animation.loopFrom = points.isEmpty() ? 0 : points.get(0);
        animation.loopTo = points.size() < 2 || points.get(1) >= animation.lastTick() ? -1 : points.get(1);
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
            testTicks += (now - lastFrame) / 50.0F * testSpeed;
            lastFrame = now;
            float played = climbing() ? climbedBlocks() * TICKS_PER_CLIMBED_BLOCK : testTicks;
            time = climbing() ? animation.cycled(played * animation.speed) : animation.looped(played * animation.speed);
            return;
        }
        time += (now - lastFrame) / 50.0F * animation.speed;
        lastFrame = now;
        int end = animation.lastTick();
        if (end == 0) {
            time = 0.0F;
            setPlaying(false);
        } else if (loop && time > animation.loopEnd()) {
            time = animation.looped(time);
        } else if (time > end) {
            if (!loop) {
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
        selection.clear();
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
            selection.clear();
            undo.clear();
            String fileName = file.getFileName().toString();
            name = fileName.substring(0, fileName.length() - FbaniAnimation.EXTENSION.length());
            openFile = file;
            dirty = false;
            length = Math.max(20, animation.lastTick());
            time = 0.0F;
            // The picker comes back here before loading, so the name box still has the old name
            rebuildWidgets();
            showStatus("Opened " + fileName);
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not open {}", file, e);
            showError("Can't open: " + e.getMessage());
        }
    }

    /** Another format, converted. No file is written until Save. */
    private void loadImport(AnimationImport.Imported imported) {
        animation = imported.animation();
        selection.clear();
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
        return height - 28 - timelineHeight();
    }

    private int row() {
        return ROW_HEIGHTS[rowSize];
    }

    private int timelineHeight() {
        return HEADER + row() * LAYER_NAMES.length;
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

    /** How many ticks fit on the timeline at this zoom. */
    private float shownTicks() {
        return Math.max(Math.min(MIN_SHOWN_TICKS, length), length / timeZoom);
    }

    private void scrollTimeline(float to) {
        timeScroll = Math.max(0.0F, Math.min(length - shownTicks(), to));
    }

    /** Zooms the timeline, keeping this tick where it is on screen. */
    private void zoomTimeline(float factor, float around) {
        float share = (around - timeScroll) / shownTicks();
        float most = Math.max(1.0F, (float) length / MIN_SHOWN_TICKS);
        timeZoom = Math.max(1.0F, Math.min(most, timeZoom * factor));
        scrollTimeline(around - share * shownTicks());
    }

    /** Scrolls just far enough to show the current tick. */
    private void reveal() {
        if (time < timeScroll) {
            scrollTimeline(time);
        } else if (time > timeScroll + shownTicks()) {
            scrollTimeline(time - shownTicks());
        }
    }

    private int timelineX(float tick) {
        return trackStart() + Math.round(trackWidth() * (tick - timeScroll) / shownTicks());
    }

    private int tickAtX(double x) {
        double tick = timeScroll + (x - trackStart()) * shownTicks() / trackWidth();
        return (int) Math.max(0, Math.min(length, Math.round(tick)));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        advance();
        scrollTimeline(timeScroll);
        if (playing) {
            reveal();
        }
        animation.sample(time, pose);
        super.render(graphics, mouseX, mouseY, partialTick);

        swaySlider.sync();
        String speed = String.format(java.util.Locale.ROOT, "%.2fx", animation.speed);
        graphics.drawCenteredString(font, speed, width - 54, 152, 0xFFFFFF);
        String upper = panel == PANEL_VALUES ? "Rotation (deg)" : panel == PANEL_VIEW ? "Block or wall" : "Colors";
        String lower = panel == PANEL_VALUES ? "Move (pixels)" : panel == PANEL_VIEW ? "Preview sway" : "Timeline";
        graphics.drawString(font, upper, width - 104, 28, 0xFFFFFF);
        graphics.drawString(font, lower, width - 104, panel == PANEL_VALUES ? 88 : 96, 0xFFFFFF);
        if (!lengthBox.isFocused() && !lengthBox.getValue().equals(Integer.toString(length))) {
            lengthBox.setValue(Integer.toString(length));
        }
        drawModel(graphics);
        graphics.drawManaged(() -> drawTimeline(graphics));

        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(0.0F, 0.0F, 2400.0F);
        drawHandles(graphics, mouseX, mouseY);
        stack.translate(0.0F, 0.0F, 100.0F);
        testSpeedSlider.render(graphics, mouseX, mouseY, partialTick);
        loopStartButton.setMessage(Component.literal("Start " + animation.loopStart()));
        loopEndButton.setMessage(Component.literal("End " + animation.loopEnd()));
        loopStartButton.render(graphics, mouseX, mouseY, partialTick);
        loopEndButton.render(graphics, mouseX, mouseY, partialTick);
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
        graphics.fill(left, top, right, bottom, BACKDROP_COLORS[backdrop]);
        applyPose();

        graphics.enableScissor(left, top, right, bottom);
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate((left + right) / 2.0F + panX, (top + bottom) / 2.0F + panY, 1000.0F);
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
        if (!offStack.isEmpty()) {
            drawOffTool(graphics);
        }
        graphics.flush();
        drawFlash(graphics);

        if (climbing()) {
            drawLadder(graphics);
        } else if (wallRunTest()) {
            drawWall(graphics);
        } else {
            if (floor) {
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

    /** The same placing as drawModel, so hit boxes and handles sit where the model is seen. */
    private PoseStack viewStack() {
        int left = 84, top = 28, right = viewRight(), bottom = viewBottom();
        PoseStack stack = new PoseStack();
        stack.translate((left + right) / 2.0F + panX, (top + bottom) / 2.0F + panY, 1000.0F);
        float scale = (bottom - top) / 3.0F * zoom;
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.XP.rotationDegrees(pitch));
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.translate(0.0F, -0.5F, 0.0F);
        return stack;
    }

    /**
     * One arrow or ring as a line on screen. {@code along} is the screen movement that adds one unit:
     * a pixel of movement for an arrow, or the direction the ring turns at each of its points.
     * {@code axis} is the model axis a ring turns about, or how much an arrow adds to each movement channel.
     */
    private record Handle(int channel, org.joml.Vector2f[] points, org.joml.Vector2f[] along,
                          org.joml.Vector3f axis) {}

    private List<Handle> handles() {
        List<Handle> found = new java.util.ArrayList<>();
        if (selected == NONE || playing || selected == FbaniAnimation.TOOL && toolStack.isEmpty()
                || selected == FbaniAnimation.OFF_TOOL && offStack.isEmpty()) {
            return found;
        }
        PoseStack stack = viewStack();
        org.joml.Matrix4f view = new org.joml.Matrix4f(stack.last().pose());

        // Where the part turns about, and the frame its movement is measured in
        org.joml.Vector3f pivot = new org.joml.Vector3f();
        org.joml.Matrix3f frame = new org.joml.Matrix3f();
        // How the part itself is turned: the handles turn with it
        org.joml.Matrix3f own = new org.joml.Matrix3f();
        float rad = (float) (Math.PI / 180.0);
        if (selected >= FbaniAnimation.TOOL) {
            boolean off = selected == FbaniAnimation.OFF_TOOL;
            model.translateToHand(off ? HumanoidArm.LEFT : HumanoidArm.RIGHT, stack);
            int base = selected * FbaniAnimation.CHANNELS;
            // The grip, as FbaniTool places it
            stack.translate(((off ? 1.0F : -1.0F) - pose[base + 3]) / 16.0F, 0.625F - pose[base + 4] / 16.0F,
                    -0.125F - pose[base + 5] / 16.0F);
            org.joml.Matrix4f inModel = new org.joml.Matrix4f(view).invert().mul(stack.last().pose());
            inModel.getTranslation(pivot);
            ModelPart arm = parts[off ? 3 : 2];
            frame.rotationZYX(arm.zRot, arm.yRot, arm.xRot);
            own.set(frame).mul(new org.joml.Matrix3f().rotationZYX(
                    pose[base + 2] * rad, pose[base + 1] * rad, pose[base] * rad));
        } else {
            ModelPart part = parts[selected];
            pivot.set(part.x, part.y, part.z).div(16.0F);
            own.rotationZYX(part.zRot, part.yRot, part.xRot);
            if (selected == 1) {
                // The torso turns about its neck, but its handles sit in the middle of it
                pivot.add(own.transform(new org.joml.Vector3f(0.0F, 6.0F / 16.0F, 0.0F)));
            }
            int body = FbaniAnimation.CHANNELS;
            if (selected != 1) {
                frame.rotationZYX(pose[body + 2] * rad, pose[body + 1] * rad, pose[body] * rad);
            }
        }
        org.joml.Vector2f middle = project(view, pivot);
        float scale = (viewBottom() - 28) / 3.0F * zoom;

        for (int axis = 0; axis < 3; axis++) {
            // Right, up and forward all count against the part's own axes
            org.joml.Matrix3f arrows = extra == 0 ? own : new org.joml.Matrix3f();
            org.joml.Vector3f way = arrows.getColumn(axis, new org.joml.Vector3f()).negate();
            // What one pixel that way is in the channels, which are measured in the parent's frame
            org.joml.Vector3f channels = extra != 0 ? arrows.getColumn(axis, new org.joml.Vector3f())
                    : new org.joml.Matrix3f(frame).transpose()
                    .transform(own.getColumn(axis, new org.joml.Vector3f()));
            org.joml.Vector2f perPixel = project(view, new org.joml.Vector3f(way).div(16.0F).add(pivot))
                    .sub(middle);
            float seen = perPixel.length() * 16.0F / scale;
            // An arrow pointing at the viewer can't be dragged, so it is left out
            if (seen > 0.2F) {
                org.joml.Vector2f out = new org.joml.Vector2f(perPixel).normalize().mul(ARROW * seen);
                org.joml.Vector2f start = new org.joml.Vector2f(out).mul(0.2F).add(middle);
                found.add(new Handle(3 + axis, new org.joml.Vector2f[]{start, out.add(middle)},
                        new org.joml.Vector2f[]{perPixel}, channels));
            }
        }
        for (int axis = 0; axis < 3; axis++) {
            org.joml.Vector2f[] points = new org.joml.Vector2f[RING_STEPS + 1];
            org.joml.Vector2f[] along = new org.joml.Vector2f[RING_STEPS + 1];
            for (int i = 0; i <= RING_STEPS; i++) {
                double angle = i * Math.PI * 2.0 / RING_STEPS;
                float cos = (float) Math.cos(angle) * RING / scale;
                float sin = (float) Math.sin(angle) * RING / scale;
                org.joml.Vector3f at = new org.joml.Vector3f().setComponent((axis + 1) % 3, cos)
                        .setComponent((axis + 2) % 3, sin);
                org.joml.Vector3f next = new org.joml.Vector3f().setComponent((axis + 1) % 3, -sin)
                        .setComponent((axis + 2) % 3, cos);
                points[i] = project(view, own.transform(at).add(pivot));
                along[i] = project(view, own.transform(next).add(pivot)).sub(middle);
            }
            found.add(new Handle(axis, points, along, own.getColumn(axis, new org.joml.Vector3f())));
        }
        return found;
    }

    private static org.joml.Vector2f project(org.joml.Matrix4f view, org.joml.Vector3f point) {
        org.joml.Vector3f on = view.transformPosition(new org.joml.Vector3f(point));
        return new org.joml.Vector2f(on.x, on.y);
    }

    /** The handle under the mouse, cut down to the single direction it was grabbed by, or null. */
    private Handle handleAt(double x, double y) {
        Handle best = null;
        float nearest = 4.0F;
        org.joml.Vector2f mouse = new org.joml.Vector2f((float) x, (float) y);
        for (Handle handle : handles()) {
            for (int i = 0; i + 1 < handle.points().length; i++) {
                org.joml.Vector2f from = handle.points()[i];
                org.joml.Vector2f line = new org.joml.Vector2f(handle.points()[i + 1]).sub(from);
                float length = line.lengthSquared();
                float t = length == 0.0F ? 0.0F : Math.max(0.0F, Math.min(1.0F,
                        new org.joml.Vector2f(mouse).sub(from).dot(line) / length));
                float distance = line.mul(t).add(from).distance(mouse);
                if (distance < nearest) {
                    nearest = distance;
                    org.joml.Vector2f way = handle.channel() < 3 ? handle.along()[i] : handle.along()[0];
                    best = new Handle(handle.channel(), handle.points(), new org.joml.Vector2f[]{way},
                            handle.axis());
                }
            }
        }
        return best;
    }

    private void drawHandles(GuiGraphics graphics, int mouseX, int mouseY) {
        Handle hover = drag == DRAG_GIZMO ? grabbed : handleAt(mouseX, mouseY);
        graphics.enableScissor(84, 28, viewRight(), viewBottom());
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        org.joml.Matrix4f matrix = graphics.pose().last().pose();
        for (Handle handle : handles()) {
            boolean lit = hover != null && hover.channel() == handle.channel();
            int color = lit ? 0xFFFFFF55 : AXIS_COLORS[handle.channel() % 3];
            org.joml.Vector2f[] points = handle.points();
            for (int i = 0; i + 1 < points.length; i++) {
                line(buffer, matrix, points[i], points[i + 1], handle.channel() < 3 ? 1.0F : 2.0F, color);
            }
            if (handle.channel() >= 3) {
                // The arrow head
                org.joml.Vector2f back = new org.joml.Vector2f(points[0]).sub(points[1]).normalize().mul(7.0F);
                for (int side = -1; side <= 1; side += 2) {
                    org.joml.Vector2f barb = new org.joml.Vector2f(points[1]).add(back)
                            .add(-back.y * 0.6F * side, back.x * 0.6F * side);
                    line(buffer, matrix, points[1], barb, 2.0F, color);
                }
            }
        }
        graphics.flush();
        graphics.disableScissor();
    }

    private static void line(VertexConsumer buffer, org.joml.Matrix4f matrix, org.joml.Vector2f from,
                             org.joml.Vector2f to, float thick, int color) {
        org.joml.Vector2f side = new org.joml.Vector2f(from.y - to.y, to.x - from.x);
        if (side.lengthSquared() == 0.0F) {
            return;
        }
        side.normalize().mul(thick / 2.0F);
        buffer.addVertex(matrix, from.x + side.x, from.y + side.y, 0.0F).setColor(color);
        buffer.addVertex(matrix, from.x - side.x, from.y - side.y, 0.0F).setColor(color);
        buffer.addVertex(matrix, to.x - side.x, to.y - side.y, 0.0F).setColor(color);
        buffer.addVertex(matrix, to.x + side.x, to.y + side.y, 0.0F).setColor(color);
    }

    private void grab(Handle handle) {
        beginEdit();
        grabbed = handle;
        drag = DRAG_GIZMO;
        animation.sample(time, pose);
        gizmoRaw = 0.0F;
        System.arraycopy(pose, 0, moveStart, 0, pose.length);
        System.arraycopy(pose, selected * FbaniAnimation.CHANNELS + 3, gizmoStart, 0, 3);
    }

    private void dragHandle(double dragX, double dragY) {
        org.joml.Vector2f way = grabbed.along()[0];
        float length = way.length();
        if (length == 0.0F) {
            return;
        }
        float moved = (float) (dragX * way.x + dragY * way.y) / length * (hasShiftDown() ? FINE : 1.0F);
        int channel = grabbed.channel();
        if (channel < 3) {
            gizmoRaw += (float) Math.toDegrees(moved / RING);
            float step = hasShiftDown() ? 0.2F : 1.0F;
            float turned = (int) (gizmoRaw / step) * step;
            gizmoRaw -= turned;
            if (extra != 0) {
                turnEach(channel, turned);
            } else {
                turnPart(selected, grabbed.axis(), turned);
            }
        } else {
            gizmoRaw += moved / length;
            float step = hasShiftDown() ? 0.05F : 0.25F;
            float total = Math.round(gizmoRaw / step) * step;
            if (extra != 0) {
                moveSelected(new org.joml.Vector3f(grabbed.axis()).mul(total), moveStart);
                return;
            }
            // A turned arrow runs across several channels at once
            for (int c = 0; c < 3; c++) {
                float value = gizmoStart[c] + grabbed.axis().get(c) * total;
                setValue(3 + c, Math.round(value * 100.0F) / 100.0F);
            }
        }
    }

    /** The part drawn under this point of the view, or -1. The body's parts win over the tool. */
    private int partAt(double x, double y) {
        int left = 84, top = 28, right = viewRight(), bottom = viewBottom();
        PoseStack stack = viewStack();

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
        if (hit[0] < 0 && !offStack.isEmpty()) {
            PoseStack off = viewStack();
            placeOffTool(off);
            float distance = rayHit(off.last().pose(), x, y,
                    new org.joml.Vector3f(0.0F, 0.0F, 7.0F / 16.0F), new org.joml.Vector3f(1.0F, 1.0F, 9.0F / 16.0F));
            if (distance < Float.MAX_VALUE) {
                return FbaniAnimation.OFF_TOOL;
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

    /** The same for the other hand, as drawOffTool places it. */
    private void placeOffTool(PoseStack stack) {
        model.translateToHand(HumanoidArm.LEFT, stack);
        FbaniTool.applyOff(pose, stack);
        stack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        stack.mulPose(Axis.YP.rotationDegrees(180.0F));
        stack.translate(-1.0F / 16.0F, 0.125F, -0.625F);
        Minecraft.getInstance().getItemRenderer().getModel(offStack, null, null, 0).getTransforms()
                .getTransform(ItemDisplayContext.THIRD_PERSON_LEFT_HAND).apply(true, stack);
        stack.translate(-0.5F, -0.5F, -0.5F);
    }

    /** A light white over the selected part, and solid white for a moment when it is picked. */
    private void drawFlash(GuiGraphics graphics) {
        if (selected == NONE) {
            return;
        }
        int slower = flashStyle == 1 ? 3 : 1;
        long fade = FLASH_FADE * slower;
        long left = FLASH_HOLD * slower + fade - (Util.getMillis() - flashStart);
        int flashing = flashStyle == 2 || left <= 0 ? 0 : (int) (255 * Math.min(left, fade) / fade);
        int color = Math.max(SELECTED_ALPHA, flashing) << 24 | 0xFFFFFF;
        // With Mirror on, the partners are being edited too
        int shown = hasShiftDown() ? selection() : keyParts();
        for (int part = 0; part < PART_NAMES.length; part++) {
            if ((shown & 1 << part) != 0) {
                tint(graphics, part, color);
            }
        }
        graphics.flush();
    }

    private void tint(GuiGraphics graphics, int part, int color) {
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        PoseStack stack = graphics.pose();
        if (part < parts.length) {
            // Just outside the skin's outer layer; the hat stands further out than the rest
            float grow = (part == 0 ? 0.6F : 0.35F) / 16.0F;
            parts[part].visit(stack, (placed, path, index, cube) -> box(buffer, placed.pose(),
                    cube.minX / 16.0F - grow, cube.minY / 16.0F - grow, cube.minZ / 16.0F - grow,
                    cube.maxX / 16.0F + grow, cube.maxY / 16.0F + grow, cube.maxZ / 16.0F + grow, color));
        } else if (!(part == FbaniAnimation.OFF_TOOL ? offStack : toolStack).isEmpty()) {
            stack.pushPose();
            if (part == FbaniAnimation.OFF_TOOL) {
                placeOffTool(stack);
            } else {
                placeTool(stack);
            }
            box(buffer, stack.last().pose(), 0.0F, 0.0F, 7.0F / 16.0F, 1.0F, 1.0F, 9.0F / 16.0F, color);
            stack.popPose();
        }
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
        return "R: " + (tool == 0 ? "-" : TOOLS[tool]);
    }

    private void holdTool(int choice) {
        tool = choice;
        toolStack = stackFor(choice);
        if (toolButton != null) {
            toolButton.setMessage(Component.literal(toolLabel()));
        }
    }

    private String offLabel() {
        return "L: " + (offTool == 0 ? "-" : TOOLS[offTool]);
    }

    private void holdOffTool(int choice) {
        offTool = choice;
        offStack = stackFor(choice);
        if (offButton != null) {
            offButton.setMessage(Component.literal(offLabel()));
        }
    }

    private static ItemStack stackFor(int choice) {
        return switch (choice) {
            case 1 -> new ItemStack(Items.IRON_SWORD);
            case 2 -> new ItemStack(Items.IRON_PICKAXE);
            case 3 -> new ItemStack(Items.IRON_AXE);
            case 4 -> new ItemStack(Items.IRON_SHOVEL);
            case 5 -> new ItemStack(Items.IRON_HOE);
            case 6 -> new ItemStack(ModItems.HOOK);
            default -> ItemStack.EMPTY;
        };
    }

    private void drawOffTool(GuiGraphics graphics) {
        PoseStack stack = graphics.pose();
        stack.pushPose();
        model.translateToHand(HumanoidArm.LEFT, stack);
        FbaniTool.applyOff(pose, stack);
        stack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        stack.mulPose(Axis.YP.rotationDegrees(180.0F));
        stack.translate(-1.0F / 16.0F, 0.125F, -0.625F);
        var renderer = Minecraft.getInstance().getItemRenderer();
        renderer.render(offStack, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, true, stack, graphics.bufferSource(),
                0xF000F0, OverlayTexture.NO_OVERLAY, renderer.getModel(offStack, null, null, 0));
        stack.popPose();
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
            moved = wrap(travelled(), block);
        }
        float edge = 4.5F * tile;
        float y = 1.501F;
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
                int color = FLOOR_COLORS[floorColor][(across + along) & 1];
                // Seen from below it is see-through, so it doesn't hide the player
                if (pitch < 0.0F) {
                    color = color & 0xFFFFFF | 0x80000000;
                }
                buffer.addVertex(matrix, x0, y, z0).setColor(color);
                buffer.addVertex(matrix, x0, y, z1).setColor(color);
                buffer.addVertex(matrix, x1, y, z1).setColor(color);
                buffer.addVertex(matrix, x1, y, z0).setColor(color);
            }
        }
        graphics.flush();
    }

    /** A wall touching the player's side, sliding past as they run along it. */
    private void drawWall(GuiGraphics graphics) {
        float block = PIXELS_PER_BLOCK / 16.0F;
        float tile = block / 2.0F;
        float moved = wrap(travelled(), block);
        float edge = 4.5F * tile;
        // The player's hitbox is 0.6 wide; their right is towards negative x
        float x = (walkTest == TEST_WALL_RIGHT ? -0.3F : 0.3F) * block;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.debugQuads());
        org.joml.Matrix4f matrix = graphics.pose().last().pose();
        for (int up = 0; up < 5; up++) {
            float y0 = 1.5F - (up + 1) * tile;
            float y1 = y0 + tile;
            for (int along = -6; along <= 4; along++) {
                float z0 = Math.max(-edge, (along - 0.5F) * tile + moved);
                float z1 = Math.min(edge, (along + 0.5F) * tile + moved);
                if (z0 >= z1) {
                    continue;
                }
                int color = ((up + along) & 1) == 0 ? 0xFF6E6E6E : 0xFF8C8C8C;
                buffer.addVertex(matrix, x, y0, z0).setColor(color);
                buffer.addVertex(matrix, x, y0, z1).setColor(color);
                buffer.addVertex(matrix, x, y1, z1).setColor(color);
                buffer.addVertex(matrix, x, y1, z0).setColor(color);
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
        float forward = walkTest == TEST_WALK ? FbaniPlayback.WALK_SPEED / FbaniPlayback.RUN_SPEED
                : walkTest == TEST_WALK_BACK ? -FbaniPlayback.WALK_SPEED / FbaniPlayback.RUN_SPEED
                : walkTest == TEST_RUN || wallRunTest() ? 1.0F : climbing() ? 0.0F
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
        int top = timelineTop(), rows = top + HEADER, bottom = top + timelineHeight(), row = row();
        graphics.fill(TIMELINE_LEFT, top, viewRight(), bottom, 0x90000000);
        graphics.fill(TIMELINE_LEFT, top, viewRight(), rows, 0x60404040);
        graphics.drawString(font, "Time", TIMELINE_LEFT + 2, top + 5, 0xFFFFFF);

        int step = Math.max(1, (int) Math.ceil(4.0 * shownTicks() / trackWidth()));
        if (step > 1) {
            step = (step + 4) / 5 * 5;
        }
        for (int part = 0; part < LAYER_NAMES.length; part++) {
            int y = rows + part * row;
            if (isSelected(part)) {
                graphics.fill(TIMELINE_LEFT, y, viewRight(), y + row, 0x40FFFFFF);
            }
            graphics.drawString(font, LAYER_NAMES[part], TIMELINE_LEFT + 2, y + (row - 8) / 2,
                    isSelected(part) ? 0xFFFF55 : 0xAAAAAA);
        }
        graphics.enableScissor(trackStart() - 3, top, viewRight(), bottom);
        for (int t = (int) timeScroll / step * step; t <= length; t += step) {
            int x = timelineX(t);
            graphics.fill(x, rows, x + 1, bottom, t % 20 == 0 ? 0x60FFFFFF : 0x20FFFFFF);
        }
        // Tick numbers, spaced so they never run into each other
        int apart = Math.max(1, (int) Math.ceil(22.0 * shownTicks() / trackWidth()));
        for (int t = (int) timeScroll / apart * apart; t <= length; t += apart) {
            graphics.drawCenteredString(font, Integer.toString(t), timelineX(t), top + 3, 0x999999);
        }
        List<FbaniAnimation.Key> keys = animation.keys();
        for (FbaniAnimation.Key key : keys) {
            int x = timelineX(key.tick);
            boolean whole = (selection.getOrDefault(key.tick, 0) & key.parts) == key.parts;
            graphics.fill(x - 2, rows - 4, x + 3, rows - 1, whole ? 0xFFFFFFFF : KEY_COLORS[keyColor]);
        }
        // Green lines at the looping points
        for (int point : new int[]{animation.loopStart(), animation.loopEnd()}) {
            graphics.fill(timelineX(point), rows, timelineX(point) + 1, bottom, 0xFF55FF55);
        }
        int playhead = timelineX(time);
        graphics.fill(playhead, top, playhead + 1, bottom, 0xFFFFFFFF);
        for (int part = 0; part < LAYER_NAMES.length; part++) {
            int y = rows + part * row;
            for (FbaniAnimation.Key key : keys) {
                if (!key.has(part)) {
                    continue;
                }
                int x = timelineX(key.tick);
                if ((selection.getOrDefault(key.tick, 0) & 1 << part) != 0) {
                    graphics.fill(x - 3, y, x + 4, y + row, 0xFFFFFFFF);
                    graphics.fill(x - 2, y + 1, x + 3, y + row - 1, KEY_COLORS[keyColor]);
                } else {
                    graphics.fill(x - 2, y + 1, x + 3, y + row - 1, KEY_COLORS[keyColor]);
                }
            }
        }
        graphics.disableScissor();
    }

    /** The tick of the key on these layers nearest to this point, or -1 if none is close. */
    private int keyNear(double x, int mask) {
        int best = -1;
        double nearest = 4.0;
        for (FbaniAnimation.Key key : animation.keys()) {
            double distance = Math.abs(timelineX(key.tick) - x);
            if ((key.parts & mask) != 0 && distance <= nearest) {
                nearest = distance;
                best = key.tick;
            }
        }
        return best;
    }

    /** A press on the timeline: the time row picks a whole tick, a layer row one key, Ctrl adds or removes. */
    private void pressTimeline(double x, double y) {
        boolean header = y < timelineTop() + HEADER;
        if (!header) {
            int part = Math.min(LAYER_NAMES.length - 1, (int) ((y - timelineTop() - HEADER) / row()));
            if (hasControlDown() && x < TIMELINE_LEFT + LABEL_WIDTH) {
                togglePart(part);
                return;
            }
            if (part != selected) {
                pick(part);
            } else if (x < TIMELINE_LEFT + LABEL_WIDTH) {
                pick(NONE);
            }
        }
        if (x < TIMELINE_LEFT + LABEL_WIDTH) {
            return;
        }
        int near = keyNear(x, header ? FbaniAnimation.ALL_PARTS : 1 << selected);
        if (near < 0) {
            if (hasControlDown()) {
                setPlaying(false);
                time = tickAtX(x);
            } else {
                seek(tickAtX(x));
                pressX = x;
                drag = DRAG_TIME;
            }
            return;
        }
        setPlaying(false);
        time = near;
        int hit = animation.keyed(near, header ? FbaniAnimation.ALL_PARTS : keyParts());
        int held = selection.getOrDefault(near, 0);
        if (hasControlDown()) {
            int now = (held & hit) == hit ? held & ~hit : held | hit;
            if (now == 0) {
                selection.remove(near);
            } else {
                selection.put(near, now);
            }
            return;
        }
        if ((held & hit) != hit) {
            selection.clear();
            selection.put(near, hit);
        }
        if (header) {
            // Dragging along the time row scrubs; keys are moved by dragging them on their own rows
            pressX = x;
            drag = DRAG_TIME;
            return;
        }
        beginEdit();
        clickedParts = hit;
        dragMoved = false;
        dragTick = near;
        drag = DRAG_KEY;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        // Right click puts a looping point back to the very start or end
        boolean onStart = loopStartButton.isMouseOver(x, y);
        if (button == 1 && (onStart || loopEndButton.isMouseOver(x, y))) {
            beginEdit();
            changing();
            if (onStart) {
                animation.loopFrom = 0;
            } else {
                animation.loopTo = -1;
            }
            return true;
        }
        // Right click on the timeline sets or clears a looping point
        if (button == 1 && x >= TIMELINE_LEFT + LABEL_WIDTH && x < viewRight()
                && y >= timelineTop() && y < timelineTop() + timelineHeight()) {
            toggleLoopPoint(Math.round(tickAtX(x)));
            return true;
        }
        if (button == 1) {
            for (var choice : rightClicks.entrySet()) {
                if (choice.getKey().isMouseOver(x, y)) {
                    choice.getKey().playDownSound(Minecraft.getInstance().getSoundManager());
                    choice.getValue().run();
                    return true;
                }
            }
        }
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        setFocused(null);
        // Right or middle drag in the preview moves the camera
        if ((button == 1 || button == 2) && x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            drag = DRAG_PAN;
            return true;
        }
        if (button != 0) {
            return false;
        }
        if (x >= TIMELINE_LEFT && x < viewRight() && y >= timelineTop() && y < timelineTop() + timelineHeight()) {
            pressTimeline(x, y);
            return true;
        }
        if (x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            Handle handle = handleAt(x, y);
            if (handle != null) {
                grab(handle);
                return true;
            }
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
        } else if (drag == DRAG_PAN) {
            panX += (float) dragX;
            panY += (float) dragY;
        } else if (drag == DRAG_GIZMO) {
            dragHandle(dragX, dragY);
        } else if (drag == DRAG_TIME) {
            // A shaky click must not scrub away from the pillar it just picked
            if (selection.isEmpty() || Math.abs(x - pressX) > 3) {
                seek(tickAtX(x));
                reveal();
            }
        } else if (drag == DRAG_KEY) {
            int to = tickAtX(x);
            int by = to - dragTick;
            if (by != 0) {
                FbaniAnimation before = animation.copy();
                if (animation.shift(selection, by, length)) {
                    if (editPending) {
                        editPending = false;
                        undo.push(before);
                        if (undo.size() > UNDO_LIMIT) {
                            undo.removeLast();
                        }
                    }
                    dirty = true;
                    var moved = new java.util.TreeMap<Integer, Integer>();
                    selection.forEach((tick, mask) -> moved.put(tick + by, mask));
                    selection.clear();
                    selection.putAll(moved);
                    dragTick = to;
                    dragMoved = true;
                    time = to;
                    reveal();
                }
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
            // Clicking the selected part again, or past the model, deselects
            if (!hasControlDown()) {
                pick(part == selected && extra == 0 ? NONE : part);
            } else if (part >= 0) {
                togglePart(part);
            }
        }
        if (drag == DRAG_KEY && !dragMoved) {
            selection.clear();
            selection.put(dragTick, clickedParts);
        }
        drag = DRAG_NONE;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (super.mouseScrolled(x, y, scrollX, scrollY)) {
            return true;
        }
        // Over the speed counter, between its - and + buttons or on them
        if (x >= width - 104 && x < width - 4 && y >= 148 && y < 164) {
            double amount = scrollY != 0 ? scrollY : scrollX;
            if (amount != 0) {
                changeSpeed(amount > 0 ? 1 : -1);
            }
            return true;
        }
        if (x >= TIMELINE_LEFT && x < viewRight() && y >= timelineTop() && y < timelineTop() + timelineHeight()) {
            double amount = scrollY != 0 ? scrollY : scrollX;
            if (hasControlDown()) {
                double under = timeScroll + (x - trackStart()) * shownTicks() / trackWidth();
                zoomTimeline(amount > 0 ? 1.25F : 0.8F, (float) Math.max(timeScroll, under));
            } else {
                scrollTimeline(timeScroll - (float) amount * shownTicks() / 10.0F);
            }
            return true;
        }
        if (x >= 84 && x < viewRight() && y >= 28 && y < viewBottom()) {
            zoom = Math.max(0.3F, Math.min(3.0F, zoom * (scrollY > 0 ? 1.1F : 1.0F / 1.1F)));
            return true;
        }
        return false;
    }

    /** Zoomed in, the arrows move along the timeline; otherwise, or with Shift, they step a tick. */
    private void arrow(int way) {
        if (shownTicks() < length && !hasShiftDown()) {
            scrollTimeline(timeScroll + way * Math.max(1.0F, shownTicks() / 10.0F));
        } else {
            seek(currentTick() + way);
            reveal();
        }
    }

    /** The playhead if it is in sight, else the middle of the timeline. */
    private float zoomPoint() {
        boolean inSight = time >= timeScroll && time <= timeScroll + shownTicks();
        return inSight ? time : timeScroll + shownTicks() / 2.0F;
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
                case GLFW.GLFW_KEY_R -> {
                    panX = 0.0F;
                    panY = 0.0F;
                }
                case GLFW.GLFW_KEY_K -> addKey();
                case GLFW.GLFW_KEY_F -> flipKeys();
                case GLFW.GLFW_KEY_M -> {
                    toggleMirror();
                    rebuildWidgets();
                }
                case GLFW.GLFW_KEY_DELETE -> deleteKey();
                case GLFW.GLFW_KEY_LEFT -> arrow(-1);
                case GLFW.GLFW_KEY_RIGHT -> arrow(1);
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> zoomTimeline(1.25F, zoomPoint());
                case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> zoomTimeline(0.8F, zoomPoint());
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

        /** Several parts: the field's change moves them all along one unturned axis. */
        private void shift(float by) {
            animation.sample(time, pose);
            moveSelected(new org.joml.Vector3f().setComponent(channel - 3, by), pose.clone());
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            active = selected != NONE;
            if (!active) {
                shown = Float.NaN;
                setMessage(Component.literal(CHANNEL_NAMES[channel] + ": -"));
            }
            float value = active ? pose[selected * FbaniAnimation.CHANNELS + channel] : Float.NaN;
            if (active && value != shown) {
                shown = value;
                setMessage(Component.literal(CHANNEL_NAMES[channel] + ": " + FbaniAnimation.number(value)));
            }
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    isHovered() ? 0xC0505050 : 0xA0202020);
            RainbowMenus.paint(graphics, this);
            graphics.drawCenteredString(font, getMessage(), getX() + width / 2,
                    getY() + (height - 8) / 2, 0xFFFFFF);
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button == 1 && isMouseOver(x, y)) {
                beginEdit();
                for (int part = 0; part < PART_NAMES.length; part++) {
                    if (isSelected(part)) {
                        setValue(part, channel, 0.0F);
                    }
                }
                return true;
            }
            return super.mouseClicked(x, y, button);
        }

        @Override
        public void onClick(double x, double y) {
            beginEdit();
            raw = channel < 3 ? 0.0F : current();
            applied = channel < 3 ? 0.0F : raw;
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
            float value = Math.round(raw / step) * step;
            if (extra != 0) {
                shift(value - applied);
                applied = value;
            } else {
                set(value);
            }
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
            } else if (extra != 0) {
                shift(change);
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
                event.addListener(Button.builder(Component.literal("Animations"),
                                button -> Minecraft.getInstance().setScreen(new FbaniScreens.Actions(title)))
                        .bounds(4, 28, 100, 20)
                        .build());
            } else if (event.getScreen() instanceof PauseScreen pause) {
                event.addListener(Button.builder(Component.literal("Animations"),
                                button -> Minecraft.getInstance().setScreen(new FbaniScreens.Actions(pause)))
                        .bounds(4, 4, 100, 20)
                        .build());
                event.addListener(Button.builder(Component.literal("Movement settings"),
                                button -> Minecraft.getInstance().setScreen(new MovementSettingsScreen(pause)))
                        .bounds(4, 28, 100, 20)
                        .build());
            }
        }
    }
}
