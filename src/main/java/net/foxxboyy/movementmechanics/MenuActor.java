package net.foxxboyy.movementmechanics;

import java.util.Random;

/**
 * How one menu player moves, picking what to do next at random. Distances are in blocks, up is positive,
 * the floor is at 0. The blends follow SlideAnimation, so the poses come in and out as they do in game.
 */
final class MenuActor {
    enum Action { IDLE, WALK, WALK_BACK, SNEAK, RUN, SLIDE, JUMP, DIVE, GRAPPLE, WALL_RUN, WALL_JUMP, HOP }

    enum Mode { GROUND, SLIDE, AIR, WALL_RUN, GRAB, ROPE }

    /** The space to move in: its size, and the sides of the button column to jump off. */
    record Stage(float width, float height, float left, float right, float wallBottom, float wallTop,
                 java.util.List<Ledge> ledges) {}

    /** The top of a button to stand on. */
    record Ledge(float left, float right, float y) {}

    private static final float WALK = 4.317F;
    private static final float RUN = 5.612F;
    private static final float GRAVITY = 28.0F;
    private static final float ROPE_GRAVITY = 20.0F;
    private static final float EDGE = 0.6F;
    private static final float TALL = 1.9F;

    static final int JUMPED = 1, LANDED = 2, ROPED = 4, GRABBED = 8;
    /** What happened since the menu last looked, for sounds and particles. */
    int events;

    private final Random random;

    /** The button being stood on, and the one being jumped to. -1 for none. */
    private int perch = -1;
    private int hopTo = -1;

    /** A rope to a fixed spot, shown while ropeTime is above 0. */
    float ropeX;
    float ropeY;
    float ropeTime;
    /** Speed built up by moving without stopping, 1 is a normal run. */
    private float pace = 1.0F;
    private static final float TOP_PACE = 2.2F;

    /** The other menu players, to grapple onto. */
    java.util.List<MenuActor> others = java.util.List.of();
    /** Who this one's rope is on, if anyone. */
    MenuActor tied;
    private float tiedTime;

    Action action = Action.IDLE;
    Mode mode = Mode.GROUND;
    float x;
    float y;
    float vx;
    float vy;
    int facing = 1;
    boolean sprinting;
    boolean crouching;
    float anchorX;
    float anchorY;
    int wallSide = 1;

    // Blends, as in SlideAnimation
    float run;
    float back;
    float slide;
    private float slideProgress;
    float wall;
    private float wallProgress;
    float grab;
    float swing;
    private float swingProgress;
    float dive;
    float rollTime = -1.0F;
    float rollRate = 1.0F;
    float rollFrom;
    float jump;
    float fall;
    private float fallPeak;
    float landTime = -1.0F;
    private float landSeconds;
    private float landStrength;
    float pitch;
    float flipTime = -1.0F;
    private float flipFrom;
    float swayForward;
    float swayRight;

    private int phase;
    private float timer;
    private float duration;
    private float target;
    private float omega;
    private float angle;
    private float length;
    private float release;
    private int direction = 1;
    private boolean jumping;
    private boolean diving;

    MenuActor(Random random, Stage stage) {
        this.random = random;
        boolean fromLeft = random.nextBoolean();
        x = fromLeft ? -between(1.0F, 5.0F) : stage.width + between(1.0F, 5.0F);
        action = Action.RUN;
        target = between(EDGE, stage.width - EDGE);
        facing = fromLeft ? 1 : -1;
    }

    private float between(float from, float to) {
        return from + random.nextFloat() * (to - from);
    }

    /** A spot to head for on the floor, far enough to be worth it. */
    private float spot(Stage stage, float least) {
        float to = between(EDGE, stage.width - EDGE);
        if (Math.abs(to - x) < least) {
            to = x < stage.width / 2 ? Math.min(stage.width - EDGE, x + least) : Math.max(EDGE, x - least);
        }
        return to;
    }

    /** Either way at random, unless there is no room that way. */
    private int way(Stage stage, float room) {
        int way = random.nextBoolean() ? 1 : -1;
        float space = way > 0 ? stage.width - EDGE - x : x - EDGE;
        return space >= room ? way : x < stage.width / 2 ? 1 : -1;
    }

