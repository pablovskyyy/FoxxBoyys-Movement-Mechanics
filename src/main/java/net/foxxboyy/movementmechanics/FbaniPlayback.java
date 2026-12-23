package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/** Puts chosen .fbani animations over the built-in ones. Client only, render thread only. */
public final class FbaniPlayback {

    private static final float DEG = (float) (Math.PI / 180.0);

    /** When each action started, and when it was last seen, in ticks of the player's age. */
    private static final class Clock {
        final float[] start = new float[FbaniAction.ALL.length];
        final float[] seen = new float[FbaniAction.ALL.length];

        Clock() {
            java.util.Arrays.fill(seen, -1000.0F);
        }
    }

    // Shared by the body and armour models, so they stay in step
    private static final Map<Player, Clock> CLOCKS = new WeakHashMap<>();

    // Reused every frame, so playing allocates nothing
    private static final float[] POSE = new float[FbaniAnimation.POSE_SIZE];
    private static final float[] REST = new float[FbaniAnimation.POSE_SIZE];
    private static final Quaternionf FROM = new Quaternionf();
    private static final Quaternionf TO = new Quaternionf();
    private static final Vector3f EULER = new Vector3f();

    /** Vanilla walking and sprinting, in blocks a tick. An animation made at 100% plays 1:1 here. */
    public static final float WALK_SPEED = 4.317F / 20.0F;
    public static final float RUN_SPEED = 5.612F / 20.0F;
    private static final float MAX_RATE = 4.0F; // so a teleport can't make the legs blur

    /** Age last seen, then how far through walking and running, in ticks at 100% speed. */
    private static final Map<Player, double[]> GROUND = new WeakHashMap<>();

    private static final float MAX_SWAY = 2.0F;          // in sprinting speeds
    /** Age last seen, then the smoothed speed forward and to the right, in sprinting speeds. */
    private static final Map<Player, float[]> SWAY = new WeakHashMap<>();

    private FbaniPlayback() {}

    /** Smoothed, so limbs swing into place instead of snapping when the direction changes. */
    private static float[] movement(Player player, float age) {
        float[] m = SWAY.computeIfAbsent(player, p -> new float[]{age, 0.0F, 0.0F});
        float passed = age - m[0];
        if (passed <= 0.0F) {
            return m; // the armour model, in the same frame
        }
        m[0] = age;
        double x = player.getX() - player.xo;
        double z = player.getZ() - player.zo;
        double yaw = player.yBodyRot * DEG;
        double forward = (z * Math.cos(yaw) - x * Math.sin(yaw)) / RUN_SPEED;
        double right = (-x * Math.cos(yaw) - z * Math.sin(yaw)) / RUN_SPEED;
        float blend = 1.0F - (float) Math.pow(0.7, Math.min(passed, 20.0F));
        m[1] += (Math.max(-MAX_SWAY, Math.min(MAX_SWAY, (float) forward)) - m[1]) * blend;
        m[2] += (Math.max(-MAX_SWAY, Math.min(MAX_SWAY, (float) right)) - m[2]) * blend;
        return m;
    }


    /**
     * Animation time that advances with the ground covered: twice as fast at twice the speed,
     * still when standing. Added up frame by frame, so a change of speed never makes it jump.
     */
    public static double groundTicks(Player player, float age, boolean running) {
        double[] ground = GROUND.computeIfAbsent(player, p -> new double[]{age, 0.0, 0.0});
        double passed = age - ground[0];
        ground[0] = age;
        if (passed > 0.0 && passed < 5.0) {
            double x = player.getX() - player.xo;
            double z = player.getZ() - player.zo;
            double speed = Math.sqrt(x * x + z * z); // blocks in the last tick
            ground[1] += passed * Math.min(MAX_RATE, speed / WALK_SPEED);
            ground[2] += passed * Math.min(MAX_RATE, speed / RUN_SPEED);
        }
        return ground[running ? 2 : 1];
    }

    /** Whether this player has picked their own animation for the action. */
    public static boolean hasChosen(Player player, FbaniAction action) {
        FbaniAnimation[] chosen = player == Minecraft.getInstance().player
                ? FbaniChoices.own() : FbaniPacket.remote(player.getUUID());
        return chosen != null && chosen[action.ordinal()] != null;
    }

