package net.foxxboyy.movementmechanics;

public enum MovementMode {
    VANILLA("vanilla"),
    KARLSON("karlson"),
    REALISTIC("realistic"),
    TITANFALL("titanfall"),
    TEAM_FORTRESS("teamFortress"),
    COUNTER_STRIKE("counterStrike"),

    CUSTOM_1("custom1"),
    CUSTOM_2("custom2"),
    CUSTOM_3("custom3"),

    // Added last, so the other modes keep their numbers
    SPIDERMAN("spiderman"),

    BALANCED("balanced");

    /** Karlson and the presets built on it. */
    public boolean karlsonLike() {
        return this == KARLSON || this == SPIDERMAN;
    }

    /** Cover and vaulting. */
    public boolean realisticMoves() {
        return this == REALISTIC || this == SPIDERMAN;
    }

    /** Vaulting over ledges instead of climbing them. */
    public boolean vaults() {
        return realisticMoves() || this == BALANCED;
    }

    public final String key;

    MovementMode(String key) {
        this.key = key;
    }
}
