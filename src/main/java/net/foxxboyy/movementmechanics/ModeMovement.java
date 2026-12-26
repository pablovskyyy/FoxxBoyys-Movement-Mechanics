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
    private static boolean swallowJump = false;

    private static final double VAULT_MIN = 1.1;
    private static final double VAULT_MAX = 1.6;
    private static final double VAULT_PUSH = 0.3;
    private static final double VAULT_SLIDE = 0.4;
    private static int riseTicks = 0;
    private static int pushTicks = 0;
    private static int slideWindow = 0;
    private static int releaseTicks = 0;
    private static double riseTarget = 0;
    private static double groundY = 0;
    private static double faceDistance = 0;
    private static Vec3 vaultStart = Vec3.ZERO;
    private static Vec3 vaultDirection = Vec3.ZERO;

    static boolean isVaulting() {
        return riseTicks > 0 || pushTicks > 0;
    }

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
                sendVault(player, false, Vec3.ZERO);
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
                slideWindow = climbVault ? 0 : 30;
                releaseTicks = 6;
            }
            // A climb ends standing still on the block, with no speed left to slide on
            double push = climbVault && pushTicks == 0 ? 0.0 : VAULT_PUSH;
            player.setDeltaMovement(vaultDirection.x * push, 0, vaultDirection.z * push);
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
        double height = top - groundY;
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
        swallowJump = true;
        startVault(player, forward, top, false);
        return true;
    }

    private static boolean climbVault = false;

    private static void startVault(LocalPlayer player, Vec3 forward, double top, boolean climb) {
        climbVault = climb;
        vaultStart = player.position();
        vaultDirection = forward;
        riseTarget = top + 0.05;
        riseTicks = 20;
        slideWindow = 0;
        releaseTicks = 0;
        sendVault(player, true, new Vec3(player.getX() + forward.x * faceDistance, top,
                player.getZ() + forward.z * faceDistance));
    }

    /** How far above the feet a ledge can be for a pickaxe climb to turn into a vault. */
    private static final double CLIMB_VAULT_REACH = 1.5;

    /** Near the top of a pickaxe climb, vaults onto the block. Works in every movement mode. */
    static boolean vaultFromClimb(LocalPlayer player, Vec3 wall) {
        Vec3 forward = new Vec3(wall.x, 0, wall.z).normalize();
        AABB box = player.getBoundingBox();
        AABB ahead = box.move(forward.x * 0.4, 0, forward.z * 0.4);
        boolean found = false;
        double clear = 0.0;
        // From a little below the feet, for a ledge that is already slightly passed
        for (double up = -0.5; up <= CLIMB_VAULT_REACH; up += 0.0625) {
            if (!SableCompat.noCollision(player, ahead.move(0, up, 0))) {
                found = true;
            } else if (found) {
                clear = up;
                break;
            } else {
                return false;
            }
            clear = Double.NaN;
        }
        if (Double.isNaN(clear) || !SableCompat.noCollision(player, box.move(0, Math.max(0.0, clear) + 0.05, 0))) {
            return false;
        }
        double top = player.getY() + clear;
        faceDistance = 0.35;
        for (double d = 0.2; d <= 0.8; d += 0.025) {
            Vec3 probe = new Vec3(player.getX() + forward.x * d, top - 0.07, player.getZ() + forward.z * d);
            if (!SableCompat.noCollision(player, AABB.ofSize(probe, 0.02, 0.02, 0.02))) {
                faceDistance = d;
                break;
            }
        }
        startVault(player, forward, top, true);
        return true;
    }

    private static void sendVault(LocalPlayer player, boolean active, Vec3 edge) {
        int state = !active ? MovementPackets.VaultPacket.OVER
                : climbVault ? MovementPackets.VaultPacket.CLIMB : MovementPackets.VaultPacket.VAULT;
        MovementPackets.VaultPacket packet = new MovementPackets.VaultPacket(player.getId(), state, edge.x, edge.y, edge.z, player.getYRot());
        MovementPackets.VaultPacket.setClient(player, packet);
        PacketDistributor.sendToServer(packet);
    }

    static boolean isProne() {
        return prone;
    }

    private static boolean mustRise(LocalPlayer player) {
        return !player.isAlive() || player.isPassenger() || player.getAbilities().flying;
    }

    private static boolean roomToRise(LocalPlayer player) {
        AABB box = player.getDimensions(Pose.CROUCHING).makeBoundingBox(player.position()).deflate(1.0E-7);
        return SableCompat.noCollision(player, box);
    }

    static void sendFallReset() {
        PacketDistributor.sendToServer(new MovementPackets.MoveStatePacket(prone, SlideClient.isEnabled(), true));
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

    static boolean mantle(LocalPlayer player, Minecraft mc, boolean jumpDown) {
        if (Config.mode().vaults() || isVaulting()) {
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

        if (releaseTicks > 0 && (player.onGround() || SlideClient.isSliding() || slideWindow <= 0)
                && --releaseTicks == 0) {
            sendVault(player, false, Vec3.ZERO);
        }

        boolean allowed = Config.PRONE_ENABLED.get() && SlideClient.isEnabled() && player.isAlive()
                && !player.isInWater() && !player.isPassenger() && !player.getAbilities().flying;

        boolean canRise = !prone || mustRise(player) || roomToRise(player);

        while (Keys.PRONE.consumeClick()) {
            if (!prone) {
                prone = allowed && player.onGround() && !SlideClient.isSliding();
            } else if (canRise) {
                prone = false;
            }
        }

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
            PacketDistributor.sendToServer(new MovementPackets.MoveStatePacket(prone, enabled, false));
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        net.minecraft.world.entity.player.Player player = event.getEntity();
        if (player.level().isClientSide) {
            MovementPackets.VaultPacket.Vault vault = MovementPackets.VaultPacket.of(player);
            if (vault != null) {
                player.yBodyRot = vault.yaw();
            }
        }
    }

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