    /** Whether the game should lean and lower the body for this player's chosen slide. */
    static boolean leansSlide(Player player) {
        FbaniAnimation[] chosen = player == Minecraft.getInstance().player
                ? FbaniChoices.own() : FbaniPacket.remote(player.getUUID());
        FbaniAnimation slide = chosen == null ? null : chosen[FbaniAction.SLIDE.ordinal()];
        return slide != null && !slide.ownLean;
    }

    /** Parts are in FbaniAnimation.PARTS order. Returns true if anything was changed. */
    public static boolean apply(Player player, ModelPart[] parts, float limbSwing, float limbSwingAmount,
                                float age, float headYaw, float headPitch) {
        FbaniAnimation[] chosen = player == Minecraft.getInstance().player
                ? FbaniChoices.own() : FbaniPacket.remote(player.getUUID());
        CoverPacket cover = CoverPacket.of(player);
        FbaniTool.reset(player);
        // Short walls have animations of their own even when nothing is picked
        boolean shortWall = cover != null && !cover.peeking() && cover.kind() == CoverPacket.LOW;
        FbaniAnimation held = HeldAnimations.find(player, chosen);
        if (chosen == null && !shortWall && held == null) {
            return false;
        }
        boolean flopping = SlideAnimation.isFlopping(player);
        // Read once: each animation placed below changes the head again
        float coverYaw = parts[0].yRot;
        boolean hooked = GrappleClient.ropeEnd(player, 1.0F) != null;
        boolean katana = SlideAnimation.holdingKatana(player);
        boolean armsBusy = player.isUsingItem() || player.swinging || katana;
        float free = -1.0F;
        boolean changed = false;

        for (int i = 0; i < FbaniAction.ALL.length; i++) {
            FbaniAction action = FbaniAction.ALL[i];
            if (action.isHold()) {
                continue; // applied on top, after this loop
            }
            FbaniAnimation animation = animation(chosen, action);
            if (animation == null) {
                continue;
            }
            if (flopping != (action == FbaniAction.DEATH)) {
                continue;
            }
            boolean attack = action == FbaniAction.AXE || action == FbaniAction.SLASH;
            boolean coverAction = action == FbaniAction.COVER_LOW_IDLE || action == FbaniAction.COVER_LOW_WALK
                    || action == FbaniAction.COVER_TALL_IDLE || action == FbaniAction.COVER_TALL_WALK;
            if (cover != null && !coverAction && !flopping) {
                continue;
            }
            if (free < 0.0F) {
                free = free(player, hooked);
            }

            float weight = weight(action, player, cover, free, limbSwingAmount, age);
            // With no walk to blend in, the idle fades out so the built-in shuffle shows
            if (action == FbaniAction.COVER_TALL_IDLE && animation(chosen, FbaniAction.COVER_TALL_WALK) == null) {
                weight *= 1.0F - coverMoving(limbSwingAmount);
            }
            if (weight <= 0.001F) {
                continue;
            }
            weight = Math.min(1.0F, weight);

            animation.sample(time(action, animation, player, limbSwing, age), POSE);
            for (int p = 0; p < parts.length; p++) {
                boolean arm = p == 2 || p == 3;
                // Arms stay free for bows, items and the rope, unless this is the attack itself
                // An eating animation is there to move the arms, so it gets them
                boolean keepAim = arm && !attack && action != FbaniAction.EAT && !flopping && (armsBusy
                        || hooked && p == (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 2 : 3));
                float lookX = 0.0F;
                float lookY = 0.0F;
                if (p == 0 && !flopping) {
                    // Keep looking around on top of the animation. In cover the head is already limited
                    lookX = headPitch * DEG;
                    lookY = cover != null ? coverYaw : headYaw * DEG;
                }
                FbaniRig.place(parts[p], p, POSE, lookX, lookY);
                float[] m = movement(player, age);
                FbaniRig.sway(p, POSE, animation.sway, m[1], m[2]);
                blend(parts[p], weight, !keepAim); // a busy arm still has to stay on the body
            }
            // A busy arm swings the item the normal way
            boolean toolBusy = !attack && action != FbaniAction.EAT && !flopping && (armsBusy || hooked);
            if (toolBusy) {
                FbaniTool.blend(player, REST, weight);
            } else {
                FbaniTool.blend(player, POSE, weight);
            }
            changed = true;
        }
        if (held != null && cover == null && !flopping) {
            changed |= applyHeld(player, held, parts, age, headYaw, headPitch, hooked);
        }
        return changed;
    }