    private void choose(Stage stage) {
        Action[] all = Action.values();
        if (perch >= 0 && perch < stage.ledges.size()) {
            choosePerched(stage);
            return;
        }
        perch = -1;
        Action next;
        do {
            next = all[random.nextInt(all.length)];
        } while (next == Action.IDLE || next == Action.SNEAK || next == Action.WALK_BACK);
        start(next, stage);
    }

    /** Up to the next button, along this one, or off it. */
    private void choosePerched(Stage stage) {
        Ledge ledge = stage.ledges.get(perch);
        if (random.nextInt(4) == 0) {
            hookButton(stage);
            return;
        }
        int pick = random.nextInt(4);
        if (pick < 2 && perch + 1 < stage.ledges.size()) {
            hop(stage, perch + 1);
        } else if (pick < 3) {
            action = random.nextBoolean() ? Action.WALK : Action.RUN;
            mode = Mode.GROUND;
            target = between(ledge.left, ledge.right);
            crouching = false;
        } else {
            leap((random.nextBoolean() ? 1 : -1) * between(3.0F, 7.0F), between(6.0F, 9.0F));
            facing = vx >= 0 ? 1 : -1;
            action = Action.JUMP;
            phase = 3;
            timer = 0.0F;
        }
    }

    /** Ropes another button and zips onto it. */
    private boolean hookButton(Stage stage) {
        if (stage.ledges.isEmpty()) {
            return false;
        }
        int to = random.nextInt(stage.ledges.size());
        if (to == perch) {
            to = (to + 1) % stage.ledges.size();
        }
        hop(stage, to);
        ropeX = x + vx * duration;
        ropeY = stage.ledges.get(to).y;
        ropeTime = duration;
        events |= ROPED;
        return true;
    }

    private void hop(Stage stage, int to) {
        Ledge ledge = stage.ledges.get(to);
        float goal = Math.max(ledge.left, Math.min(ledge.right, x + between(-1.5F, 1.5F)));
        float time = Math.max(0.55F, Math.min(1.0F, Math.abs(goal - x) / 8.0F));
        facing = goal >= x ? 1 : -1;
        leap((goal - x) / time, (ledge.y - y + 0.5F * GRAVITY * time * time) / time);
        hopTo = to;
        action = Action.HOP;
        phase = 3;
        timer = 0.0F;
        duration = time;
        crouching = false;
        diving = false;
    }

    void start(Action next, Stage stage) {
        action = next;
        mode = Mode.GROUND;
        phase = 0;
        timer = 0.0F;
        sprinting = false;
        crouching = false;
        diving = false;
        switch (next) {
            case IDLE -> duration = between(0.6F, 2.5F);
            case WALK, RUN -> target = spot(stage, 2.0F);
            case SNEAK -> target = Math.max(EDGE, Math.min(stage.width - EDGE,
                    x + way(stage, 1.0F) * between(1.0F, 3.0F)));
            case WALK_BACK -> {
                direction = way(stage, 2.0F);
                target = Math.max(EDGE, Math.min(stage.width - EDGE, x + direction * between(1.5F, 4.0F)));
            }
            case SLIDE, DIVE, WALL_RUN, JUMP -> {
                direction = way(stage, 6.0F);
                duration = next == Action.JUMP && random.nextBoolean() ? 0.0F : between(0.3F, 0.8F);
            }
            case GRAPPLE -> hook(stage);
            case WALL_JUMP -> aimAtWall(stage);
            case HOP -> {
                if (stage.ledges.isEmpty()) {
                    start(Action.RUN, stage);
                } else {
                    hop(stage, 0);
                }
            }
        }
    }

    private void leap(float speedX, float speedY) {
        perch = -1;
        hopTo = -1;
        events |= JUMPED;
        mode = Mode.AIR;
        vx = speedX;
        vy = speedY;
        jumping = speedY > 0.0F;
        sprinting = false;
    }

