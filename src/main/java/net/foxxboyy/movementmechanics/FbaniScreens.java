package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class FbaniScreens {
    private FbaniScreens() {}

    /** Translucent black, drawn over the world or the title screen panorama. */
    static void darken(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, 0x90000000);
    }

    /** Copies dropped animation files into the saves folder, never overwriting. Returns what happened. */
    static String importDropped(List<Path> paths) {
        int added = 0;
        int failed = 0;
        Path folder = AnimationEditorScreen.saveFolder();
        for (Path path : paths) {
            String name = path.getFileName().toString();
            String lower = name.toLowerCase(Locale.ROOT);
            if (!Files.isRegularFile(path)
                    || !(lower.endsWith(FbaniAnimation.EXTENSION) || AnimationImport.handles(lower))) {
                failed++;
                continue;
            }
            try {
                Files.createDirectories(folder);
                Path target = folder.resolve(name);
                int dot = name.lastIndexOf('.');
                for (int i = 2; Files.exists(target); i++) {
                    target = folder.resolve(name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
                }
                Files.copy(path, target);
                added++;
            } catch (IOException e) {
                FoxxBoyysMovementMechanics.LOGGER.error("Could not import {}", path, e);
                failed++;
            }
        }
        return "Added " + added + (failed > 0 ? ", skipped " + failed : "");
    }

    static class Picker extends Screen {
        private final Screen parent;
        private final boolean offerDefault;

        private final Consumer<Path> picked;
        /** Takes an import and the file it came from. No .fbani is written for it. */
        private final BiConsumer<Path, AnimationImport.Imported> importPicked;
        private Path source;
        /** Animations to gray out. Null lets everything be picked. */
        Predicate<FbaniAnimation> taken;
        /** Which listed files have nothing left to pick, so each is only read once. */
        private final Map<Path, Boolean> usedUp = new HashMap<>();
        private List<Path> files = List.of();
        /** What a chosen .json holds, when it holds several. Null while listing files. */
        private List<AnimationImport.Imported> inside;
        /** What "Default" looks like, or null for standing still. */
        FbaniAnimation fallback;
        private final Map<Path, FbaniAnimation> previews = new HashMap<>();
        private AnimationPreview preview;
        private String error = "";
        private int page;
        private net.minecraft.client.gui.components.EditBox search;
        private String query = "";

        Picker(Screen parent, String title, boolean offerDefault, Consumer<Path> picked,
               BiConsumer<Path, AnimationImport.Imported> importPicked) {
            super(Component.literal(title));
            this.parent = parent;
            this.offerDefault = offerDefault;
            this.picked = picked;
            this.importPicked = importPicked;
            scan();
        }

        @Override
        public void onFilesDrop(List<Path> paths) {
            String result = importDropped(paths);
            inside = null;
            usedUp.clear();
            page = 0;
            scan();
            error = result;
            rebuildWidgets();
        }

        private void scan() {
            try (Stream<Path> found = Files.list(AnimationEditorScreen.saveFolder())) {
                files = found.filter(f -> {
                    String name = f.toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(FbaniAnimation.EXTENSION) || AnimationImport.handles(name);
                }).sorted().toList();
            } catch (IOException e) {
            }
            addEmotes();
        }

        /** Lists Emotecraft's own folder too. */
        private void addEmotes() {
            Path emotes = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("emotes");
            if (!Files.isDirectory(emotes)) {
                return;
            }
            try (Stream<Path> found = Files.walk(emotes, 3)) {
                List<Path> all = new java.util.ArrayList<>(files);
                found.filter(f -> Files.isRegularFile(f)
                        && AnimationImport.handles(f.toString()))
                        .sorted().forEach(all::add);
                files = all;
            } catch (IOException | java.io.UncheckedIOException e) {
                error = "Can't read the emotes folder";
            }
        }

        /** Whether everything in this file is taken. A file that can't be read stays clickable, to say why. */
        private boolean usedUp(Path file) {
            try {
                if (AnimationImport.handles(file.toString())) {
                    return AnimationImport.load(file).stream().allMatch(one -> taken.test(one.animation()));
                }
                return taken.test(FbaniAnimation.load(file));
            } catch (IOException e) {
                return false;
            }
        }

        private Button add(int x, int y, int w, String label, Runnable action) {
            return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                    .bounds(x, y, w, 20).build());
        }

        private void done(Path file) {
            minecraft.setScreen(parent);
            picked.accept(file);
        }

        private void pick(Path file) {
            if (file == null || !AnimationImport.handles(file.toString())) {
                done(file);
                return;
            }
            source = file;
            try {
                List<AnimationImport.Imported> found = AnimationImport.load(file);
                if (found.size() == 1) {
                    convert(found.get(0));
                } else {
                    inside = found;
                    search.setValue("");
                    error = "";
                    page = 0;
                    rebuildWidgets();
                }
            } catch (IOException e) {
                error = "Can't import: " + e.getMessage();
            }
        }

        private void convert(AnimationImport.Imported imported) {
            // Before going back, so the editor's name box is built with the new name
            importPicked.accept(source, imported);
            minecraft.setScreen(parent);
        }

        /** The first animation in a file, read once. Null if it can't be read. */
        private FbaniAnimation shown(Path file) {
            if (!previews.containsKey(file)) {
                FbaniAnimation found = null;
                try {
                    if (AnimationImport.handles(file.toString())) {
                        List<AnimationImport.Imported> all = AnimationImport.load(file);
                        found = all.isEmpty() ? null : all.get(0).animation();
                    } else {
                        found = FbaniAnimation.load(file);
                    }
                } catch (IOException e) {
                }
                previews.put(file, found);
            }
            return previews.get(file);
        }

        private boolean matches(String name) {
            return FbaniChoices.withoutExtension(name).toLowerCase(Locale.ROOT)
                    .contains(query.strip().toLowerCase(Locale.ROOT));
        }

        @Override
        protected void init() {
            if (preview == null) {
                preview = new AnimationPreview();
            }
            if (search == null) {
                search = new net.minecraft.client.gui.components.EditBox(font, 0, 0, 160, 16,
                        Component.literal("Search"));
                search.setHint(Component.literal("Search..."));
                search.setResponder(text -> {
                    if (!text.equals(query)) {
                        query = text;
                        page = 0;
                        rebuildWidgets();
                    }
                });
            }
            search.setPosition(width / 2 - 80, 18);
            addRenderableWidget(search);
            setFocused(search);
            // Indices into what is listed, with -1 for "Default"
            List<Integer> shownTiles = new java.util.ArrayList<>();
            if (offerDefault && inside == null && matches("Default")) {
                shownTiles.add(-1);
            }
            for (int i = 0; i < (inside == null ? files.size() : inside.size()); i++) {
                if (matches(inside == null ? files.get(i).getFileName().toString() : inside.get(i).name())) {
                    shownTiles.add(i);
                }
            }
            int count = shownTiles.size();
            // Six by three, with shorter tiles on a low window
            int columns = Math.max(1, Math.min(6, (width - 16) / 62));
            int rows = 3;
            int pitch = Math.max(36, Math.min(62, (height - 66) / rows));
            int size = columns * rows;
            int pages = Math.max(1, (count + size - 1) / size);
            page = Math.min(page, pages - 1);
            int left = (width - columns * 62 + 4) / 2;
            for (int i = 0; i < size && page * size + i < count; i++) {
                int index = shownTiles.get(page * size + i);
                int x = left + i % columns * 62;
                int y = 38 + i / columns * pitch;
                if (inside != null) {
                    AnimationImport.Imported one = inside.get(index);
                    addRenderableWidget(new Tile(x, y, pitch - 4, FbaniChoices.withoutExtension(one.name()),
                            one::animation, () -> convert(one)))
                            .active = taken == null || !taken.test(one.animation());
                    continue;
                }
                Path file = index < 0 ? null : files.get(index);
                Button button = addRenderableWidget(new Tile(x, y, pitch - 4, file == null ? "Default"
                        : FbaniChoices.withoutExtension(file.getFileName().toString()),
                        () -> file == null ? fallback : shown(file), () -> pick(file)));
                button.active = file == null || taken == null || !usedUp.computeIfAbsent(file, this::usedUp);
            }
            add(width / 2 + 84, 16, 56, "Folder", () -> {
                try {
                    Path folder = AnimationEditorScreen.saveFolder();
                    java.nio.file.Files.createDirectories(folder);
                    net.minecraft.Util.getPlatform().openFile(folder.toFile());
                } catch (IOException e) {
                    error = "Can't open the folder";
                }
            });
            if (page > 0) {
                add(width / 2 - 100, height - 28, 30, "<", () -> {
                    page--;
                    rebuildWidgets();
                });
            }
            if (page < pages - 1) {
                add(width / 2 + 70, height - 28, 30, ">", () -> {
                    page++;
                    rebuildWidgets();
                });
            }
            add(width / 2 - 50, height - 28, 100, "Back", () -> {
                if (inside == null) {
                    onClose();
                } else {
                    inside = null;
                    search.setValue("");
                    page = 0;
                    rebuildWidgets();
                }
            });
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (minecraft.level == null) {
                renderPanorama(graphics, partialTick);
            }
            darken(graphics, width, height);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 6, 0xFFFFFF);
            graphics.drawCenteredString(font, error, width / 2, height - 40, 0xFF5555);
            if (files.isEmpty() && !offerDefault) {
                graphics.drawCenteredString(font, "Nothing saved yet", width / 2, 44, 0xAAAAAA);
            }
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }

        /** A dark square like a section of the emote wheel, with the animation playing in it. */
        private class Tile extends Button {
            private final java.util.function.Supplier<FbaniAnimation> animation;

            Tile(int x, int y, int tall, String name, java.util.function.Supplier<FbaniAnimation> animation,
                    Runnable action) {
                super(x, y, 58, tall, Component.literal(name), b -> action.run(), DEFAULT_NARRATION);
                this.animation = animation;
            }

            @Override
            protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                graphics.fill(getX(), getY(), getX() + width, getY() + height,
                        active && isHoveredOrFocused() ? 0xC0303030 : 0x90000000);
                RainbowMenus.paint(graphics, this);
                preview.draw(graphics, animation.get(), null, getX() + width / 2,
                        getY() + Math.round((height - 14) * 0.53F), (height - 14) * 0.4F);
                renderScrollingString(graphics, Minecraft.getInstance().font, getMessage(), getX() + 3,
                        getY() + height - 13, getX() + width - 3, getY() + height - 2, active ? 0xFFFFFF : 0x777777);
            }
        }
    }

    /** One tile per action, like a multiple choice question, a page at a time. */
    static class Actions extends Screen {
        private final Screen parent;
        private final FbaniAction[] offered = java.util.Arrays.stream(FbaniAction.ALL)
                .filter(FbaniAction::choosable).toArray(FbaniAction[]::new);
        private AnimationPreview preview;
        private String error = "";
        private int page;
        private int pages = 1;

        @Override
        public void onFilesDrop(List<Path> paths) {
            error = importDropped(paths);
        }

        Actions(Screen parent) {
            super(Component.literal("Animation for each action"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            if (preview == null) {
                preview = new AnimationPreview();
            }
            int columns = Math.max(1, Math.min(6, (width - 16) / 86));
            int rows = Math.max(1, (height - 58) / 88);
            int size = columns * rows;
            pages = (offered.length + size - 1) / size;
            page = Math.min(page, pages - 1);
            int left = (width - columns * 86 + 4) / 2;
            for (int i = 0; i < size && page * size + i < offered.length; i++) {
                addRenderableWidget(new Tile(left + i % columns * 86, 24 + i / columns * 88,
                        offered[page * size + i]));
            }
            addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
                    .bounds(width / 2 - 136, height - 24, 30, 20).build()).active = page > 0;
            addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
                    .bounds(width / 2 + 106, height - 24, 30, 20).build()).active = page < pages - 1;
            addRenderableWidget(Button.builder(Component.literal("All default"), b -> {
                for (FbaniAction action : FbaniAction.ALL) {
                    FbaniChoices.choose(action, null);
                }
                rebuildWidgets();
            }).bounds(width / 2 - 102, height - 24, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                    .bounds(width / 2 + 2, height - 24, 100, 20).build());
        }

        private void turn(int by) {
            int next = Math.max(0, Math.min(pages - 1, page + by));
            if (next != page) {
                page = next;
                rebuildWidgets();
            }
        }

        /** What an action plays now: the chosen animation, or else the built-in one. */
        private static FbaniAnimation current(FbaniAction action) {
            FbaniAnimation[] own = FbaniChoices.own();
            FbaniAnimation chosen = own == null ? null : own[action.ordinal()];
            return chosen != null ? chosen : FbaniDefaults.get(action);
        }

        private void open(FbaniAction action) {
            Picker picker = new Picker(this, action.label + (action.loops ? " (loops)" : " (plays once)"),
                    true, picked -> {
                String failed = FbaniChoices.choose(action, picked);
                error = failed == null ? "" : failed;
            }, (from, imported) -> {
                String failed = FbaniChoices.chooseImport(action, from, imported);
                error = failed == null ? "" : failed;
            });
            picker.fallback = FbaniDefaults.get(action);
            minecraft.setScreen(picker);
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (minecraft.level == null) {
                renderPanorama(graphics, partialTick);
            }
            darken(graphics, width, height);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
            graphics.drawCenteredString(font, error, width / 2, height - 35, 0xFF5555);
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

        private class Tile extends Button {
            private final FbaniAction action;

            Tile(int x, int y, FbaniAction action) {
                super(x, y, 82, 84, Component.literal(action.label), b -> open(action), DEFAULT_NARRATION);
                this.action = action;
            }

            @Override
            protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                graphics.fill(getX(), getY(), getX() + width, getY() + height,
                        isHovered() ? 0xC0404040 : 0x90000000);
                RainbowMenus.paint(graphics, this);
                preview.draw(graphics, current(action),
                        action == FbaniAction.COVER_TALL_WALK ? current(FbaniAction.COVER_TALL_IDLE) : null,
                        getX() + width / 2, getY() + 31, 23.0F);
                String file = FbaniChoices.file(action);
                String choice = file == null ? "Default"
                        : FbaniChoices.label(file) + (FbaniChoices.missing(action) ? " (missing)" : "");
                line(graphics, getMessage(), getY() + height - 23, 0xFFFFFF);
                line(graphics, Component.literal(choice), getY() + height - 12, 0xAAAAAA);
            }

            private void line(GuiGraphics graphics, Component text, int y, int color) {
                renderScrollingString(graphics, Minecraft.getInstance().font, text, getX() + 3, y,
                        getX() + width - 3, y + 10, color);
            }
        }
    }
}