    private static final float[] SWAY_AMOUNTS = new float[FbaniAnimation.PARTS.length];

    /** Moves only the parts the animation has a use for, over whatever they were already doing. */
    private static boolean applyHeld(Player player, FbaniAnimation animation, ModelPart[] parts,
                                     float age, float headYaw, float headPitch, boolean hooked) {
        float weight = holdWeight(player);
        int moved = animation.movedParts();
        if (weight <= 0.001F || moved == 0) {
            return false;
        }
        int length = animation.lastTick();
        animation.sample(length == 0 ? 0.0F : age * animation.speed % length, POSE);
        System.arraycopy(animation.sway, 0, SWAY_AMOUNTS, 0, SWAY_AMOUNTS.length);
        boolean left = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        // Before mirroring: FbaniTool mirrors it itself for the left hand
        boolean toolBusy = player.isUsingItem() || player.swinging || hooked
                || BuiltInAnimations.axeSwingTime(player, age) >= 0.0F;
        if ((moved & 1 << FbaniAnimation.TOOL) != 0 && !toolBusy) {
            FbaniTool.blend(player, POSE, weight);
        }
        if (left) {
            FbaniAnimation.mirror(POSE);
            for (int p = 0; p < parts.length; p++) {
                int other = FbaniAnimation.partner(p);
                if (other >= 0) {
                    SWAY_AMOUNTS[p] = animation.sway[other];
                }
            }
            // Swap each pair of bits: arms are 2 and 3, legs 4 and 5
            moved = (moved & 0b000011) | ((moved & 0b010100) << 1) | ((moved & 0b101000) >> 1);
        }
        // Swinging and using items need the arms, and an axe swing outlasts vanilla's
        boolean armsBusy = player.isUsingItem() || player.swinging
                || BuiltInAnimations.axeSwingTime(player, age) >= 0.0F;
        boolean bodyMoved = (moved & 0b10) != 0;
        boolean changed = false;
        for (int p = 0; p < parts.length; p++) {
            boolean arm = p == 2 || p == 3;
            if ((moved & 1 << p) == 0 || arm && (armsBusy || hooked && p == (left ? 3 : 2))) {
                continue;
            }
            ModelPart part = parts[p];
            float x = part.x;
            float y = part.y;
            float z = part.z;
            FbaniRig.place(part, p, POSE, p == 0 ? headPitch * DEG : 0.0F, p == 0 ? headYaw * DEG : 0.0F);
            float[] m = movement(player, age);
            FbaniRig.sway(p, POSE, SWAY_AMOUNTS, m[1], m[2]);
            if (!bodyMoved) {
                // Move from where the part already is, so sneaking doesn't pull the arms off
                int base = p * FbaniAnimation.CHANNELS;
                FbaniRig.POSITION.set(x - POSE[base + 3], y - POSE[base + 4], z - POSE[base + 5]);
            }
            blend(part, weight, true);
            changed = true;
        }
        return changed;
    }

    /** Held poses fade out for the moves that need the whole body. */
    private static float holdWeight(Player player) {
        if (player.isFallFlying() || player.getPose() == Pose.SWIMMING || BuiltInAnimations.isClimbing(player)
                || SlideAnimation.proneBlend(player) > 0.0F) {
            return 0.0F;
        }
        float weight = (1.0F - Math.min(1.0F, SlideAnimation.blend(player)))
                * (1.0F - SlideAnimation.wallBlend(player)) * (1.0F - SlideAnimation.flipTuck(player))
                * (1.0F - SlideAnimation.diveBlend(player)) * (1.0F - SlideAnimation.rollTuck(player))
                * (1.0F - SlideAnimation.swingBlend(player));
        return Math.max(0.0F, Math.min(1.0F, weight));
    }

