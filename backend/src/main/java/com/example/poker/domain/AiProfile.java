package com.example.poker.domain;

/** Training settings are fixed when the host creates a private table. */
public record AiProfile(Level level, Style style) {
    public enum Level { EASY, STANDARD, ADVANCED }
    public enum Style { BALANCED, TIGHT, AGGRESSIVE, MIXED }
    public static final AiProfile DEFAULT = new AiProfile(Level.STANDARD, Style.BALANCED);

    public AiProfile {
        if (level == null) level = Level.STANDARD;
        if (style == null) style = Style.BALANCED;
    }

    public AiProfile forSeat(int seat) {
        if (style != Style.MIXED) return this;
        return new AiProfile(level, switch (Math.floorMod(seat, 3)) {
            case 1 -> Style.TIGHT;
            case 2 -> Style.AGGRESSIVE;
            default -> Style.BALANCED;
        });
    }
}
