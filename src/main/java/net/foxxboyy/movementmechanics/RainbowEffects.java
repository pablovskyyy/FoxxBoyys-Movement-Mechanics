package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Syncs the setting, sparkles moving players and swaps particles for rainbow ones. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class RainbowEffects {
    private static final double REACH = 1.5;
    private static boolean sent;
    private static boolean spawning;

    private RainbowEffects() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        if (Rainbow.on() != sent) {
            sent = Rainbow.on();
            PacketDistributor.sendToServer(new RainbowPacket(mc.player.getId(), sent));
        }
        if (mc.isPaused()) {
            return;
        }
        for (Player player : level.players()) {
            double dx = player.getX() - player.xo;
            double dy = player.getY() - player.yo;
            double dz = player.getZ() - player.zo;
            if (dx * dx + dy * dy + dz * dz > 0.005 && visible(player)) {
                // Chances per tick: about 5 sparkles and 3 rainbow particles a second
                if (level.random.nextFloat() < 0.25F) {
                    around(level, player, ParticleTypes.WAX_ON);
                }
                if (level.random.nextFloat() < 0.15F) {
                    around(level, player, ParticleTypes.FIREWORK);
                }
            }
        }
    }

    private static void around(ClientLevel level, Player player, SimpleParticleType type) {
        spawn(type,
                player.getX() + (level.random.nextDouble() - 0.5) * 1.2,
                player.getY() + level.random.nextDouble() * player.getBbHeight(),
                player.getZ() + (level.random.nextDouble() - 0.5) * 1.2);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        sent = false;
        RainbowPacket.CLIENT.clear();
    }

    static boolean visible(Player player) {
        return Rainbow.on(player) && !player.isInvisible() && !player.isSpectator();
    }

    private static void spawn(SimpleParticleType type, double x, double y, double z) {
        boolean before = spawning;
        spawning = true;
        Particle particle = Minecraft.getInstance().particleEngine.createParticle(type, x, y, z, 0, 0, 0);
        if (particle != null) {
            // Sparkles stay white, everything else is rainbow
            int rgb = type == ParticleTypes.WAX_ON ? 0xFFFFFF : Rainbow.hue((float) Math.random() * 0.5F);
            particle.setColor((rgb >> 16 & 0xFF) / 255.0F, (rgb >> 8 & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F);
        }
        spawning = before;
    }

    /** Called for every new particle. True if a rainbow one took its place. */
    public static boolean replace(Particle particle) {
        ClientLevel level = Minecraft.getInstance().level;
        if (spawning || level == null) {
            return false;
        }
        var at = particle.getBoundingBox().getCenter();
        for (Player player : level.players()) {
            if (visible(player) && player.getBoundingBox().inflate(REACH).contains(at)) {
                spawn(ParticleTypes.FIREWORK, at.x, at.y, at.z);
                return true;
            }
        }
        return false;
    }
}