    /** Ropes another player, then either yanks them over or zips to them. */
    private boolean hookPlayer(Stage stage) {
        java.util.List<MenuActor> near = new java.util.ArrayList<>(others);
        near.removeIf(o -> o == this || o.x < EDGE || o.x > stage.width - EDGE
                || o.mode == Mode.ROPE || o.mode == Mode.GRAB || Math.abs(o.x - x) < 2.0F);
        if (near.isEmpty()) {
            return false;
        }
        MenuActor other = near.get(random.nextInt(near.size()));
        boolean yank = random.nextBoolean();
        MenuActor mover = yank ? other : this;
        MenuActor goal = yank ? this : other;
        float time = Math.max(0.45F, Math.min(1.0F, Math.abs(goal.x - mover.x) / 9.0F));
        // Stops just short, so they don't end up inside each other
        float to = goal.x - Math.signum(goal.x - mover.x) * 0.8F;
        float up = goal.y - mover.y;

        facing = other.x >= x ? 1 : -1;
        tied = other;
        events |= ROPED;
        tiedTime = time;
        if (yank) {
            action = Action.IDLE;
            mode = y > 0.0F ? Mode.AIR : Mode.GROUND;
            vx = 0.0F;
            phase = 3;
            timer = 0.0F;
            duration = time;
        }
        mover.facing = goal.x >= mover.x ? 1 : -1;
        mover.leap((to - mover.x) / time, (up + 0.5F * GRAVITY * time * time) / time);
        mover.action = Action.JUMP;
        mover.phase = 3;
        mover.timer = 0.0F;
        mover.diving = false;
        mover.crouching = false;
        return true;
    }

    private void hook(Stage stage) {
        int kind = random.nextInt(3);
        if (kind == 0 && hookButton(stage) || kind == 1 && hookPlayer(stage)) {
            return;
        }
        action = Action.GRAPPLE;
        int way = way(stage, 5.0F);
        anchorX = Math.max(1.0F, Math.min(stage.width - 1.0F, x + way * between(2.0F, 5.0F)));
        anchorY = Math.max(y + 5.0F, stage.height + between(0.0F, 2.0F));
        float dx = x - anchorX;
        float dy = anchorY - (y + 1.0F);
        length = (float) Math.hypot(dx, dy);
        angle = (float) Math.atan2(dx, dy);
        way = anchorX >= x ? 1 : -1;
        release = way * between(0.25F, 0.8F);
        // Just enough push to swing a little past where it lets go
        float peak = Math.min(1.3F, Math.abs(release) + 0.3F);
        float push = 2.0F * ROPE_GRAVITY / length * (float) (Math.cos(angle) - Math.cos(peak));
        omega = way * (float) Math.sqrt(Math.max(1.0F, push));
        facing = way;
        sprinting = false;
        crouching = false;
        diving = false;
        mode = Mode.ROPE;
        events |= ROPED;
        timer = 0.0F;
    }

    private void aimAtWall(Stage stage) {
        action = Action.WALL_JUMP;
        boolean leftWall = x < stage.left || x <= stage.right && random.nextBoolean();
        direction = leftWall ? 1 : -1;
        anchorX = leftWall ? stage.left - 0.35F : stage.right + 0.35F;
        anchorY = between(stage.wallBottom, Math.max(stage.wallBottom, stage.wallTop - TALL));
        float time = Math.max(0.45F, Math.min(1.1F, Math.abs(anchorX - x) / 7.0F));
        facing = direction;
        leap((anchorX - x) / time, (anchorY - y + 0.5F * GRAVITY * time * time) / time);
        duration = time;
        timer = 0.0F;
        phase = 1;
    }

    void update(float dt, Stage stage) {
        float before = x;
        timer += dt;
        if (tied != null && (tiedTime -= dt) <= 0.0F) {
            tied = null;
        }
        if (ropeTime > 0.0F) {
            ropeTime -= dt;
        }
        // Like a player: sprinting and chaining moves builds speed, standing around loses it
        if (mode == Mode.GROUND) {
            pace = sprinting ? Math.min(TOP_PACE, pace + 0.35F * dt) : Math.max(1.0F, pace - 0.5F * dt);
        }
        act(dt, stage);
        if (mode == Mode.AIR) {
            vy = Math.max(-24.0F, vy - GRAVITY * dt);
            x += vx * dt;
            y += vy * dt;
        }
        keepInside(stage, before);
        if (mode == Mode.AIR && hopTo >= 0 && hopTo < stage.ledges.size() && timer >= duration) {
            events |= LANDED;
            perch = hopTo;
            hopTo = -1;
            y = stage.ledges.get(perch).y;
            vx = 0.0F;
            vy = 0.0F;
            mode = Mode.GROUND;
            jumping = false;
            choose(stage);
        }
        if (mode == Mode.AIR && y <= 0.0F && vy <= 0.0F) {
            land(stage);
        }
        blend(dt);
    }

