package net.foxxboyy.movementmechanics;

public enum TF2Class {
    SCOUT("scout"), SOLDIER("soldier"), PYRO("pyro"), DEMOMAN("demoman"), HEAVY("heavy"),
    ENGINEER("engineer"), MEDIC("medic"), SNIPER("sniper"), SPY("spy");

    /** Name used in the config file and in commands. */
    public final String key;

    TF2Class(String key) {
        this.key = key;
    }
}
