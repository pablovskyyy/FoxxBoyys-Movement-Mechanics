package net.foxxboyy.movementmechanics;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

final class MovementSettingsScreen extends Screen {
    private enum View { MAIN, PRESETS, FEATURES, CAMERA, SECRET }

    private static final String[] LEVELS = {"Off", "Low", "Normal", "High"};
    private static final double[] SCALE = {0.0, 0.5, 1.0, 1.75};

    /** An effect and the value that counts as "Normal". */
    private record Effect(String label, String help, ClientConfig.DoubleSetting setting, double normal) {}

    private static final List<Effect> EFFECTS = List.of(
            new Effect("Wider view when fast", "The view zooms out as you speed up",
                    ClientConfig.FOV_SPEED_BOOST, 20.0),
            new Effect("Speed lines", "White streaks when moving fast",
                    ClientConfig.SPEED_LINES_OPACITY, 0.55),
            new Effect("Shake when fast", "The camera shakes at high speed",
                    ClientConfig.SHAKE_STRENGTH, 1.0),
            new Effect("Explosion shake", "The camera shakes near explosions",
                    ClientConfig.EXPLOSION_SHAKE_STRENGTH, 3.0),
            new Effect("Wall run tilt", "The camera leans while wall running",
                    ClientConfig.WALL_RUN_TILT, 8.0),
            new Effect("Landing dip", "The camera sinks on hard landings",
                    ClientConfig.CAMERA_LAND_DIP, 0.6),
            new Effect("Landing nod", "The camera looks down a bit on hard landings",
                    ClientConfig.LAND_PITCH, 6.0),
            new Effect("Falling lag", "The camera trails behind while falling",
                    ClientConfig.CAMERA_FALL_LAG, 0.6));

    /** The mod's own logo, registered as a texture the first time it is drawn. */
    private static final ResourceLocation LOGO = ResourceLocation.fromNamespaceAndPath(
            FoxxBoyysMovementMechanics.MODID, "mod_logo");

    private MenuStunts stunts;
    private int logoWidth;
    private int logoHeight;
    private int logoX, logoY, logoW, logoH;
    private int clicks;
    private long lastClick;
    private final Screen parent;
    private final View view;
    private int page;
    private int pages = 1;
    private String shown = "";

    MovementSettingsScreen(Screen parent) {
        this(parent, View.MAIN);
    }

    private MovementSettingsScreen(Screen parent, View view) {
        super(Component.literal(switch (view) {
            case MAIN -> "Movement settings";
            case PRESETS -> "Choose a preset";
            case FEATURES -> "Features of the current preset";
            case CAMERA -> "Camera effects (only for you)";
            case SECRET -> "Secret menu";
        }));
        this.parent = parent;
        this.view = view;
    }

    private boolean allowed() {
        return minecraft.hasSingleplayerServer() || minecraft.player != null && minecraft.player.hasPermissions(2);
    }

    @Override
    protected void init() {
        shown = state();
        switch (view) {
            case MAIN -> {
                View[] views = {View.PRESETS, View.FEATURES, View.CAMERA};
                String[] names = {"Presets", "Features", "Camera effects"};
                int w = Math.max(120, (int) (width * 0.43));
                for (int i = 0; i < views.length; i++) {
                    View next = views[i];
                    addRenderableWidget(new Tile((width - w) / 2, (int) (height * (0.307 + i * 0.145)), w,
                            (int) (height * 0.133), names[i], "",
                            () -> minecraft.setScreen(new MovementSettingsScreen(this, next))));
                }
            }
            case PRESETS -> {
                MovementMode[] modes = MovementMode.values();
                for (int i = 0; i < modes.length; i++) {
                    MovementMode mode = modes[i];
                    boolean current = mode == Config.mode();
                    tile(i, modes.length, name(mode), current ? "Selected" : "", null,
                            () -> send(SettingsPacket.PRESET, mode, 0, false)).active = allowed() && !current;
                }
            }
            case FEATURES -> features();
            case CAMERA -> camera();
            case SECRET -> secret();
        }

        if (view == View.CAMERA) {
            add("All off", "Turns every camera effect off. Good for motion sickness",
                    width / 2 - 154, height - 24, 100, () -> {
                        EFFECTS.forEach(effect -> set(effect, 0));
                        saveCamera();
                    });
            add("Reset", "Back to how each preset came", width / 2 - 50, height - 24, 100, () -> {
                ClientConfig.resetCamera();
                saveCamera();
            });
            add("Done", null, width / 2 + 54, height - 24, 100, this::onClose);
        } else if (view == View.FEATURES) {
            add("Done", null, width / 2 + 2, height - 24, 100, this::onClose);
        } else if (view == View.PRESETS || view == View.SECRET) {
            add("Done", null, width / 2 - 50, height - 24, 100, this::onClose);
        } else {
            int w = Math.max(70, (int) (width * 0.22));
            addRenderableWidget(new Tile((width - w) / 2, (int) (height * 0.75), w,
                    (int) (height * 0.1), "Done", "", this::onClose));
        }
    }