    /** The player's pick, or the animation that comes with the mod, or null for the code pose. */
    private static FbaniAnimation animation(FbaniAnimation[] chosen, FbaniAction action) {
        FbaniAnimation picked = chosen == null ? null : chosen[action.ordinal()];
        return picked != null ? picked : FbaniDefaults.get(action);
    }

    private static float coverMoving(float limbSwingAmount) {
        return Math.min(1.0F, limbSwingAmount * 4.0F);
    }

    private static boolean hiding(CoverPacket cover, int kind) {
        return cover != null && !cover.peeking() && cover.kind() == kind;
    }

    /** How much of the ordinary standing and moving animations should show. */
    private static float free(Player player, boolean hooked) {
        if (hooked || player.isPassenger() || player.isFallFlying() || player.getAbilities().flying
                || player.isInWater() || BuiltInAnimations.isClimbing(player) || SlideAnimation.proneBlend(player) > 0.0F) {
            return 0.0F;
        }
        return (1.0F - Math.min(1.0F, SlideAnimation.blend(player)))
                * (1.0F - SlideAnimation.wallBlend(player)) * (1.0F - SlideAnimation.flipTuck(player))
                * (1.0F - SlideAnimation.diveBlend(player)) * (1.0F - SlideAnimation.rollTuck(player))
                * (1.0F - SlideAnimation.landBlend(player)) * (1.0F - SlideAnimation.swingBlend(player));
    }

    private static float weight(FbaniAction action, Player player, CoverPacket cover, float free,
                                float limbSwingAmount, float age) {
        float moving = player.onGround() ? Math.min(1.0F, limbSwingAmount * 1.5F) : 0.0F;
        float upright = player.isCrouching() ? 0.0F : free;
        return switch (action) {
            case IDLE -> player.onGround() ? upright * (1.0F - Math.min(1.0F, limbSwingAmount * 4.0F)) : 0.0F;
            case SNEAK -> player.isCrouching() ? free : 0.0F;
            case WALK -> player.isSprinting() ? 0.0F
                    : upright * moving * (1.0F - SlideAnimation.backBlend(player));
            case WALK_BACK -> upright * moving * SlideAnimation.backBlend(player);
            case RUN -> player.isSprinting()
                    ? upright * moving * (1.0F - SlideAnimation.backBlend(player)) : 0.0F;
            case JUMP -> free * SlideAnimation.jumpBlend(player);
            case FALL -> free * SlideAnimation.fallBlend(player);
            case SWIM -> player.isInWater() && player.getPose() == Pose.SWIMMING ? 1.0F : 0.0F;
            case CRAWL -> SlideAnimation.proneBlend(player);
            case SLIDE -> SlideAnimation.proneBlend(player) > 0.0F ? 0.0F : SlideAnimation.blend(player);
            case WALL_LEFT -> SlideAnimation.wallSide(player) < 0 ? SlideAnimation.wallBlend(player) : 0.0F;
            case WALL_RIGHT -> SlideAnimation.wallSide(player) > 0 ? SlideAnimation.wallBlend(player) : 0.0F;
            case SWING -> SlideAnimation.swingBlend(player);
            case DIVE -> SlideAnimation.diveBlend(player);
            case ROLL -> SlideAnimation.rollTuck(player);
            case FLIP -> SlideAnimation.flipTuck(player);
            case LAND -> SlideAnimation.landBlend(player);
            case CLIMB -> !hooked(player) && BuiltInAnimations.isClimbing(player) ? 1.0F : 0.0F;
            case EAT -> BuiltInAnimations.isEating(player) ? 1.0F : 0.0F;
            case COVER_LOW_IDLE -> hiding(cover, CoverPacket.LOW) ? 1.0F : 0.0F;
            case COVER_LOW_WALK -> hiding(cover, CoverPacket.LOW) ? coverMoving(limbSwingAmount) : 0.0F;
            case COVER_TALL_IDLE -> hiding(cover, CoverPacket.TALL) ? 1.0F : 0.0F;
            case COVER_TALL_WALK -> hiding(cover, CoverPacket.TALL) ? coverMoving(limbSwingAmount) : 0.0F;
            case AXE -> BuiltInAnimations.axeSwingTime(player, age) >= 0.0F ? 1.0F : 0.0F;
            case SLASH -> SlideAnimation.holdingKatana(player) ? slashWeight(attack(player, age)) : 0.0F;
            case DEATH -> SlideAnimation.flopLimp(player);
            // Held tools have their own path: applyHeld
            case HOLD_SWORD, HOLD_PICKAXE, HOLD_AXE, HOLD_SHOVEL, HOLD_HOE, HOLD_KATANA -> 0.0F;
        };
    }

