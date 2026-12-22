package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client to server: prone, whether the mechanics are on, and "forget my fall so far". */
public record MoveStatePacket(boolean prone, boolean enabled, boolean resetFall) implements CustomPacketPayload {

    public static final Type<MoveStatePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("foxxboyysmovementmechanics", "move_state"));

    public static final StreamCodec<ByteBuf, MoveStatePacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, MoveStatePacket::prone,
            ByteBufCodecs.BOOL, MoveStatePacket::enabled,
            ByteBufCodecs.BOOL, MoveStatePacket::resetFall,
            MoveStatePacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void handle(MoveStatePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ModeServer.update(player, packet);
            }
        });
    }
}
