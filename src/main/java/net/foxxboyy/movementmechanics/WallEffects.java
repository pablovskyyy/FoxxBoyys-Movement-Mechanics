package net.foxxboyy.movementmechanics;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Footsteps and particles from the wall being run on or grabbed. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class WallEffects {
    private static final double STRIDE = 1.5;
    private static final double MIN_SPEED = 0.03;

    /** How far each player on a wall has moved since their last step. */
    private static final Map<Player, Double> WALKED = new HashMap<>();

    private WallEffects() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            WALKED.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        WALKED.keySet().removeIf(p -> p.level() != level || p.isRemoved());
        for (Player player : level.players()) {
            int side = SlideAnimation.currentWallSide(player);
            if (side == 0 || player.isSpectator() || player.isInvisible()) {
                WALKED.remove(player);
                continue;
            }
            tick(level, player, side);
        }
    }

    private static void tick(ClientLevel level, Player player, int side) {
        double yaw = Math.toRadians(player.getYRot());
        double reach = player.getBbWidth() / 2.0;
        Direction wall = null;
        BlockPos pos = null;
        double best = -2.0;

        // The wall is beside a runner and in front of a grabber
        for (Direction d : Direction.Plane.HORIZONTAL) {
            double look = -Math.sin(yaw) * d.getStepX() + Math.cos(yaw) * d.getStepZ();
            double beside = side * (-Math.cos(yaw) * d.getStepX() - Math.sin(yaw) * d.getStepZ());
            double score = Math.max(look, beside);
            if (score <= best) {
                continue;
            }
            for (double height : new double[]{0.2, 1.0}) {
                BlockPos at = BlockPos.containing(player.getX() + d.getStepX() * (reach + 0.15),
                        player.getY() + height, player.getZ() + d.getStepZ() * (reach + 0.15));
                BlockState state = level.getBlockState(at);
                if (!state.isAir() && !state.getCollisionShape(level, at).isEmpty()) {
                    wall = d;
                    pos = at;
                    best = score;
                    break;
                }
            }
        }
        if (wall == null) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        double dx = player.getX() - player.xo;
        double dy = player.getY() - player.yo;
        double dz = player.getZ() - player.zo;
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);

        boolean landed = !WALKED.containsKey(player);
        double walked = landed ? STRIDE : WALKED.get(player) + speed;
        if (walked >= STRIDE) {
            walked %= STRIDE;
            SoundType sound = state.getSoundType(level, pos, player);
            level.playLocalSound(player.getX(), player.getY(), player.getZ(), sound.getStepSound(),
                    SoundSource.PLAYERS, sound.getVolume() * 0.15F, sound.getPitch(), false);
        }
        WALKED.put(player, walked);

        if (!ClientConfig.SPEC.isLoaded() || !ClientConfig.SLIDE_PARTICLES_ENABLED.get()
                || state.getRenderShape() == RenderShape.INVISIBLE) {
            return;
        }
        int count = landed ? 6 : speed < MIN_SPEED ? 0 : Math.min(4, 1 + (int) (speed * 6.0));
        BlockParticleOption particle = new BlockParticleOption(ParticleTypes.BLOCK, state);
        for (int i = 0; i < count; i++) {
            double along = (level.random.nextDouble() - 0.5) * 0.4;
            level.addParticle(particle,
                    player.getX() + wall.getStepX() * reach + wall.getStepZ() * along,
                    player.getY() + 0.1 + level.random.nextDouble() * 0.3,
                    player.getZ() + wall.getStepZ() * reach + wall.getStepX() * along,
                    -wall.getStepX(), 0.5, -wall.getStepZ());
        }
        if (Rainbow.on(player) && count > 0) {
            Rainbow.dust(level, player.getX() + wall.getStepX() * reach, player.getY() + 0.3,
                    player.getZ() + wall.getStepZ() * reach, count);
        }
    }
}