    private int columns() {
        return Math.max(1, Math.min(6, (width - 16) / 86));
    }

    /** The i-th square of a centered grid of count squares. */
    private Button tile(int i, int count, String label, String value, String help, Runnable action) {
        int columns = Math.min(columns(), count);
        int left = (width - columns * 86 + 4) / 2;
        Tile tile = new Tile(left + i % columns * 86, 24 + i / columns * 44, 82, 40, label, value, action);
        if (help != null) {
            tile.setTooltip(Tooltip.create(Component.literal(help)));
        }
        return addRenderableWidget(tile);
    }

    private Button add(String label, String help, int x, int y, int w, Runnable action) {
        Tile tile = new Tile(x, y, w, 20, label, "", action);
        if (help != null) {
            tile.setTooltip(Tooltip.create(Component.literal(help)));
        }
        return addRenderableWidget(tile);
    }

    private void features() {
        MovementMode mode = Config.mode();
        int perPage = columns() * Math.max(1, (height - 62) / 44);
        pages = Math.max(1, (SettingsPacket.FEATURES.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        int count = Math.min(perPage, SettingsPacket.FEATURES.size() - page * perPage);
        for (int i = 0; i < count; i++) {
            int index = page * perPage + i;
            SettingsPacket.Feature feature = SettingsPacket.FEATURES.get(index);
            boolean on = Config.profiles(feature.setting(), mode).get(0).get();
            tile(i, perPage, feature.label(), on ? "ON" : "OFF", null,
                    () -> send(SettingsPacket.FEATURE, mode, index, !on)).active = allowed();
        }
        add("<", null, width / 2 - 136, height - 24, 30, () -> turn(-1)).active = page > 0;
        add(">", null, width / 2 + 106, height - 24, 30, () -> turn(1)).active = page < pages - 1;
        add("Reset preset", "Puts every feature above back to how the preset came",
                width / 2 - 102, height - 24, 100,
                () -> send(SettingsPacket.RESET, mode, 0, false)).active = allowed();
    }

    private void turn(int by) {
        int next = Math.max(0, Math.min(pages - 1, page + by));
        if (next != page) {
            page = next;
            rebuildWidgets();
        }
    }

    private void camera() {
        for (int i = 0; i < EFFECTS.size(); i++) {
            Effect effect = EFFECTS.get(i);
            int level = level(effect);
            tile(i, EFFECTS.size() + 2, effect.label(), level >= 0 ? LEVELS[level] : "Custom", effect.help(), () -> {
                        set(effect, (level(effect) + 1) % LEVELS.length);
                        saveCamera();
                    });
        }
        toggle(EFFECTS.size(), "Menu particles", ClientConfig.MENU_PARTICLES);
        toggle(EFFECTS.size() + 1, "Menu sounds", ClientConfig.MENU_SOUNDS);
    }

    private void toggle(int i, String label, ClientConfig.BoolSetting setting) {
        boolean on = setting.get();
        tile(i, EFFECTS.size() + 2, label, on ? "ON" : "OFF", null, () -> {
            ClientConfig.setAll(setting, !on);
            saveCamera();
        });
    }

    private void secret() {
        int players = ClientConfig.MENU_PLAYERS.get();
        tile(0, 9, "Players", Integer.toString(players), "Click to add one, up to 12", () -> {
            ClientConfig.MENU_PLAYERS.set((ClientConfig.MENU_PLAYERS.get() + 1) % 13);
            saveCamera();
        });
        secretToggle(1, "Menu particles", ClientConfig.MENU_PARTICLES);
        secretToggle(2, "Menu sounds", ClientConfig.MENU_SOUNDS);
        secretToggle(3, "Rainbow mode", ClientConfig.MENU_RAINBOW);
        secretToggle(4, "Vintage mode", ClientConfig.VINTAGE);
        secretToggle(5, "Wartime mode", ClientConfig.WARTIME);
        secretToggle(6, "Superhero mode", ClientConfig.SUPERHERO);
        secretToggle(7, "Upside-down mode", ClientConfig.UPSIDE_DOWN);
        secretToggle(8, "Paper mode", ClientConfig.PAPER);
    }

    private void secretToggle(int i, String label, ClientConfig.BoolSetting setting) {
        boolean on = setting.get();
        tile(i, 9, label, on ? "ON" : "OFF", null, () -> {
            ClientConfig.setAll(setting, !on);
            // Only one mode at a time
            var modes = java.util.List.of(ClientConfig.MENU_RAINBOW, ClientConfig.VINTAGE,
                    ClientConfig.WARTIME, ClientConfig.SUPERHERO, ClientConfig.UPSIDE_DOWN, ClientConfig.PAPER);
            if (!on && modes.contains(setting)) {
                modes.stream().filter(other -> other != setting)
                        .forEach(other -> ClientConfig.setAll(other, false));
            }
            saveCamera();
        });
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        if (view != View.MAIN || button != 0 || x < logoX || x >= logoX + logoW || y < logoY || y >= logoY + logoH) {
            return false;
        }
        long now = net.minecraft.Util.getMillis();
        clicks = now - lastClick < 600 ? clicks + 1 : 1;
        lastClick = now;
        if (ClientConfig.MENU_SOUNDS.get()) {
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.ANVIL_LAND, 1.0F + clicks * 0.1F, 0.3F));
        }
        if (stunts != null) {
            stunts.burst((float) x, (float) y);
        }
        if (clicks >= 7) {
            clicks = 0;
            minecraft.setScreen(new MovementSettingsScreen(this, View.SECRET));
        }
        return true;
    }

