package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class CoverClient {
    private static final double ENTER_RANGE = 1.2;
    static final double MOVE_SPEED = 0.09;
    private static final double PEEK_SPEED = 0.15;
    private static final double EDGE_REACH = 0.7;
    private static final double PEEK_OUT = 0.12;
    // How close to the end of tall cover, from the middle of the player, a side peek can start
    private static final double TALL_PEEK_REACH = 0.45;
    // Cosine of how far off a direction the player can look and still count as facing it (60 degrees)
    private static final double PEEK_FACING = 0.5;

    private static int kind = MovementPackets.CoverPacket.NONE;
    private static boolean peeking = false;
    private static Direction wall = Direction.NORTH;
    private static Vec3 peekFrom = null;
    private static Vec3 peekTo = null;
    private static Vec3 entering = null;
    private static int eyes = 120;

    private static Vec3 moveWanted = Vec3.ZERO;
    private static boolean jumpWanted = false;

    static boolean active() {
        return kind != MovementPackets.CoverPacket.NONE;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || !active()) {
            return;
        }
        Input input = event.getInput();
        float yaw = player.getYRot() * (float) Math.PI / 180.0F;
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        moveWanted = forward.scale(Math.signum(input.forwardImpulse))
                .add(right.scale(-Math.signum(input.leftImpulse)));
        jumpWanted = input.jumping;

        input.forwardImpulse = 0;
        input.leftImpulse = 0;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTick(PlayerTickEvent.Post event) {
        Player ticking = event.getEntity();
        if (!ticking.level().isClientSide) {
            return;
        }
        if (ticking instanceof LocalPlayer player) {
            tickLocal(player);
        }

        MovementPackets.CoverPacket state = MovementPackets.CoverPacket.of(ticking);
        if (state != null && !state.peeking()) {
            float away = state.wallDirection().getOpposite().toYRot();

            ticking.yBodyRot = Mth.approachDegrees(ticking.yBodyRotO, away, 35.0F);
        }
    }

    private static void tickLocal(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        boolean pressed = false;
        while (Keys.COVER.consumeClick()) {
            pressed = true;
        }
        boolean allowed = player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && !player.isInWater() && !player.getAbilities().flying && !player.isFallFlying()
                && !GrappleClient.isHooked()
                && Config.SPEC.isLoaded() && Config.mode().realisticMoves();

        if (!active()) {
            if (pressed && allowed && player.onGround()) {
                enter(player);
            }
            return;
        }

        Vec3 toWall = Vec3.atLowerCornerOf(wall.getNormal());
        if (entering != null) {
            Vec3 glide = toward(player, entering);

            if (glide.lengthSqr() < 0.0064 || pressed || !allowed) {
                entering = null;
                if (pressed || !allowed) {
                    leave(player);
                }
            } else {
                player.setDeltaMovement(glide.x, player.getDeltaMovement().y, glide.z);
            }
            return;
        }
        boolean leaving = pressed || !allowed || jumpWanted || moveWanted.dot(toWall) < -0.75
                || (!peeking && type(player, player.position()) == MovementPackets.CoverPacket.NONE);
        if (leaving) {
            leave(player);
            return;
        }

        Vec3 side = Vec3.atLowerCornerOf(wall.getClockWise().getNormal());

        if (!peeking && peekFrom == null) {
            int section = section(player, side);
            if (section != MovementPackets.CoverPacket.NONE && section != kind && fits(player, section)) {
                kind = section;
                send(player);
            }
        }

        boolean wantPeek = mc.screen == null && mc.options.keyUse.isDown();
        Vec3 velocity = Vec3.ZERO;

        if (kind == MovementPackets.CoverPacket.LOW) {
            boolean canPeek = wantPeek && (peeking || facing(player, Vec3.atLowerCornerOf(wall.getNormal())));
            if (canPeek && !peeking) {
                eyes = (int) Math.round((wallTop(player) + 0.2) * 100);
            }
            double height = Math.min(1.8, eyes / 100.0 + 0.15);
            boolean up = canPeek && player.level().noCollision(player,
                    player.getBoundingBox().setMaxY(player.getY() + height).deflate(0.01, 0, 0.01));
            setPeeking(player, up);
            if (!up) {
                velocity = along(player, side);
            }
        } else if (wantPeek) {
            if (!peeking) {
                startSidePeek(player, side);
            }
            if (peeking) {
                velocity = toward(player, peekTo);
            } else {
                velocity = along(player, side);
            }
        } else if (peekFrom != null) {
            velocity = toward(player, peekFrom);
            if (velocity.lengthSqr() < 0.0004) {
                peekFrom = null;
                setPeeking(player, false);
            }
        } else {
            velocity = along(player, side);
        }

        Vec3 press = peeking ? Vec3.ZERO : toWall.scale(0.08);
        player.setDeltaMovement(velocity.x + press.x, player.getDeltaMovement().y, velocity.z + press.z);
        player.setSprinting(false);
    }

    private static Vec3 along(LocalPlayer player, Vec3 side) {
        double amount = moveWanted.dot(side);
        if (Math.abs(amount) < 0.3) {
            return Vec3.ZERO;
        }
        Vec3 step = side.scale(Math.signum(amount));

        return type(player, player.position().add(step.scale(0.3))) != MovementPackets.CoverPacket.NONE
                ? step.scale(MOVE_SPEED) : Vec3.ZERO;
    }

    private static int section(LocalPlayer player, Vec3 side) {
        int result = MovementPackets.CoverPacket.NONE;
        for (double offset : new double[]{-0.25, 0.0, 0.25}) {
            int found = type(player, player.position().add(side.scale(offset)));
            if (found == MovementPackets.CoverPacket.LOW) {
                return found;
            }
            if (found == MovementPackets.CoverPacket.TALL) {
                result = found;
            }
        }
        return result;
    }

    private static boolean fits(LocalPlayer player, int section) {
        return section == MovementPackets.CoverPacket.LOW || player.level().noCollision(player,
                player.getBoundingBox().setMaxY(player.getY() + 1.8).deflate(0.01, 0, 0.01));
    }

    private static Vec3 toward(LocalPlayer player, Vec3 target) {
        Vec3 d = new Vec3(target.x - player.getX(), 0, target.z - player.getZ());
        double length = d.length();
        return length < 1.0E-3 ? Vec3.ZERO : d.scale(Math.min(PEEK_SPEED, length) / length);
    }

    private static void startSidePeek(LocalPlayer player, Vec3 side) {
        double right = edge(player, side);
        double left = edge(player, side.scale(-1));
        boolean atWall = facing(player, Vec3.atLowerCornerOf(wall.getNormal()));
        if (right > TALL_PEEK_REACH || !atWall && !facing(player, side)) {
            right = -1;
        }
        if (left > TALL_PEEK_REACH || !atWall && !facing(player, side.scale(-1))) {
            left = -1;
        }
        if (right < 0 && left < 0) {
            return;
        }

        boolean useRight = left < 0 || (right >= 0 && player.getLookAngle().dot(side) >= 0);
        Vec3 out = side.scale((useRight ? 1 : -1) * ((useRight ? right : left) + PEEK_OUT));
        if (peekFrom == null) {
            peekFrom = player.position();
        }
        peekTo = peekFrom.add(out);
        setPeeking(player, true);
    }

    /** Whether the player looks roughly this way. Looking up or down doesn't matter. */
    private static boolean facing(LocalPlayer player, Vec3 direction) {
        return Vec3.directionFromRotation(0.0F, player.getYRot()).dot(direction) >= PEEK_FACING;
    }

    private static double edge(LocalPlayer player, Vec3 dir) {
        for (double d = 0; d <= EDGE_REACH; d += 0.05) {
            if (!solid(player, player.position().add(dir.scale(d)), 1.6)) {
                return d;
            }
        }
        return -1;
    }

    private static void enter(LocalPlayer player) {
        Direction facing = player.getDirection();
        for (Direction d : new Direction[]{facing, facing.getClockWise(), facing.getCounterClockWise()}) {
            wall = d;
            Vec3 step = Vec3.atLowerCornerOf(d.getNormal());
            for (double reach = 0; reach <= ENTER_RANGE; reach += 0.05) {
                int found = type(player, player.position().add(step.scale(reach)));
                if (found == MovementPackets.CoverPacket.NONE) {
                    continue;
                }
                Vec3 move = step.scale(reach);
                if (player.level().noCollision(player, player.getBoundingBox().move(move).deflate(0.06))) {
                    entering = player.position().add(move);
                    kind = found;
                    send(player);
                    return;
                }
                break;
            }
        }
    }

    private static double wallTop(LocalPlayer player) {
        double top = 1.6;
        while (top > 0.7 && !solid(player, player.position(), top - 0.05)) {
            top -= 0.05;
        }
        return top;
    }

    private static int type(LocalPlayer player, Vec3 at) {
        if (!solid(player, at, 0.7)) {
            return MovementPackets.CoverPacket.NONE;
        }
        return solid(player, at, 1.6) ? MovementPackets.CoverPacket.TALL : MovementPackets.CoverPacket.LOW;
    }

    private static boolean solid(LocalPlayer player, Vec3 at, double height) {
        Vec3 probe = at.add(Vec3.atLowerCornerOf(wall.getNormal()).scale(0.4)).add(0, height, 0);
        return !player.level().noCollision(player, AABB.ofSize(probe, 0.1, 0.1, 0.1));
    }

    private static void setPeeking(LocalPlayer player, boolean value) {
        if (peeking != value) {
            peeking = value;
            send(player);
        }
    }

    private static void leave(LocalPlayer player) {
        kind = MovementPackets.CoverPacket.NONE;
        peeking = false;
        peekFrom = null;
        entering = null;
        send(player);
    }

    private static void send(LocalPlayer player) {
        MovementPackets.CoverPacket state = new MovementPackets.CoverPacket(player.getId(), kind, peeking, wall.get2DDataValue(), eyes);
        MovementPackets.CoverPacket.setClient(player, state);
        PacketDistributor.sendToServer(state);
    }

    @SubscribeEvent
    public static void onUse(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (active() && event.isUseItem() && player != null
                && player.getItemInHand(event.getHand()).getItem() instanceof BlockItem) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onClone(ClientPlayerNetworkEvent.Clone event) {
        reset();
    }

    private static void reset() {
        kind = MovementPackets.CoverPacket.NONE;
        peeking = false;
        peekFrom = null;
        entering = null;
        MovementPackets.CoverPacket.clearClient();
    }
}
