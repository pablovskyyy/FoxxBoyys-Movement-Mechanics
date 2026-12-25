package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class FbaniChoices {
    private static final int COUNT = FbaniAction.ALL.length;
    private static final String[] FILES = new String[COUNT];
    private static final FbaniAnimation[] LOADED = new FbaniAnimation[COUNT];
    private static boolean read;
    private static boolean any;

    private FbaniChoices() {}

    static FbaniAnimation[] own() {
        read();
        return any ? LOADED : null;
    }

    static String file(FbaniAction action) {
        read();
        return FILES[action.ordinal()];
    }

    static boolean missing(FbaniAction action) {
        return file(action) != null && LOADED[action.ordinal()] == null;
    }

    /** A saved .fbani, or null for the default. */
    static String choose(FbaniAction action, Path file) {
        if (file == null) {
            return set(action, null, null);
        }
        try {
            return set(action, file.getFileName().toString(), FbaniAnimation.load(file));
        } catch (IOException e) {
            return "Can't open: " + e.getMessage();
        }
    }

    /** One animation of another format's file. Only where it came from is remembered. */
    static String chooseImport(FbaniAction action, Path file, AnimationImport.Imported imported) {
        return set(action, reference(file, imported), imported.animation());
    }

    /** How an animation inside another format's file is written down. */
    static String reference(Path file, AnimationImport.Imported imported) {
        String from = FMLPaths.GAMEDIR.get().relativize(file).toString().replace('\\', '/');
        return from + "|" + imported.name();
    }

    /** The name to show for a choice. */
    static String label(String choice) {
        return withoutExtension(choice.substring(choice.indexOf('|') + 1));
    }

    static String withoutExtension(String name) {
        return name.replaceFirst("(?i)\\.(fbani|emotecraft|json)$", "");
    }

    private static String set(FbaniAction action, String choice, FbaniAnimation animation) {
        read();
        int i = action.ordinal();
        if (animation != null && animation.write().length() > FbaniPacket.MAX_TEXT) {
            return "Too many keyframes to share in multiplayer";
        }
        FILES[i] = choice;
        LOADED[i] = animation;
        changed();
        send(i);
        return save();
    }

    static void reload(String fileName) {
        read();
        for (int i = 0; i < COUNT; i++) {
            if (fileName.equalsIgnoreCase(FILES[i])) {
                LOADED[i] = load(FILES[i]);
                changed();
                send(i);
            }
        }
    }

    static FbaniAnimation load(String choice) {
        try {
            int bar = choice.indexOf('|');
            FbaniAnimation animation = null;
            if (bar < 0) {
                animation = FbaniAnimation.load(AnimationEditorScreen.saveFolder().resolve(choice));
            } else {
                List<AnimationImport.Imported> found =
                        AnimationImport.load(FMLPaths.GAMEDIR.get().resolve(choice.substring(0, bar)));
                for (AnimationImport.Imported one : found) {
                    if (found.size() == 1 || one.name().equals(choice.substring(bar + 1))) {
                        animation = one.animation();
                        break;
                    }
                }
            }
            if (animation == null || animation.write().length() > FbaniPacket.MAX_TEXT) {
                FoxxBoyysMovementMechanics.LOGGER.error("Animation {} is gone or too long", choice);
                return null;
            }
            return animation;
        } catch (IOException | java.nio.file.InvalidPathException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not load animation {}", choice, e);
            return null;
        }
    }

    /** Whether a line of choices.txt names something this can load, inside the game folder. */
    static boolean valid(String choice) {
        int bar = choice.indexOf('|');
        if (bar < 0) {
            return choice.endsWith(FbaniAnimation.EXTENSION) && !choice.contains("/") && !choice.contains("\\");
        }
        String path = choice.substring(0, bar);
        return AnimationImport.handles(path) && !path.startsWith("/") && !path.contains("..") && !path.contains(":");
    }

    private static void changed() {
        any = false;
        for (FbaniAnimation animation : LOADED) {
            any |= animation != null;
        }
    }

    private static void read() {
        if (read) {
            return;
        }
        read = true;
        Path file = AnimationEditorScreen.saveFolder().resolve("choices.txt");
        if (!Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int equals = line.indexOf('=');
                if (equals < 0) {
                    continue;
                }
                String key = line.substring(0, equals).strip();

                if (key.equalsIgnoreCase("wall_run")) {
                    key = FbaniAction.WALL_LEFT.name();
                }

                boolean oldTall = key.equalsIgnoreCase("cover_tall");
                for (FbaniAction action : FbaniAction.ALL) {
                    if (action.choosable() && (action.name().equalsIgnoreCase(key) || oldTall
                            && (action == FbaniAction.COVER_TALL_IDLE || action == FbaniAction.COVER_TALL_WALK))) {
                        String name = line.substring(equals + 1).strip();

                        if (valid(name)) {
                            FILES[action.ordinal()] = name;
                            LOADED[action.ordinal()] = load(name);
                        }
                    }
                }
            }
            changed();
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not read {}", file, e);
        }
    }

    private static String save() {
        List<String> lines = new ArrayList<>();
        for (FbaniAction action : FbaniAction.ALL) {
            if (FILES[action.ordinal()] != null) {
                String key = action == FbaniAction.WALL_LEFT ? "wall_run"
                        : action.name().toLowerCase(java.util.Locale.ROOT);
                lines.add(key + "=" + FILES[action.ordinal()]);
            }
        }
        try {
            Path folder = AnimationEditorScreen.saveFolder();
            Files.createDirectories(folder);
            Files.write(folder.resolve("choices.txt"), lines, StandardCharsets.UTF_8);
            return null;
        } catch (IOException e) {
            return "Could not save your choices";
        }
    }

    private static void send(int action) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getConnection() != null) {
            PacketDistributor.sendToServer(new FbaniPacket(mc.player.getUUID(), action,
                    LOADED[action] == null ? "" : LOADED[action].write()));
        }
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        // Read again on every join, so what plays is what is on disk now
        read = false;
        java.util.Arrays.fill(FILES, null);
        java.util.Arrays.fill(LOADED, null);
        any = false;
        read();
        for (int i = 0; i < COUNT; i++) {
            if (LOADED[i] != null) {
                send(i);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FbaniPacket.clearClient();
    }
}
