package net.foxxboyy.movementmechanics;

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
    GAP_CRAWL("Crawl on fours", true),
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

    COVER_LOW_IDLE("Short wall idle", true),
    COVER_LOW_WALK("Short wall walk", true),
    COVER_TALL_IDLE("Tall wall idle", true),
    COVER_TALL_WALK("Tall wall walk", true),
    AXE("Axe swing", false),
    SLASH("Katana slash", false),
    DEATH("Fall death", false),

    HOLD_SWORD("Hold sword", true),
    HOLD_PICKAXE("Hold pickaxe", true),
    HOLD_AXE("Hold axe", true),
    HOLD_SHOVEL("Hold shovel", true),
    HOLD_HOE("Hold hoe", true),
    HOLD_KATANA("Hold katana", true);

    public static final FbaniAction[] ALL = values();

    public final String label;

    public final boolean loops;

    public boolean isHold() {
        return ordinal() >= HOLD_SWORD.ordinal();
    }

    FbaniAction(String label, boolean loops) {
        this.label = label;
        this.loops = loops;
    }
}
