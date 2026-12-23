package net.foxxboyy.movementmechanics;

import java.io.IOException;

/** The .fbani animations that come with the mod, used where a player has picked nothing. */
final class FbaniDefaults {

    private static final FbaniAnimation SHORT_WALL_IDLE = parse("""
            key 0
            head 84 0 0 0 0 0
            body 10 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 108 5 0 0.5 1 4.25
            left_leg 42 -2 0 -0.25 9 5
            key 8
            head 86 0 0 0 0 0
            body 11 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 107 5 0 0.5 1 4.25
            left_leg 50 -2 0 -0.25 9 5.29
            key 14
            head 84 0 0 0 0 0
            body 13 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 105 5 0 0.5 1 4.25
            left_leg 56 -2 0 -0.25 9 5.5
            key 16
            head 84 0 0 0 0 0
            body 11.8 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 106 5 0 0.5 1 4.25
            left_leg 50.4 -2 0 -0.25 9 5.3
            key 20
            head 84 0 0 0 0 0
            body 10.36 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 107.76 5 0 0.5 1 4.25
            left_leg 43.68 -2 0 -0.25 9 5.06
            """);

    private static final FbaniAnimation SHORT_WALL_WALK = parse("""
            key 0
            head -37 0 0 0 0 0
            body 10 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 93 5 0 0.5 7 4.25
            left_leg -3 -2 0 -0.25 8.5 3.5
            key 5
            head -41 0 0 0 0 0
            body 11 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 42 5 0 0.5 9.5 3.25
            left_leg 79 -1 0 -0.25 5.75 5.29
            key 10
            head -16 0 0 0 0 0
            body 13 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 101 5 0 0.5 4.75 6.75
            left_leg -56 -2 0 -0.25 8.25 1.5
            key 15
            head -41 0 0 0 0 0
            body 11 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 42 5 0 0.5 9.5 3.25
            left_leg 79 -1 0 -0.25 5.75 5.29
            key 20
            head -37 0 0 0 0 0
            body 10 71 -17 -4.5 -8 1.5
            right_arm 58 8 13 0 0 0
            left_arm 110 13 14 0 0 0
            right_leg 93 5 0 0.5 7 4.25
            left_leg -3 -2 0 -0.25 8.5 3.5
            """);

    private FbaniDefaults() {}

    /** Null if the default for this action is posed in code. */
    static FbaniAnimation get(FbaniAction action) {
        return switch (action) {
            case COVER_LOW_IDLE -> SHORT_WALL_IDLE;
            case COVER_LOW_WALK -> SHORT_WALL_WALK;
            default -> null;
        };
    }

    private static FbaniAnimation parse(String text) {
        try {
            return FbaniAnimation.parse(text);
        } catch (IOException e) {
            throw new IllegalStateException("Broken built-in animation", e);
        }
    }
}