    private static int level(Effect effect) {
        double now = effect.setting().get();
        if (effect.setting() == ClientConfig.SPEED_LINES_OPACITY && !ClientConfig.SPEED_LINES_ENABLED.get()) {
            return 0;
        }
        for (int i = 0; i < SCALE.length; i++) {
            if (Math.abs(now - effect.normal() * SCALE[i]) < 0.001) {
                return i;
            }
        }
        if (ClientConfig.isDefault(effect.setting()) && effect.normal() != 0) {
            // A preset's own value can sit between levels, so name the closest one
            int closest = 0;
            for (int i = 1; i < SCALE.length; i++) {
                if (Math.abs(now - effect.normal() * SCALE[i]) < Math.abs(now - effect.normal() * SCALE[closest])) {
                    closest = i;
                }
            }
            return closest;
        }
        return -1;
    }

    /** For every preset, so the choice stays when the preset changes. */
    private static void set(Effect effect, int level) {
        ClientConfig.setAll(effect.setting(), effect.normal() * SCALE[level]);
        if (effect.setting() == ClientConfig.SPEED_LINES_OPACITY) {
            ClientConfig.setAll(ClientConfig.SPEED_LINES_ENABLED, level > 0);
        }
    }

    private void saveCamera() {
        ClientConfig.SPEC.save();
        rebuildWidgets();
    }

    private void send(int action, MovementMode mode, int feature, boolean on) {
        PacketDistributor.sendToServer(new SettingsPacket(action, mode.ordinal(), feature, on));
    }

    private static String name(MovementMode mode) {
        return switch (mode) {
            case VANILLA -> "Vanilla";
            case KARLSON -> "Karlson";
            case REALISTIC -> "Realistic";
            case TITANFALL -> "Titanfall";
            case TEAM_FORTRESS -> "Team Fortress 2";
            case COUNTER_STRIKE -> "Counter-Strike";
            case CUSTOM_1 -> "Custom 1";
            case CUSTOM_2 -> "Custom 2";
            case CUSTOM_3 -> "Custom 3";
            case SPIDERMAN -> "Spider-Man";
            case BALANCED -> "Balanced";
        };
    }

    /** What the server can change under this screen. */
    private String state() {
        StringBuilder state = new StringBuilder(Config.mode().key).append(allowed());
        if (view == View.FEATURES) {
            for (SettingsPacket.Feature feature : SettingsPacket.FEATURES) {
                state.append(Config.profiles(feature.setting(), Config.mode()).get(0).get() ? '1' : '0');
            }
        }
        return state.toString();
    }

