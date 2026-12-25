package net.foxxboyy.movementmechanics;

public enum FbaniAction {
    IDLE("Idle", true),
    SNEAK("Sneak", true),
    SNEAK_WALK("Sneak walk", true),
    WALK("Walk", true),
    WALK_BACK("Walk back", true),
    RUN("Run", true),
    JUMP("Jump", false),
    FALL("Fall", true),
    SWIM("Swim", true),
    CRAWL("Crawl", true),
    GAP_CRAWL("Crawl on fours", true),
    SLIDE("Slide", true),
    WALL_LEFT("Wall run", true),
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
    SLASH("Katana slash", false),
    DEATH("Fall death", false),
    PICK_CLIMB("Pickaxe climb", true);

    public static final FbaniAction[] ALL = values();

    /** Not offered or saved: the right wall plays the wall run animation flipped. */
    public boolean choosable() {
        return this != WALL_RIGHT;
    }

    public final String label;

    public final boolean loops;

    FbaniAction(String label, boolean loops) {
        this.label = label;
        this.loops = loops;
    }
}
