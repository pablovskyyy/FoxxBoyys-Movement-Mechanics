package net.foxxboyy.movementmechanics;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(
        modid = "foxxboyysmovementmechanics",
        bus = EventBusSubscriber.Bus.MOD
)
public record SlidePacket(boolean start) implements CustomPacketPayload {

    public static final Type<SlidePacket> TYPE =
            new Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            "foxxboyysmovementmechanics",
                            "slide"
                    )
            );

    public static final StreamCodec<ByteBuf, SlidePacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, SlidePacket::start,
                    SlidePacket::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record TacklePacket(int entityId, double speed) implements CustomPacketPayload {

        public static final Type<TacklePacket> TYPE =
                new Type<>(
                        ResourceLocation.fromNamespaceAndPath(
                                "foxxboyysmovementmechanics",
                                "slide_tackle"
                        )
                );

        public static final StreamCodec<FriendlyByteBuf, TacklePacket> STREAM_CODEC =
                StreamCodec.of(
                        (buf, pkt) -> {
                            buf.writeVarInt(pkt.entityId);
                            buf.writeDouble(pkt.speed);
                        },
                        buf -> new TacklePacket(buf.readVarInt(), buf.readDouble())
                );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void send(int entityId, double speed) {
            PacketDistributor.sendToServer(new TacklePacket(entityId, speed));
        }

        private static void handle(TacklePacket packet, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    SlideMechanic.handleSlideTackle(player, packet.entityId, packet.speed);
                }
            });
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");

        registrar.playToServer(
                TYPE,
                STREAM_CODEC,
                SlidePacket::handle
        );

        registrar.playToClient(
                SlideStatePacket.TYPE,
                SlideStatePacket.STREAM_CODEC,
                SlideStatePacket::handle
        );

        registrar.playToServer(
                TacklePacket.TYPE,
                TacklePacket.STREAM_CODEC,
                TacklePacket::handle
        );

        registrar.playToServer(
                MoveStatePacket.TYPE,
                MoveStatePacket.STREAM_CODEC,
                MoveStatePacket::handle
        );
    }

    private static void handle(SlidePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (packet.start()) {
                    SlideMechanic.startSlide(player);
                } else {
                    SlideMechanic.stopSlide(player);
                }
                SlideStatePacket.broadcast(player, packet.start());
            }
        });
    }

    public static void send(boolean start) {
        PacketDistributor.sendToServer(new SlidePacket(start));
    }
}