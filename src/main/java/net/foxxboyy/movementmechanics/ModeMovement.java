package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client side of the moves that only some modes have: prone, vault/climb and parachute. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class ModeMovement {

    private static boolean prone = false;
    private static boolean parachute = false;
    private static int parachuteTicks = 0;
    private static int mantleTicks = 0;
    private static double mantleTarget = 0;
    private static Vec3 mantleDirection = Vec3.ZERO;
    private static Boolean lastSentProne = null;
    private static boolean lastSentEnabled = true;
    private static boolean previousCrouch = false;
    private static boolean previousJump = false;
    private static boolean previousSprint = false;
    private static boolean swallowJump = false; // jump was used to stand up

    // Realistic mode: hands on the top of a low wall, over it, then into a slide
    private static final double VAULT_MIN = 1.1;
    private static final double VAULT_MAX = 1.6;
    private static final double VAULT_PUSH = 0.3;   // blocks a tick going over
    private static final double VAULT_SLIDE = 0.4;  // speed the slide starts at
    private static int riseTicks = 0;
    private static int pushTicks = 0;
    private static int slideWindow = 0;             // time left to land and start sliding
    private static int releaseTicks = 0;            // how long the hands keep pushing into the slide
    private static double riseTarget = 0;
    private static double groundY = 0;
    private static double faceDistance = 0;
    private static Vec3 vaultStart = Vec3.ZERO;
    private static Vec3 vaultDirection = Vec3.ZERO;

    static boolean isVaulting() {
        return riseTicks > 0 || pushTicks > 0;
    }

    /** The speed to start sliding at, once landed after a vault. Null the rest of the time. */
    static Vec3 takeVaultSlide(boolean onGround) {
        if (slideWindow <= 0 || isVaulting()) {
            return null;
        }
        slideWindow--;
        if (!onGround) {
            return null;
        }
        slideWindow = 0;
        return vaultDirection.scale(Math.min(VAULT_SLIDE, Config.maxSpeed()));
    }

    private static boolean vault(LocalPlayer player, Minecraft mc, boolean jumpDown) {
        if (riseTicks > 0) {
            riseTicks--;
            player.fallDistance = 0;
            double left = riseTarget - player.getY();
            if (left <= 0) {
                riseTicks = 0;
                pushTicks = 10;
                player.setDeltaMovement(vaultDirection.x * VAULT_PUSH, 0, vaultDirection.z * VAULT_PUSH);
            } else if (riseTicks == 0) {
                sendVault(player, false, Vec3.ZERO); // something got in the way
            } else {
                player.setDeltaMovement(0, Math.min(0.25, left + 0.02), 0);
            }
            return true;
        }
        if (pushTicks > 0) {
            pushTicks--;
            player.fallDistance = 0;
            double gone = player.position().subtract(vaultStart).dot(vaultDirection);
            if (pushTicks == 0 || gone >= faceDistance + 0.6 || player.horizontalCollision) {
                pushTicks = 0;
                slideWindow = 30;
                releaseTicks = 6;
            }
            player.setDeltaMovement(vaultDirection.x * VAULT_PUSH, 0, vaultDirection.z * VAULT_PUSH);
            return true;
        }

        if (player.onGround()) {
            groundY = player.getY();
        }
        if (!Config.MANTLE_ENABLED.get() || prone || !jumpDown || !mc.options.keyUp.isDown()
                || !player.horizontalCollision) {
            return false;
        }

        double yaw = Math.toRadians(player.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        AABB box = player.getBoundingBox();
        AABB ahead = box.move(forward.x * 0.4, 0, forward.z * 0.4);
        if (SableCompat.noCollision(player, ahead)) {
            return false;
        }

        // The lowest lift that clears the wall, narrowed down to find its real top
        double blocked = 0.0;
        double clear = -1.0;
        for (double up = 0.0625; up <= VAULT_MAX + 0.0625; up += 0.0625) {
            if (SableCompat.noCollision(player, ahead.move(0, up, 0))) {
                clear = up;
                break;
            }
            blocked = up;
        }
        if (clear < 0) {
            return false;
        }
        for (int i = 0; i < 8; i++) {
            double middle = (blocked + clear) / 2.0;
            if (SableCompat.noCollision(player, ahead.move(0, middle, 0))) {
                clear = middle;
            } else {
                blocked = middle;
            }
        }
        double top = player.getY() + clear;
        double height = top - groundY; // from where you took off, so jumping doesn't add reach
        if (height < VAULT_MIN - 0.01 || height > VAULT_MAX + 0.01
                || !SableCompat.noCollision(player, box.move(0, clear + 0.05, 0))) {
            return false;
        }

        faceDistance = 0.35;
        for (double d = 0.2; d <= 0.8; d += 0.025) {
            Vec3 probe = new Vec3(player.getX() + forward.x * d, top - 0.03, player.getZ() + forward.z * d);
            if (!SableCompat.noCollision(player, AABB.ofSize(probe, 0.02, 0.02, 0.02))) {
                faceDistance = d;
                break;
            }
        }
        vaultStart = player.position();
        vaultDirection = forward;
        riseTarget = top + 0.05;
        riseTicks = 20;
        slideWindow = 0;
        releaseTicks = 0;
        swallowJump = true; // or the held key jumps straight out of the slide
        sendVault(player, true, new Vec3(player.getX() + forward.x * faceDistance, top,
                player.getZ() + forward.z * faceDistance));
        return true;
    }

    private static void sendVault(LocalPlayer player, boolean active, Vec3 edge) {
        VaultPacket packet = new VaultPacket(player.getId(), active, edge.x, edge.y, edge.z, player.getYRot());
        VaultPacket.setClient(player, packet);
        PacketDistributor.sendToServer(packet);
    }

    static boolean isProne() {
        return prone;
    }

    /** Cases where crawling ends whether or not there is room. */
    private static boolean mustRise(LocalPlayer player) {
        return !player.isAlive() || player.isPassenger() || player.getAbilities().flying;
    }

    /** Whether a crouching player would fit here. Standing needs more, but then the game crouches you. */
    private static boolean roomToRise(LocalPlayer player) {
        AABB box = player.getDimensions(Pose.CROUCHING).makeBoundingBox(player.position()).deflate(1.0E-7);
        return SableCompat.noCollision(player, box);
    }

    static void sendFallReset() {
        PacketDistributor.sendToServer(new MoveStatePacket(prone, SlideClient.isEnabled(), true));
    }

    static void reset() {
        prone = false;
        parachute = false;
        mantleTicks = 0;
        riseTicks = 0;
        pushTicks = 0;
        slideWindow = 0;
        releaseTicks = 0;
        swallowJump = false;
    }

    /** Vaulting and climbing. Returns true while it is moving the player. */
    static boolean mantle(LocalPlayer player, Minecraft mc, boolean jumpDown) {
        if (Config.mode() == MovementMode.REALISTIC) {
            return vault(player, mc, jumpDown);
        }
        if (mantleTicks > 0) {
            mantleTicks--;
            double left = mantleTarget - player.getY();
            player.fallDistance = 0;
            if (left <= 0 || mantleTicks == 0) {
                mantleTicks = 0;
                player.setDeltaMovement(mantleDirection.x * 0.2, 0, mantleDirection.z * 0.2);
            } else {
                player.setDeltaMovement(0, Math.min(0.25, left + 0.02), 0);
            }
            return true;
        }

        if (!Config.MANTLE_ENABLED.get() || prone || !jumpDown || !mc.options.keyUp.isDown()
                || !player.horizontalCollision) {
            return false;
        }

        double yaw = Math.toRadians(player.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        AABB box = player.getBoundingBox();
        AABB ahead = box.move(forward.x * 0.4, 0, forward.z * 0.4);

        if (SableCompat.noCollision(player, ahead)) {
            return false;
        }

        for (double up = 0.625; up <= Config.MANTLE_HEIGHT.get(); up += 0.0625) {
            double lift = up + 0.001;
            if (SableCompat.noCollision(player, box.move(0, lift, 0))
                    && SableCompat.noCollision(player, ahead.move(0, lift, 0))) {
                mantleTarget = player.getY() + lift;
                mantleDirection = forward;
                mantleTicks = 20;
                return true;
            }
        }
        return false;
    }

    static void parachute(LocalPlayer player, boolean jumpPressed, boolean airOk) {
        if (!Config.PARACHUTE_ENABLED.get() || player.onGround() || !airOk) {
            parachute = false;
            return;
        }
        if (jumpPressed && player.fallDistance >= Config.PARACHUTE_MIN_FALL.get()) {
            parachute = true;
            parachuteTicks = 0;
        }
        if (!parachute) {
            return;
        }
        Vec3 d = player.getDeltaMovement();
        player.setDeltaMovement(d.x, Math.max(d.y, -Config.PARACHUTE_FALL_SPEED.get()), d.z);
        player.fallDistance = 0;
        // The server works out fall damage itself, so it has to be told
        if (parachuteTicks++ % 5 == 0) {
            sendFallReset();
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !Config.SPEC.isLoaded()) {
            return;
        }

        // Counted from landing, so the push lasts into the start of the slide
        if (releaseTicks > 0 && (player.onGround() || SlideClient.isSliding() || slideWindow <= 0)
                && --releaseTicks == 0) {
            sendVault(player, false, Vec3.ZERO);
        }

        boolean allowed = Config.PRONE_ENABLED.get() && SlideClient.isEnabled() && player.isAlive()
                && !player.isInWater() && !player.isPassenger() && !player.getAbilities().flying;

        // Under something too low to crouch in, you stay down however you try to get up
        boolean canRise = !prone || mustRise(player) || roomToRise(player);

        while (ModeKeys.PRONE.consumeClick()) {
            if (!prone) {
                prone = allowed && player.onGround() && !SlideClient.isSliding();
            } else if (canRise) {
                prone = false;
            }
        }

        // Battlefield controls: the prone key toggles; crouch rises to a crouch,
        // jump stands up without jumping, and sprint gets up running
        boolean crouch = mc.screen == null && mc.options.keyShift.isDown();
        boolean jump = mc.screen == null && mc.options.keyJump.isDown();
        boolean sprint = mc.screen == null && mc.options.keySprint.isDown();

        if (prone && canRise) {
            if (jump && !previousJump) {
                prone = false;
                swallowJump = true;
            } else if (!allowed || (crouch && !previousCrouch) || (sprint && !previousSprint)) {
                prone = false;
            }
        }

        previousCrouch = crouch;
        previousJump = jump;
        previousSprint = sprint;

        if (prone) {
            player.setSprinting(false);
            player.setPose(Pose.SWIMMING);
        }

        boolean enabled = SlideClient.isEnabled();
        if (lastSentProne == null || lastSentProne != prone || lastSentEnabled != enabled) {
            lastSentProne = prone;
            lastSentEnabled = enabled;
            PacketDistributor.sendToServer(new MoveStatePacket(prone, enabled, false));
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        net.minecraft.world.entity.player.Player player = event.getEntity();
        if (player.level().isClientSide) {
            VaultPacket.Vault vault = VaultPacket.of(player);
            if (vault != null) {
                player.yBodyRot = vault.yaw();
            }
        }
    }

    // Lying down you can't jump, and holding crouch mustn't slow the crawl or stop it at edges
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer)) {
            return;
        }
        if (swallowJump && !Minecraft.getInstance().options.keyJump.isDown()) {
            swallowJump = false;
        }
        if (prone) {
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
            float slow = (float) Config.CRAWL_SPEED.get();
            event.getInput().forwardImpulse *= slow;
            event.getInput().leftImpulse *= slow;
        } else if (swallowJump) {
            event.getInput().jumping = false;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
        lastSentProne = null;
    }
}
