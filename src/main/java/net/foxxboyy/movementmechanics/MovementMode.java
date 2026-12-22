package net.foxxboyy.movementmechanics;

public enum MovementMode {
    KARLSON("karlson"),
    REALISTIC("realistic"),
    TITANFALL("titanfall"),
    TEAM_FORTRESS("teamFortress"),
    COUNTER_STRIKE("counterStrike"),
    // No entries in ModePresets, so these start out as copies of Karlson
    CUSTOM_1("custom1"),
    CUSTOM_2("custom2"),
    CUSTOM_3("custom3");

    /** Name of this mode's section in the config files. */
    public final String key;

    MovementMode(String key) {
        this.key = key;
    }
}
