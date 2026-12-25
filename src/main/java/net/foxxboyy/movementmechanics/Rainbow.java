package net.foxxboyy.movementmechanics;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** Rainbow mode for the in-game effects. */
final class Rainbow {
    private Rainbow() {}

    static boolean on() {
        return ClientConfig.SPEC.isLoaded() && ClientConfig.MENU_RAINBOW.get();
    }

    /** Whether this player is in rainbow mode, as seen from this client. */
    static boolean on(Player player) {
        return player == Minecraft.getInstance().player ? on() : RainbowPacket.CLIENT.contains(player.getId());
    }

    static int hue(float offset) {
        float hue = (Util.getMillis() % 2000) / 2000.0F + offset;
        return Mth.hsvToRgb(Mth.positiveModulo(hue, 1.0F), 0.9F, 1.0F) & 0xFFFFFF;
    }

    /** The given color, or the moving rainbow one. The offset shifts the hue. */
    static int color(int normal, float offset) {
        if (!on()) {
            return normal;
        }
        return hue(offset);
    }

    static void dust(ClientLevel level, double x, double y, double z, int count) {
        for (int i = 0; i < count; i++) {
            int rgb = hue(level.random.nextFloat() * 0.3F);
            Vector3f tint = new Vector3f((rgb >> 16 & 0xFF) / 255.0F, (rgb >> 8 & 0xFF) / 255.0F,
                    (rgb & 0xFF) / 255.0F);
            level.addParticle(new DustParticleOptions(tint, 1.0F),
                    x + (level.random.nextDouble() - 0.5) * 0.6,
                    y + level.random.nextDouble() * 0.3,
                    z + (level.random.nextDouble() - 0.5) * 0.6,
                    0.0, 0.0, 0.0);
        }
    }
}