    private void keepInside(Stage stage, float before) {
        // Coming in from off screen is allowed, leaving isn't
        float low = Math.min(EDGE, before);
        float high = Math.max(stage.width - EDGE, before);
        if (x < low || x > high) {
            x = Math.max(low, Math.min(high, x));
            if (mode == Mode.AIR) {
                vx = -vx * 0.3F;
            }
        }
        float ceiling = stage.height - TALL;
        if (y > ceiling) {
            y = ceiling;
            vy = Math.min(vy, 0.0F);
        }
    }

    private void land(Stage stage) {
        pace = Math.min(TOP_PACE, pace + 0.15F);
        events |= LANDED;
        y = 0.0F;
        vy = 0.0F;
        mode = Mode.GROUND;
        jumping = false;
        if (diving && Math.abs(vx) > 2.0F) {
            diving = false;
            action = Action.DIVE;
            rollFrom = 55.0F * smooth(dive);
            rollRate = Math.max(0.6F, Math.min(2.0F, Math.abs(vx) / 20.0F / 0.4F));
            rollTime = 0.0F;
            dive = 0.0F;
            mode = Mode.SLIDE;
            duration = between(0.5F, 0.9F);
            timer = 0.0F;
            phase = 2;
            return;
        }
        diving = false;
        vx = 0.0F;
        choose(stage);
    }

    private void act(float dt, Stage stage) {
        if (mode == Mode.ROPE) {
            swingRope(dt);
            return;
        }
        if (mode == Mode.GRAB) {
            if (timer >= duration) {
                facing = -direction;
                leap(facing * between(3.0F, 8.0F), between(6.0F, 11.0F));
                action = Action.JUMP;
                phase = 1;
                timer = 0.0F;
            }
            return;
        }
        if (mode == Mode.WALL_RUN) {
            vx = facing * RUN * 1.1F * pace;
            x += vx * dt;
            boolean edge = facing > 0 ? x > stage.width - 2.0F : x < 2.0F;
            if (timer >= duration || edge) {
                leap(edge ? -vx : vx, between(5.0F, 9.0F));
                facing = vx >= 0 ? 1 : -1;
                action = Action.JUMP;
                phase = 1;
                timer = 0.0F;
            }
            return;
        }
        if (mode == Mode.AIR) {
            inAir(stage);
            return;
        }
        switch (action) {
            case IDLE -> {
                vx = 0.0F;
                if (timer >= duration) {
                    choose(stage);
                }
            }
            case WALK, RUN, SNEAK -> {
                facing = target >= x ? 1 : -1;
                sprinting = action == Action.RUN;
                crouching = action == Action.SNEAK;
                float speed = sprinting ? RUN * pace : crouching ? WALK * 0.3F : WALK;
                if (moveTo(speed, dt)) {
                    choose(stage);
                }
            }
            case WALK_BACK -> {
                facing = -direction;
                if (moveTo(WALK * 0.7F, dt)) {
                    choose(stage);
                }
            }
            case SLIDE, DIVE, WALL_RUN, JUMP -> onTheMove(dt, stage);
            // Only left over if a jump was cut short
            case GRAPPLE, WALL_JUMP, HOP -> choose(stage);
        }
    }

    private boolean moveTo(float speed, float dt) {
        float left = target - x;
        if (Math.abs(left) <= speed * dt) {
            x = target;
            vx = 0.0F;
            return true;
        }
        vx = Math.signum(left) * speed;
        x += vx * dt;
        return false;
    }

