package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.DirectionalPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** A change made in the movement settings menu: asked for by a client, then told to everyone. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public record SettingsPacket(int action, int mode, int feature, boolean on) implements CustomPacketPayload {
    static final int PRESET = 0;
    static final int FEATURE = 1;
    static final int RESET = 2;

    record Feature(String label, Config.BoolSetting setting) {}

    static final List<Feature> FEATURES = List.of(
            new Feature("Sliding", Config.SLIDE_ENABLED),
            new Feature("Slide boost", Config.SLIDE_BOOST_ENABLED),
            new Feature("Slide jump", Config.SLIDE_JUMP_ENABLED),
            new Feature("Slide tackle", Config.SLIDE_TACKLE_ENABLED),
            new Feature("Stair sliding", Config.STAIR_SLIDE_ENABLED),
            new Feature("Wall run", Config.WALLS_ENABLED),
            new Feature("Wall grab", Config.WALL_GRAB_ENABLED),
            new Feature("Wall jump", Config.WALL_JUMPS_ENABLED),
            new Feature("Pickaxe climbing", Config.PICK_CLIMB_ENABLED),
            new Feature("Vault and climb ledges", Config.MANTLE_ENABLED),
            new Feature("Step up ledges", Config.LEDGE_STEP_ENABLED),
            new Feature("Crawling", Config.PRONE_ENABLED),
            new Feature("Double jump", Config.DOUBLE_JUMP_ENABLED),
            new Feature("Parachute", Config.PARACHUTE_ENABLED),
            new Feature("Bunny hop", Config.BUNNY_HOP),
            new Feature("Air strafing", Config.STRAFE_GAIN_ENABLED),
            new Feature("Air steering", Config.AIR_STEER_ENABLED),
            new Feature("Auto sprint", Config.AUTO_SPRINT),
            new Feature("Grappling", Config.GRAPPLE_ENABLED),
            new Feature("Grapple mobs", Config.GRAPPLE_MOB_ENABLED),
            new Feature("Grapple players", Config.GRAPPLE_PLAYER_ENABLED),
            new Feature("Grapple slice", Config.GRAPPLE_SLICE_ENABLED),
            new Feature("Grapple with elytra", Config.GRAPPLE_ELYTRA_ENABLED),
            new Feature("Slow motion", Config.SLOW_MO_ENABLED),
            new Feature("Custom jump height", Config.CUSTOM_JUMP_HEIGHT_ENABLED),
            new Feature("Custom gravity", Config.CUSTOM_GRAVITY_ENABLED),
            new Feature("Faster falling", Config.FALL_ACCELERATION_ENABLED));

    public static final Type<SettingsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "settings"));

    public static final StreamCodec<ByteBuf, SettingsPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SettingsPacket::action,
            ByteBufCodecs.VAR_INT, SettingsPacket::mode,
            ByteBufCodecs.VAR_INT, SettingsPacket::feature,
            ByteBufCodecs.BOOL, SettingsPacket::on,
            SettingsPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(TYPE, STREAM_CODEC,
                new DirectionalPayloadHandler<>(SettingsPacket::handleClient, SettingsPacket::handleServer));
    }

    private boolean valid() {
        return mode >= 0 && mode < MovementMode.values().length
                && (action != FEATURE || feature >= 0 && feature < FEATURES.size());
    }

    /** Changes the values in memory. In Team Fortress the classes have their own, so they change too. */
    private void apply() {
        for (int i = 0; i < FEATURES.size(); i++) {
            if (action == RESET || action == FEATURE && i == feature) {
                for (var value : Config.profiles(FEATURES.get(i).setting(), MovementMode.values()[mode])) {
                    value.set(action == RESET ? value.getDefault() : on);
                }
            }
        }
    }

    private static void handleServer(SettingsPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !packet.valid()
                    || !(player.hasPermissions(2) || player.server.isSingleplayerOwner(player.getGameProfile()))) {
                return;
            }
            if (packet.action == PRESET) {
                Config.MOVEMENT_MODE.set(MovementMode.values()[packet.mode]);
                Config.SPEC.save();
                PlayerClasses.reconcile(player.server);
            } else {
                packet.apply();
                Config.SPEC.save();
                PacketDistributor.sendToAllPlayers(packet);
            }
        });
    }

    private static void handleClient(SettingsPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            // The host shares the server's values, which are already changed
            if (ServerLifecycleHooks.getCurrentServer() == null && packet.valid()) {
                packet.apply();
            }
        });
    }
}
