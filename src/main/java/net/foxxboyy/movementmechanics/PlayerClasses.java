package net.foxxboyy.movementmechanics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class PlayerClasses {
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

    static TF2Class current() {
        Scoped scoped = SCOPE.get();
        if (scoped != null) {
            return scoped.tfClass();
        }
        String name = localName;
        return name == null ? null : client.get(name);
    }

    public static TF2Class classOf(Player player) {
        if (player.getGameProfile() == null) {
            return null;
        }
        Map<String, TF2Class> map = player.level().isClientSide ? client : server;
        return map.get(lower(player.getGameProfile().getName()));
    }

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

    public enum TF2Class {
        SCOUT("scout"), SOLDIER("soldier"), PYRO("pyro"), DEMOMAN("demoman"), HEAVY("heavy"),
        ENGINEER("engineer"), MEDIC("medic"), SNIPER("sniper"), SPY("spy");

        public final String key;

        TF2Class(String key) {
            this.key = key;
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public record ClassSyncPacket(Map<String, TF2Class> classes, MovementMode mode) implements CustomPacketPayload {
        public static final Type<ClassSyncPacket> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "class_sync"));

        public static final StreamCodec<FriendlyByteBuf, ClassSyncPacket> STREAM_CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeVarInt(packet.classes().size());
                    packet.classes().forEach((name, tfClass) -> {
                        buf.writeUtf(name);
                        buf.writeEnum(tfClass);
                    });
                    buf.writeEnum(packet.mode());
                },
                buf -> {
                    Map<String, TF2Class> map = new HashMap<>();
                    for (int i = buf.readVarInt(); i > 0; i--) {
                        String name = buf.readUtf();
                        map.put(name, buf.readEnum(TF2Class.class));
                    }
                    return new ClassSyncPacket(map, buf.readEnum(MovementMode.class));
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("3").playToClient(TYPE, STREAM_CODEC, (packet, context) -> context.enqueueWork(() ->
                    PlayerClasses.receive(context.player(), packet.classes(), packet.mode())));
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics")
    public static class ClassEvents {
        @SubscribeEvent
        public static void onServerStarting(ServerStartingEvent event) {
            PlayerClasses.reconcile(event.getServer());
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            PlayerClasses.clear();
        }

        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                PlayerClasses.sync();
                player.refreshDimensions();
            }
        }

        @SubscribeEvent
        public static void registerCommands(RegisterCommandsEvent event) {
            LiteralArgumentBuilder<CommandSourceStack> join = Commands.literal("join");
            LiteralArgumentBuilder<CommandSourceStack> set = Commands.literal("set");
            var target = Commands.argument("player", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                            ctx.getSource().getOnlinePlayerNames(), builder));

            for (TF2Class c : TF2Class.values()) {
                join.then(Commands.literal(c.key).executes(ctx -> pick(ctx.getSource(), c)));
                target.then(Commands.literal(c.key).executes(ctx ->
                        apply(ctx.getSource(), StringArgumentType.getString(ctx, "player"), c)));
            }

            event.getDispatcher().register(Commands.literal("tf2class")
                    .then(join)
                    .then(Commands.literal("leave").executes(ctx -> pick(ctx.getSource(), null)))
                    .then(set.requires(source -> source.hasPermission(2)).then(target))
                    .then(Commands.literal("remove").requires(source -> source.hasPermission(2))
                            .then(Commands.argument("player", StringArgumentType.word()).executes(ctx ->
                                    apply(ctx.getSource(), StringArgumentType.getString(ctx, "player"), null))))
                    .then(Commands.literal("list").executes(ctx -> list(ctx.getSource()))));

            LiteralArgumentBuilder<CommandSourceStack> preset = Commands.literal("movementpreset")
                    .executes(ctx -> current(ctx.getSource()));
            for (MovementMode mode : MovementMode.values()) {
                preset.then(Commands.literal(mode.key).requires(source -> source.hasPermission(2)).executes(ctx -> preset(ctx.getSource(), mode)));
            }
            event.getDispatcher().register(preset);
        }

        private static int current(CommandSourceStack source) {
            String key = Config.MOVEMENT_MODE.get().key;
            source.sendSuccess(() -> Component.literal("The current movement preset is " + key), false);
            return 1;
        }

        private static int preset(CommandSourceStack source, MovementMode mode) {
            Config.MOVEMENT_MODE.set(mode);
            Config.SPEC.save();
            PlayerClasses.reconcile(source.getServer());
            source.sendSuccess(() -> Component.literal("Everyone now uses the " + mode.key + " preset"), true);
            return 1;
        }

        private static int pick(CommandSourceStack source, TF2Class tfClass)
                throws com.mojang.brigadier.exceptions.CommandSyntaxException {
            ServerPlayer player = source.getPlayerOrException();
            if (!Config.PLAYERS_CAN_PICK_CLASS.get() && !source.hasPermission(2)) {
                source.sendFailure(Component.literal("Only operators can change classes on this server"));
                return 0;
            }
            return apply(source, player.getGameProfile().getName(), tfClass);
        }

        private static int apply(CommandSourceStack source, String name, TF2Class tfClass) {
            PlayerClasses.assign(source.getServer(), name, tfClass);
            MovementMode mode = Config.MOVEMENT_MODE.get();
            String note = mode == MovementMode.TEAM_FORTRESS
                    ? "" : " (takes effect with the teamFortress preset)";
            source.sendSuccess(() -> Component.literal(
                    name + (tfClass == null ? " has no class now" : " is now " + tfClass.key) + note), true);
            return 1;
        }

        private static int list(CommandSourceStack source) {
            for (TF2Class c : TF2Class.values()) {
                String names = String.join(", ", Config.CLASS_PLAYERS.get(c).get());
                source.sendSuccess(() -> Component.literal(c.key + ": " + (names.isEmpty() ? "-" : names)), false);
            }
            return 1;
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
    public static class ClassConfigReload {
        @SubscribeEvent
        public static void onReload(ModConfigEvent.Reloading event) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null && event.getConfig().getSpec() == Config.SPEC) {
                server.execute(() -> PlayerClasses.reconcile(server));
            }
        }
    }

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
    public static class ClassSpeedClient {
        private static final float VANILLA_SNEAK = 0.3F;

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Pre event) {
            if (event.getEntity() instanceof LocalPlayer player && Config.SPEC.isLoaded()) {
                ModeServer.applySpeed(player, !SlideClient.isEnabled());
            }
        }

        @SubscribeEvent
        public static void onInput(MovementInputUpdateEvent event) {
            if (!(event.getEntity() instanceof LocalPlayer player) || !Config.SPEC.isLoaded()
                    || Config.mode() != MovementMode.TEAM_FORTRESS || !SlideClient.isEnabled()
                    || player.isInWater() || player.getAbilities().flying) {
                return;
            }

            Input input = event.getInput();

            if (player.isMovingSlowly()) {
                float crouch = (float) Config.CROUCHED_FRACTION.get() / VANILLA_SNEAK;
                input.forwardImpulse *= crouch;
                input.leftImpulse *= crouch;
            }

            if (input.forwardImpulse < 0) {
                float length = (float) Math.hypot(input.forwardImpulse, input.leftImpulse);
                float scale = (float) Config.BACKWARD_FRACTION.get() / Math.max(1.0F, length);
                input.forwardImpulse *= scale;
                input.leftImpulse *= scale;
            }
        }
    }
}
