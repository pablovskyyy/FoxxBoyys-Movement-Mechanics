package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server to client: everyone's Team Fortress 2 class, and the server's preset. */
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