    @Override
    public void tick() {
        if (!state().equals(shown)) {
            rebuildWidgets();
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            renderPanorama(graphics, partialTick);
        }
        FbaniScreens.darken(graphics, width, height);
        if (view == View.MAIN) {
            int count = ClientConfig.MENU_PLAYERS.get();
            if (stunts == null || stunts.count() != count) {
                stunts = new MenuStunts(count);
            }
            drawLogo(graphics);
            stunts.draw(graphics, width, height);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (view != View.MAIN || logoWidth == 0) {
            graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        }
        if (view == View.FEATURES || view == View.PRESETS) {
            String note = !allowed() ? "Only operators can change these here"
                    : view == View.FEATURES ? name(Config.mode()) + " (changes apply to everyone)" : "";
            graphics.drawCenteredString(font, note, width / 2, height - 35, 0xAAAAAA);
        }
    }

    /** False if the picture is missing. It keeps its own proportions at any size. */
    private boolean drawLogo(GuiGraphics graphics) {
        if (logoWidth == 0) {
            // The logoFile named in neoforge.mods.toml, which lies at the top of src/main/resources
            var mod = net.neoforged.fml.ModList.get().getModFileById(FoxxBoyysMovementMechanics.MODID);
            var file = net.neoforged.fml.ModList.get().getModContainerById(FoxxBoyysMovementMechanics.MODID)
                    .flatMap(container -> container.getModInfo().getLogoFile());
            if (mod == null || file.isEmpty()) {
                return false;
            }
            try (var in = java.nio.file.Files.newInputStream(mod.getFile().findResource(file.get()))) {
                var image = com.mojang.blaze3d.platform.NativeImage.read(in);
                logoWidth = image.getWidth();
                logoHeight = image.getHeight();
                minecraft.getTextureManager().register(LOGO,
                        new net.minecraft.client.renderer.texture.DynamicTexture(image));
            } catch (java.io.IOException e) {
                return false;
            }
        }
        float scale = Math.min(width * 0.6F / logoWidth, height * 0.27F / logoHeight);
        int w = (int) (logoWidth * scale);
        int h = (int) (logoHeight * scale);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        logoX = (width - w) / 2;
        logoY = (int) (height * 0.02);
        logoW = w;
        logoH = h;
        // Shakes for a moment after a click, dying down
        long since = net.minecraft.Util.getMillis() - lastClick;
        float shake = since < 300 ? (1.0F - since / 300.0F) * 5.0F : 0.0F;
        graphics.blit(LOGO, logoX + Math.round((float) Math.sin(since * 0.09) * shake),
                logoY + Math.round((float) Math.cos(since * 0.13) * shake * 0.5F), 0, 0, w, h, w, h);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY != 0) {
            turn(scrollY > 0 ? -1 : 1);
        }
        return true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** A dark square like the ones in the animation menu. */
    private static class Tile extends Button {
        private final String value;

        Tile(int x, int y, int w, int h, String label, String value, Runnable action) {
            super(x, y, w, h, Component.literal(label), b -> action.run(), DEFAULT_NARRATION);
            this.value = value;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    active && isHovered() ? 0x90505050 : 0x80000000);
            RainbowMenus.paint(graphics, this);
            var font = net.minecraft.client.Minecraft.getInstance().font;
            // Long names wrap onto a second line so the text can stay large
            float scale = 1.3F;
            var lines = font.split(getMessage(), (int) ((width - 4) / scale));
            int count = lines.size() + (value.isEmpty() ? 0 : 1);
            if (count * 10 * scale > height) {
                scale = (float) height / (count * 10);
                lines = font.split(getMessage(), (int) ((width - 4) / scale));
                count = lines.size() + (value.isEmpty() ? 0 : 1);
            }
            graphics.pose().pushPose();
            graphics.pose().translate(getX() + width / 2.0F, getY() + (height - (count * 10 - 2) * scale) / 2, 0);
            graphics.pose().scale(scale, scale, 1);
            int y = 0;
            for (var text : lines) {
                graphics.drawCenteredString(font, text, 0, y, active || !value.isEmpty() ? 0xFFFFFF : 0x777777);
                y += 10;
            }
            if (!value.isEmpty()) {
                graphics.drawCenteredString(font, value, 0, y, 0xAAAAAA);
            }
            graphics.pose().popPose();
        }
    }
}