    /** The moves that start with a run up. */
    private void onTheMove(float dt, Stage stage) {
        if (phase == 2) {
            // Sliding, losing speed
            mode = Mode.SLIDE;
            vx *= (float) Math.exp(-1.1F * dt);
            x += vx * dt;
            if (timer >= duration && rollTime < 0.0F) {
                choose(stage);
            }
            return;
        }
        facing = direction;
        sprinting = duration > 0.0F;
        vx = sprinting ? direction * RUN * pace : 0.0F;
        x += vx * dt;
        if (timer < duration) {
            return;
        }
        if (action == Action.SLIDE) {
            phase = 2;
            mode = Mode.SLIDE;
            sprinting = false;
            vx = direction * RUN * 1.3F * pace;
            duration = between(0.6F, 1.2F);
            timer = 0.0F;
            return;
        }
        leap(vx, action == Action.JUMP ? between(8.4F, 10.0F) : between(9.0F, 11.0F));
        phase = 1;
        timer = 0.0F;
    }

    private void inAir(Stage stage) {
        if (action == Action.WALL_JUMP) {
            if (timer >= duration) {
                x = anchorX;
                y = anchorY;
                vx = 0.0F;
                vy = 0.0F;
                mode = Mode.GRAB;
                events |= GRABBED;
                wallSide = 1;
                duration = between(0.25F, 0.9F);
                timer = 0.0F;
            }
            return;
        }
        // The top of the arc is where the next thing can happen
        if (phase != 1 || vy > 0.0F) {
            return;
        }
        phase = 3;
        if (action == Action.DIVE) {
            diving = true;
        } else if (action == Action.WALL_RUN && y > 0.6F) {
            mode = Mode.WALL_RUN;
            // Facing right, the background is on the player's left
            wallSide = -facing;
            vy = 0.0F;
            duration = between(0.7F, 1.6F);
            timer = 0.0F;
        } else {
            int more = random.nextInt(8);
            if (more == 0) {
                hook(stage);
            } else if (more == 1) {
                aimAtWall(stage);
            }
        }
    }

    private void swingRope(float dt) {
        float old = angle;
        omega -= ROPE_GRAVITY / length * (float) Math.sin(angle) * dt;
        angle += omega * dt;
        // Reeled in a little, so the feet come off the floor
        length = Math.max(2.5F, length - 1.5F * dt);
        float newX = anchorX + (float) Math.sin(angle) * length;
        float newY = Math.max(0.0F, anchorY - (float) Math.cos(angle) * length - 1.0F);
        vx = (newX - x) / dt;
        vy = (newY - y) / dt;
        x = newX;
        y = newY;
        facing = omega >= 0.0F ? 1 : -1;
        boolean passed = release > 0.0F ? old < release && angle >= release : old > release && angle <= release;
        if (passed || timer > 3.0F || timer > 0.3F && old * omega > 0.0F && Math.abs(omega) < 0.15F) {
            leap(Math.max(-10.0F * pace, Math.min(10.0F * pace, vx * 1.15F)), Math.max(0.0F, Math.min(11.0F, vy)) + 2.0F);
            action = Action.JUMP;
            phase = 1;
            timer = 0.0F;
            jumping = false;
            if (random.nextBoolean() && y > 1.0F) {
                flipFrom = pitch;
                flipTime = 0.0F;
            }
        }
    }

    private void blend(float dt) {
        boolean onGround = mode == Mode.GROUND || mode == Mode.SLIDE;
        float forward = vx * facing / 20.0F;

        slideProgress = step(slideProgress, mode == Mode.SLIDE, dt, mode == Mode.SLIDE ? 0.25F : 0.2F);
        if (mode == Mode.SLIDE) {
            float u = slideProgress - 1.0F;
            slide = 1.0F + 2.7F * u * u * u + 1.7F * u * u;
        } else {
            slide = smooth(slideProgress);
        }
        boolean onWall = mode == Mode.WALL_RUN || mode == Mode.GRAB;
        wallProgress = step(wallProgress, onWall, dt, onWall ? 0.25F : 0.2F);
        wall = smooth(wallProgress);
        grab = mode == Mode.GRAB ? 1.0F : wallProgress <= 0.0F ? 0.0F : grab;
        if (mode == Mode.WALL_RUN) {
            grab = 0.0F;
        }
        boolean backward = mode == Mode.GROUND && forward < -0.03F;
        back = approach(back, backward ? 1.0F : 0.0F, 12.0F, dt);
        run = step(run, mode == Mode.GROUND && !crouching, dt, 0.15F);
        swingProgress = step(swingProgress, mode == Mode.ROPE && y > 0.0F, dt, 0.25F);
        swing = smooth(swingProgress);

        float follow = 1.0F - (float) Math.exp(-8.0F * dt);
        swayForward += (forward - swayForward) * follow;
        swayRight -= swayRight * follow;

        updatePitch(dt, onGround);

        if (rollTime >= 0.0F) {
            rollTime += dt * rollRate / 0.5F;
            if (rollTime >= 1.0F) {
                rollTime = -1.0F;
            }
            dive = 0.0F;
        } else {
            dive = step(dive, diving && mode == Mode.AIR, dt, diving ? 0.1F : 0.2F);
        }
        updateFall(dt, onGround);
    }

