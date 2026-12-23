package net.foxxboyy.movementmechanics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** The file list and the "which animation for which action" menu. */
final class FbaniScreens {

    private FbaniScreens() {}

    /** Lists the saved animations, a page at a time. */
    static class Picker extends Screen {
        private final Screen parent;
        private final boolean offerDefault;
        /** Given null for "Default". */
        private final Consumer<Path> picked;
        private List<Path> files = List.of();
        private int page;

        Picker(Screen parent, String title, boolean offerDefault, Consumer<Path> picked) {
            super(Component.literal(title));
            this.parent = parent;
            this.offerDefault = offerDefault;
            this.picked = picked;
            try (Stream<Path> found = Files.list(AnimationEditorScreen.saveFolder())) {
                files = found.filter(f -> f.toString().toLowerCase(Locale.ROOT)
                        .endsWith(FbaniAnimation.EXTENSION)).sorted().toList();
            } catch (IOException e) {
                // no folder yet: nothing saved
            }
        }

        private void add(int x, int y, int w, String label, Runnable action) {
            addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                    .bounds(x, y, w, 20).build());
        }

        private void pick(Path file) {
            picked.accept(file); // first, so the parent is rebuilt with the result
            minecraft.setScreen(parent);
        }

        @Override
        protected void init() {
            int extra = offerDefault ? 1 : 0;
            int count = files.size() + extra;
            int rows = Math.max(1, (height - 70) / 22);
            int pages = Math.max(1, (count + rows - 1) / rows);
            page = Math.min(page, pages - 1);
            for (int row = 0; row < rows && page * rows + row < count; row++) {
                int index = page * rows + row - extra;
                Path file = index < 0 ? null : files.get(index);
                add(width / 2 - 100, 28 + row * 22, 200,
                        file == null ? "Default (built in)" : file.getFileName().toString(), () -> pick(file));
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
            add(width / 2 - 50, height - 28, 100, "Back", this::onClose);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
            if (files.isEmpty() && !offerDefault) {
                graphics.drawCenteredString(font, "Nothing saved yet", width / 2, 40, 0xAAAAAA);
            }
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }

    /** One button per action, showing what it currently plays. */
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
                        : file.substring(0, file.length() - FbaniAnimation.EXTENSION.length())
                        + (FbaniChoices.missing(action) ? " (missing)" : "");
                addRenderableWidget(Button.builder(Component.literal(action.label + ": " + shown),
                                b -> minecraft.setScreen(new Picker(this,
                                        action.label + (action.loops ? " (loops)" : " (plays once)"),
                                        true, picked -> {
                                    String failed = FbaniChoices.choose(action, picked);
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