    private static boolean hooked(Player player) {
        return GrappleClient.ropeEnd(player, 1.0F) != null;
    }

    private static float attack(Player player, float age) {
        return player.getAttackAnim(age - player.tickCount);
    }

    /** Quick in and out at the ends of a swing. */
    private static float slashWeight(float t) {
        return t <= 0.0F ? 0.0F : Math.min(1.0F, Math.min(t * 6.0F, (1.0F - t) * 4.0F));
    }

    private static float time(FbaniAction action, FbaniAnimation animation, Player player,
                              float limbSwing, float age) {
        int length = animation.lastTick();
        if (length == 0) {
            return 0.0F;
        }
        float speed = animation.speed;
        // Attacks are stretched to fit the swing
        if (action == FbaniAction.SLASH) {
            return attack(player, age) * length;
        }
        if (action == FbaniAction.AXE) {
            return BuiltInAnimations.axeSwingTime(player, age) / BuiltInAnimations.AXE_SWING.length() * length;
        }
        // Paced by height, so it holds still when the player does
        if (action == FbaniAction.CLIMB) {
            float climbed = BuiltInAnimations.climbSeconds(player, age) * 20.0F * speed;
            return ((climbed % length) + length) % length;
        }
        // Paced by distance, so a player lying still doesn't keep crawling
        if (action == FbaniAction.CRAWL) {
            return (limbSwing * 3.6F * speed) % length;
        }
        if (action == FbaniAction.WALK || action == FbaniAction.WALK_BACK || action == FbaniAction.RUN) {
            return (float) (groundTicks(player, age, action == FbaniAction.RUN) * speed % length);
        }
        // Paced by distance too, playing 1:1 at the speed you move along cover
        if (action == FbaniAction.COVER_LOW_WALK || action == FbaniAction.COVER_TALL_WALK) {
            double ticks = groundTicks(player, age, false) * WALK_SPEED / CoverClient.MOVE_SPEED;
            return (float) (ticks * speed % length);
        }
        if (action.loops) {
            return age * speed % length;
        }
        Clock clock = CLOCKS.computeIfAbsent(player, p -> new Clock());
        int i = action.ordinal();
        float gap = age - clock.seen[i];
        if (gap > 3.0F || gap < 0.0F) {
            clock.start[i] = age;
        }
        clock.seen[i] = age;
        return Math.min(length, (age - clock.start[i]) * speed);
    }

    /** Moves the part toward where the rig just put it. */
    private static void blend(ModelPart part, float weight, boolean turn) {
        part.x += (FbaniRig.POSITION.x - part.x) * weight;
        part.y += (FbaniRig.POSITION.y - part.y) * weight;
        part.z += (FbaniRig.POSITION.z - part.z) * weight;
        if (!turn) {
            return;
        }
        float x = FbaniRig.ANGLES.x;
        float y = FbaniRig.ANGLES.y;
        float z = FbaniRig.ANGLES.z;
        if (weight < 1.0F) {
            Angles.zyx(FROM.rotationZYX(part.zRot, part.yRot, part.xRot)
                    .slerp(TO.rotationZYX(z, y, x), weight), EULER);
            x = EULER.x;
            y = EULER.y;
            z = EULER.z;
        }
        part.xRot = x;
        part.yRot = y;
        part.zRot = z;
    }
}
