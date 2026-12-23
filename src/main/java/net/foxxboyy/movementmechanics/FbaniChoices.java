package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** This player's picks, kept in "choices.txt" next to the animations. Client only. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class FbaniChoices {

    private static final int COUNT = FbaniAction.ALL.length;
    private static final String[] FILES = new String[COUNT];
    private static final FbaniAnimation[] LOADED = new FbaniAnimation[COUNT];
    private static boolean read;
    private static boolean any;

    private FbaniChoices() {}

    /** Indexed by action, or null if everything is on default. */
    static FbaniAnimation[] own() {
        read();
        return any ? LOADED : null;
    }

    /** The chosen file name, or null for default. */
    static String file(FbaniAction action) {
        read();
        return FILES[action.ordinal()];
    }

    static boolean missing(FbaniAction action) {
        return file(action) != null && LOADED[action.ordinal()] == null;
    }

    /** Null picks the default. Returns why it failed, or null if it worked. */
    static String choose(FbaniAction action, Path file) {
        read();
        int i = action.ordinal();
        FbaniAnimation animation = null;
        if (file != null) {
            try {
                animation = FbaniAnimation.load(file);
            } catch (IOException e) {
                return "Can't open: " + e.getMessage();
            }
            if (animation.write().length() > FbaniPacket.MAX_TEXT) {
                return "Too many keyframes to share in multiplayer";
            }
        }
        FILES[i] = file == null ? null : file.getFileName().toString();
        LOADED[i] = animation;
        changed();
        send(i);
        return save();
    }

    /** Call after a file is saved, so actions using it pick up the changes. */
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

    private static FbaniAnimation load(String fileName) {
        try {
            FbaniAnimation animation = FbaniAnimation.load(AnimationEditorScreen.saveFolder().resolve(fileName));
            return animation.write().length() > FbaniPacket.MAX_TEXT ? null : animation;
        } catch (IOException e) {
            return null; // deleted or broken: falls back to the default
        }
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
                // Tall cover used to be one action. Old short wall picks are dropped for the new defaults
                boolean oldTall = key.equalsIgnoreCase("cover_tall");
                for (FbaniAction action : FbaniAction.ALL) {
                    if (action.name().equalsIgnoreCase(key) || oldTall
                            && (action == FbaniAction.COVER_TALL_IDLE || action == FbaniAction.COVER_TALL_WALK)) {
                        String name = line.substring(equals + 1).strip();
                        // Plain file names only
                        if (name.endsWith(FbaniAnimation.EXTENSION) && !name.contains("/") && !name.contains("\\")) {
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
                lines.add(action.name().toLowerCase(java.util.Locale.ROOT) + "=" + FILES[action.ordinal()]);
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
