package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Sent when a pickaxe climb starts (worn = false) and for each block climbed (worn = true). */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD)
public record ClimbPacket(boolean worn) implements CustomPacketPayload {
    public static final Type<ClimbPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "pick_climb"));

    public static final StreamCodec<ByteBuf, ClimbPacket> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, ClimbPacket::worn, ClimbPacket::new);

    /** Iron or better: whatever can mine diamond ore. */
    private static boolean goodPick(ItemStack stack) {
        return stack.is(ItemTags.PICKAXES) && stack.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState());
    }

    /** Needs the setting on and a good enough pickaxe in each hand. */
    static boolean canClimb(Player player) {
        return Config.PICK_CLIMB_ENABLED.get() && goodPick(player.getMainHandItem())
                && goodPick(player.getOffhandItem());
    }

    static void send(boolean worn) {
        PacketDistributor.sendToServer(new ClimbPacket(worn));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, (packet, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            try (PlayerClasses.Scope scope = PlayerClasses.of(player)) {
                if (!canClimb(player)) {
                    return;
                }
                player.resetFallDistance();
                if (packet.worn()) {
                    player.getMainHandItem().hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                    player.getOffhandItem().hurtAndBreak(1, player, EquipmentSlot.OFFHAND);
                }
            }
        }));
    }
}
