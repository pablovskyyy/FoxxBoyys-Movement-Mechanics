package net.foxxboyy.movementmechanics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Who is which Team Fortress 2 class. The server builds this from the config lists
 * and sends it to the clients. A player is only ever in one class.
 */
public final class PlayerClasses {

    /** Lower-case player name to class. Replaced as a whole, never edited. */
    private static volatile Map<String, TF2Class> server = Map.of();
    private static volatile Map<String, TF2Class> client = Map.of();
    private static volatile String localName;
    private static volatile MovementMode clientMode;
    private static volatile MovementMode sentMode;

    private record Scoped(TF2Class tfClass, boolean clientSide) {}

    private static final ThreadLocal<Scoped> SCOPE = new ThreadLocal<>();

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    /** Makes Config read this player's class until the scope is closed. Needed for all server code. */
    public static Scope of(Player player) {
        Scoped before = SCOPE.get();
        SCOPE.set(new Scoped(classOf(player), player.level().isClientSide));
        return () -> {
            if (before == null) {
                SCOPE.remove();
            } else {
                SCOPE.set(before);
            }
        };
    }

    /** The scoped player's class, or on a client the local player's. Null = no class. */
    static TF2Class current() {
        Scoped scoped = SCOPE.get();
        if (scoped != null) {
            return scoped.tfClass();
        }
        String name = localName;
        return name == null ? null : client.get(name);
    }

    public static TF2Class classOf(Player player) {
        // The profile can still be missing while the entity is being constructed
        if (player.getGameProfile() == null) {
            return null;
        }
        Map<String, TF2Class> map = player.level().isClientSide ? client : server;
        return map.get(lower(player.getGameProfile().getName()));
    }

    /** The preset the server told this client about. Null in server code. */
    static MovementMode syncedMode() {
        Scoped scoped = SCOPE.get();
        return scoped != null && !scoped.clientSide() ? null : clientMode;
    }

    static void sync() {
        sentMode = Config.MOVEMENT_MODE.get();
        PacketDistributor.sendToAllPlayers(new ClassSyncPacket(server, sentMode));
    }

    static Map<String, TF2Class> all() {
        return server;
    }

    private static String lower(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    static void receive(Player local, Map<String, TF2Class> map, MovementMode mode) {
        localName = lower(local.getGameProfile().getName());
        client = Map.copyOf(map);
        clientMode = mode;
        local.level().players().forEach(Player::refreshDimensions);
    }

    /** Moves a player to a class (null = no class), leaving any class they were in. */
    static void assign(MinecraftServer mc, String name, TF2Class target) {
        for (TF2Class c : TF2Class.values()) {
            List<String> list = new ArrayList<>(Config.CLASS_PLAYERS.get(c).get());
            list.removeIf(entry -> lower(entry).equals(lower(name)));
            if (c == target) {
                list.add(name);
            }
            Config.CLASS_PLAYERS.get(c).set(list);
        }
        Config.SPEC.save();
        reconcile(mc);
    }

    /**
     * Reads the config lists. If a name is in more than one (edited by hand), the class
     * it was newly added to wins and the name is removed from the others.
     */
    static synchronized void reconcile(MinecraftServer mc) {
        Map<String, List<TF2Class>> found = new LinkedHashMap<>();
        for (TF2Class c : TF2Class.values()) {
            for (String entry : Config.CLASS_PLAYERS.get(c).get()) {
                if (!entry.isBlank()) {
                    found.computeIfAbsent(lower(entry), k -> new ArrayList<>()).add(c);
                }
            }
        }

        Map<String, TF2Class> before = server;
        Map<String, TF2Class> next = new HashMap<>();
        found.forEach((name, classes) -> {
            TF2Class old = before.get(name);
            TF2Class keep = classes.stream().filter(c -> c != old).findFirst().orElse(classes.get(0));
            if (classes.stream().distinct().count() > 1) {
                FoxxBoyysMovementMechanics.LOGGER.warn("{} is listed in several classes {}, keeping {}",
                        name, classes, keep);
            }
            next.put(name, keep);
        });

        boolean changedLists = false;
        for (TF2Class c : TF2Class.values()) {
            Map<String, String> clean = new LinkedHashMap<>();
            for (String entry : Config.CLASS_PLAYERS.get(c).get()) {
                if (next.get(lower(entry)) == c) {
                    clean.putIfAbsent(lower(entry), entry);
                }
            }
            List<String> result = new ArrayList<>(clean.values());
            if (!result.equals(Config.CLASS_PLAYERS.get(c).get())) {
                Config.CLASS_PLAYERS.get(c).set(result);
                changedLists = true;
            }
        }

        server = Map.copyOf(next);
        if (changedLists) {
            Config.SPEC.save();
        }
        if (!server.equals(before) || Config.MOVEMENT_MODE.get() != sentMode) {
            sync();
            mc.getPlayerList().getPlayers().forEach(ServerPlayer::refreshDimensions);
        }
    }

    static void clear() {
        server = Map.of();
        sentMode = null;
    }
}
