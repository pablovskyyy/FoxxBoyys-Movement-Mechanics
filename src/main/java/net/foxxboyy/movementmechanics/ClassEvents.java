package net.foxxboyy.movementmechanics;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Server side: the /tf2class command, and keeping classes up to date. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics")
public class ClassEvents {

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

        // Operators only: changes the preset for everyone
        LiteralArgumentBuilder<CommandSourceStack> preset = Commands.literal("preset")
                .requires(source -> source.hasPermission(2));
        for (MovementMode mode : MovementMode.values()) {
            preset.then(Commands.literal(mode.key).executes(ctx -> preset(ctx.getSource(), mode)));
        }
        event.getDispatcher().register(preset);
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
