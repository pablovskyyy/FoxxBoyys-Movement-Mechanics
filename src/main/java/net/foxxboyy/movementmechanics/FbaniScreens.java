package net.foxxboyy.movementmechanics;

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
        private String error = "";
        private int page;

        Picker(Screen parent, String title, boolean offerDefault, Consumer<Path> picked,
               BiConsumer<Path, AnimationImport.Imported> importPicked) {
            super(Component.literal(title));
            this.parent = parent;
            this.offerDefault = offerDefault;
            this.picked = picked;
            this.importPicked = importPicked;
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

        @Override
        protected void init() {
            int extra = offerDefault && inside == null ? 1 : 0;
            int count = (inside == null ? files.size() : inside.size()) + extra;
            int rows = Math.max(1, (height - 70) / 22);
            int pages = Math.max(1, (count + rows - 1) / rows);
            page = Math.min(page, pages - 1);
            for (int row = 0; row < rows && page * rows + row < count; row++) {
                int index = page * rows + row - extra;
                if (inside != null) {
                    AnimationImport.Imported one = inside.get(index);
                    add(width / 2 - 100, 28 + row * 22, 200, one.name(), () -> convert(one))
                            .active = taken == null || !taken.test(one.animation());
                    continue;
                }
                Path file = index < 0 ? null : files.get(index);
                Button button = add(width / 2 - 100, 28 + row * 22, 200,
                        file == null ? "Default (built in)" : file.getFileName().toString(), () -> pick(file));
                button.active = file == null || taken == null || !usedUp.computeIfAbsent(file, this::usedUp);
            }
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
                    page = 0;
                    rebuildWidgets();
                }
            });
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
            graphics.drawCenteredString(font, error, width / 2, height - 40, 0xFF5555);
            if (files.isEmpty() && !offerDefault) {
                graphics.drawCenteredString(font, "Nothing saved yet", width / 2, 40, 0xAAAAAA);
            }
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }

    static class Actions extends Screen {
        private final Screen parent;
        private String error = "";
        private int page;

        Actions(Screen parent) {
            super(Component.literal("Animation for each action"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            int w = Math.min(140, (width - 16) / 3);
            int left = (width - w * 3 - 8) / 2;
            int rows = Math.max(1, (height - 62) / 21);
            int perPage = rows * 3;
            int pages = (FbaniAction.ALL.length + perPage - 1) / perPage;
            page = Math.min(page, pages - 1);
            for (int i = 0; i < perPage && page * perPage + i < FbaniAction.ALL.length; i++) {
                FbaniAction action = FbaniAction.ALL[page * perPage + i];
                String file = FbaniChoices.file(action);
                String shown = file == null ? "Default"
                        : FbaniChoices.label(file) + (FbaniChoices.missing(action) ? " (missing)" : "");
                addRenderableWidget(Button.builder(Component.literal(action.label + ": " + shown),
                                b -> minecraft.setScreen(new Picker(this,
                                        action.label + (action.loops ? " (loops)" : " (plays once)"),
                                        true, picked -> {
                                    String failed = FbaniChoices.choose(action, picked);
                                    error = failed == null ? "" : failed;
                                    rebuildWidgets();
                                }, (from, imported) -> {
                                    String failed = FbaniChoices.chooseImport(action, from, imported);
                                    error = failed == null ? "" : failed;
                                    rebuildWidgets();
                                })))
                        .bounds(left + (i % 3) * (w + 4), 24 + (i / 3) * 21, w, 20).build());
            }
            if (pages > 1) {
                Button previous = addRenderableWidget(Button.builder(Component.literal("<"), b -> {
                    page--;
                    rebuildWidgets();
                }).bounds(width / 2 - 136, height - 24, 30, 20).build());
                previous.active = page > 0;
                Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> {
                    page++;
                    rebuildWidgets();
                }).bounds(width / 2 + 106, height - 24, 30, 20).build());
                next.active = page < pages - 1;
            }
            addRenderableWidget(Button.builder(Component.literal("All default"), b -> {
                for (FbaniAction action : FbaniAction.ALL) {
                    FbaniChoices.choose(action, null);
                }
                rebuildWidgets();
            }).bounds(width / 2 - 102, height - 24, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                    .bounds(width / 2 + 2, height - 24, 100, 20).build());
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
            graphics.drawCenteredString(font, error, width / 2, height - 36, 0xFF5555);
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }
}
