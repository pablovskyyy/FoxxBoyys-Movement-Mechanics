package net.foxxboyy.movementmechanics;

/**
 * Everything a player can pick an animation for. "Default" is always the built-in animation.
 * Where two apply at once, the one declared later wins. The order is also sent over the network.
 */
public enum FbaniAction {
    IDLE("Idle", true),
    SNEAK("Sneak", true),
    WALK("Walk", true),
    WALK_BACK("Walk back", true),
    RUN("Run", true),
    JUMP("Jump", false),
    FALL("Fall", true),
    SWIM("Swim", true),
    CRAWL("Crawl", true),
    SLIDE("Slide", true),
    WALL_LEFT("Wall run L", true),
    WALL_RIGHT("Wall run R", true),
    SWING("Rope swing", true),
    DIVE("Air dive", false),
    ROLL("Somersault", false),
    FLIP("Flip", false),
    LAND("Landing", false),
    CLIMB("Ladder climb", true),
    EAT("Eating", true),
    // Idle before walk: walking is blended on top of it
    COVER_LOW_IDLE("Short wall idle", true),
    COVER_LOW_WALK("Short wall walk", true),
    COVER_TALL_IDLE("Tall wall idle", true),
    COVER_TALL_WALK("Tall wall walk", true),
    AXE("Axe swing", false),
    SLASH("Katana slash", false),
    DEATH("Fall death", false),
    // Held tools. Added at the end, so the numbers sent over the network stay as they were.
    // These only move the parts their animation moves, so walking and the rest carry on under them
    HOLD_SWORD("Hold sword", true),
    HOLD_PICKAXE("Hold pickaxe", true),
    HOLD_AXE("Hold axe", true),
    HOLD_SHOVEL("Hold shovel", true),
    HOLD_HOE("Hold hoe", true),
    HOLD_KATANA("Hold katana", true);

    /** Shared, because values() copies the array on every call. Don't modify. */
    public static final FbaniAction[] ALL = values();

    public final String label;
    /** Otherwise it plays once and holds its last pose. */
    public final boolean loops;

    public boolean isHold() {
        return ordinal() >= HOLD_SWORD.ordinal();
    }

    FbaniAction(String label, boolean loops) {
        this.label = label;
        this.loops = loops;
    }
}