    private void updatePitch(float dt, boolean onGround) {
        if (flipTime >= 0.0F) {
            flipTime += dt / 0.6F;
            boolean cancelled = mode != Mode.AIR || onGround;
            if (cancelled || flipTime >= 1.0F) {
                pitch = cancelled ? wrap(flipPitch()) : 0.0F;
                flipTime = -1.0F;
            }
            return;
        }
        float to = 0.0F;
        if (mode == Mode.ROPE && y > 0.0F) {
            to = (float) Math.atan2((anchorX - x) * facing, anchorY - y - 0.7F);
        }
        pitch += (to - pitch) * (1.0F - (float) Math.exp(-10.0F * dt));
    }

    float flipPitch() {
        float t = smooth(Math.min(1.0F, Math.max(0.0F, flipTime)));
        return flipFrom + (-(float) (Math.PI * 2.0) - flipFrom) * t;
    }

    /** How far the whole body is tipped forward by the rope or a flip, in radians. */
    float bodyPitch() {
        return flipTime >= 0.0F ? flipPitch() : pitch;
    }

    float flipTuck() {
        return flipTime < 0.0F ? 0.0F : clamp(Math.min(flipTime * 8.0F, (1.0F - flipTime) * 5.0F));
    }

    float rollTuck() {
        return rollTime < 0.0F ? 0.0F : clamp(Math.min(rollTime * 6.0F, (1.0F - rollTime) * 4.0F));
    }

    float landBlend() {
        if (landTime < 0.0F) {
            return 0.0F;
        }
        float shape = landTime < 0.2F ? landTime / 0.2F : smooth(1.0F - (landTime - 0.2F) / 0.8F);
        return shape * landStrength;
    }

    private void updateFall(float dt, boolean onGround) {
        if (mode != Mode.AIR && mode != Mode.GROUND || rollTime >= 0.0F || flipTime >= 0.0F) {
            fall = 0.0F;
            jump = 0.0F;
            fallPeak = 0.0F;
            landTime = -1.0F;
            return;
        }
        float up = vy / 20.0F;
        if (onGround) {
            float hard = clamp((fallPeak - 0.3F) / 1.2F);
            if (hard > 0.0F) {
                landStrength = hard;
                landSeconds = 0.25F + 0.3F * hard;
                landTime = 0.0F;
            }
            fallPeak = 0.0F;
        } else {
            fallPeak = Math.max(fallPeak, -up);
            landTime = -1.0F;
        }
        float rising = !onGround && jumping && up > 0.0F ? clamp(up / 0.4F) : 0.0F;
        jump = approach(jump, rising, 16.0F, dt);
        float falling = onGround ? 0.0F : clamp((-up - 0.35F) / 1.15F);
        fall = approach(fall, falling, onGround ? 20.0F : 6.0F, dt);
        if (landTime >= 0.0F) {
            landTime += dt / landSeconds;
            if (landTime >= 1.0F) {
                landTime = -1.0F;
            }
        }
    }

    private static float step(float value, boolean up, float dt, float seconds) {
        return clamp(value + (up ? dt : -dt) / seconds);
    }

    private static float approach(float value, float to, float rate, float seconds) {
        return value + (to - value) * (1.0F - (float) Math.exp(-rate * seconds));
    }

    private static float wrap(float radians) {
        return (float) Math.IEEEremainder(radians, Math.PI * 2.0);
    }

    static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    static float smooth(float t) {
        return t * t * (3.0F - 2.0F * t);
    }
}
