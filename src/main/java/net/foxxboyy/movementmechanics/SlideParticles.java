package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class SlideParticles {
    private static final double MIN_SPEED = 0.1;
    private static final double AHEAD = 0.4;
    private static final int MAX_PER_TICK = 6;

    private SlideParticles() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !ClientConfig.SPEC.isLoaded()
                || !ClientConfig.SLIDE_PARTICLES_ENABLED.get()) {
            return;
        }
        for (Player player : level.players()) {
            if (SlideAnimation.isSliding(player) && player.onGround() && !player.isInWater()
                    && !player.isInvisible() && !player.isSpectator()) {
                spawn(level, player);
            }
        }
    }

    private static void spawn(ClientLevel level, Player player) {
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        double speed = Math.sqrt(dx * dx + dz * dz);
        if (speed < MIN_SPEED) {
            return;
        }

        BlockState ground = level.getBlockState(BlockPos.containing(player.getX(), player.getY() - 0.05, player.getZ()));
        if (ground.isAir() || ground.getRenderShape() == RenderShape.INVISIBLE) {
            return;
        }
        BlockParticleOption particle = new BlockParticleOption(ParticleTypes.BLOCK, ground);
        double x = player.getX() + dx / speed * AHEAD;
        double z = player.getZ() + dz / speed * AHEAD;
        int count = Math.min(MAX_PER_TICK, 1 + (int) (speed * 8.0));
        for (int i = 0; i < count; i++) {
            level.addParticle(particle,
                    x + (level.random.nextDouble() - 0.5) * 0.5,
                    player.getY() + 0.1,
                    z + (level.random.nextDouble() - 0.5) * 0.5,
                    -dx / speed, 1.0, -dz / speed);
        }
        if (Rainbow.on(player)) {
            Rainbow.dust(level, x, player.getY() + 0.2, z, count);
            for (int i = 0; i < count; i++) {
                level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                        x + (level.random.nextDouble() - 0.5) * 0.8,
                        player.getY() + level.random.nextDouble() * 0.6,
                        z + (level.random.nextDouble() - 0.5) * 0.8,
                        -dx / speed, 0.3, -dz / speed);
            }
        }
    }
}
