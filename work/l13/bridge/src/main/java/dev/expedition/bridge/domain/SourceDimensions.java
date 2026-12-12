package dev.expedition.bridge.domain;

/**
 * The three dimensions that host managed natural entrances. Single source of truth for
 * dimension strings, per-dimension proposal salts and profile lookup.
 */
public final class SourceDimensions {
    public static final String OVERWORLD = "minecraft:overworld";
    public static final String NETHER = "minecraft:the_nether";
    public static final String END = "minecraft:the_end";

    private SourceDimensions() {}

    public static boolean isManagedEntrance(String dimension) {
        return OVERWORLD.equals(dimension) || NETHER.equals(dimension) || END.equals(dimension);
    }

    /**
     * Proposal salt per dimension. The overworld keeps salt zero so its candidate layout
     * stays byte-identical to older saves; the other two dimensions derive independent
     * layouts from the same world seed instead of sharing the overworld proposals.
     */
    public static long planSalt(String dimension) {
        return switch (dimension) {
            case OVERWORLD -> 0L;
            case NETHER -> 0x4e45544845524c4cL;
            case END -> 0x454e445f57594c44L;
            default -> throw new IllegalArgumentException("No natural entrance planning for " + dimension);
        };
    }

    public static DimensionDoorProfile profile(String dimension) {
        return DimensionDoorProfile.forSource(dimension);
    }
}
