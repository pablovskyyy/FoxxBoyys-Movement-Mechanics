package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.HashMap;
import java.util.Map;

/** Rope shooting out and reeling back in, plus its sounds and particles. Purely visual, per client. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class RopeVisuals {
    private static final float FIRE_SECONDS = 0.12F;
    private static final float RETRACT_SECONDS = 0.10F;
    private static final int HIT_PARTICLES = 8;

    /** Where the rope is headed, and how far along the way its tip is (0 to 1). */
    public record Rope(Vec3 end, double extent) {
    }

    private static final class State {
        boolean hooked;
        boolean connected;
        long changedAt;
        float extent;
        float releasedExtent;
        Vec3 end;
    }

    private static final Map<Integer, State> STATES = new HashMap<>();
    private static ClientLevel lastLevel;

    static Rope update(Player player, float partial) {
        Vec3 end = GrappleClient.ropeEnd(player, partial);
        State state = STATES.get(player.getId());
        if (state == null) {
            if (end == null) {
                return null;
            }
            state = new State();
            STATES.put(player.getId(), state);
        }
        long now = System.currentTimeMillis();

        if (end != null) {
            // A big jump of the anchor means the hook was fired again
            if (!state.hooked || state.end.distanceToSqr(end) > 16.0) {
                state.hooked = true;
                state.connected = false;
                state.changedAt = now;
                play(player.position().add(0, 1.3, 0), SoundEvents.CROSSBOW_SHOOT, 0.7F, 1.5F);
            }
            state.end = end;
            state.extent = Math.min(1.0F, (now - state.changedAt) / (FIRE_SECONDS * 1000.0F));
            if (state.extent >= 1.0F && !state.connected) {
                state.connected = true;
                play(end, SoundEvents.CHAIN_PLACE, 1.0F, 1.2F);
                spawnHitParticles(player, end);
            }
        } else {
            if (state.hooked) {
                state.hooked = false;
                state.changedAt = now;
                state.releasedExtent = state.extent;
                play(player.position().add(0, 1.3, 0), SoundEvents.CHAIN_BREAK, 0.8F, 1.4F);
            }
            state.extent = state.releasedExtent - (now - state.changedAt) / (RETRACT_SECONDS * 1000.0F);
            if (state.extent <= 0.0F) {
                STATES.remove(player.getId());
                return null;
            }
        }
        return new Rope(state.end, state.extent);
    }

    /** Bits of the hooked block flying off. Nothing happens if the rope is on a mob or player. */
    private static void spawnHitParticles(Player player, Vec3 end) {
        ClientLevel level = Minecraft.getInstance().level;
        Vec3 eye = player.getEyePosition();
        Vec3 past = end.add(end.subtract(eye).normalize().scale(0.1));
        BlockHitResult hit = level.clip(new ClipContext(
                eye, past, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockState block = level.getBlockState(hit.getBlockPos());
        BlockParticleOption particle = new BlockParticleOption(ParticleTypes.BLOCK, block);
        Vec3 surface = SableCompat.toWorld(level, hit.getLocation());
        // Start just outside the face so the particles aren't stuck inside the block
        Vec3 at = surface.add(eye.subtract(surface).normalize().scale(0.1));

        for (int i = 0; i < HIT_PARTICLES; i++) {
            level.addParticle(particle,
                    at.x + (level.random.nextDouble() - 0.5) * 0.25,
                    at.y + (level.random.nextDouble() - 0.5) * 0.25,
                    at.z + (level.random.nextDouble() - 0.5) * 0.25,
                    0.0, 0.0, 0.0);
        }
    }

    private static void play(Vec3 at, SoundEvent sound, float volume, float pitch) {
        Minecraft.getInstance().level.playLocalSound(
                at.x, at.y, at.z, sound, SoundSource.PLAYERS, volume, pitch, false);
    }

    /** Also runs without rendering, so sounds never depend on the rope being drawn. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != lastLevel) {
            lastLevel = level;
            STATES.clear();
        }
        if (level != null) {
            for (Player player : level.players()) {
                update(player, 1.0F);
            }
        }
    }
}