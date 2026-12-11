package dev.expedition.bridge.domain;

/**
 * Fixed gameplay boundary (approved 2026-12-11): overworld environmental spawns may only
 * produce vanilla hostiles. Mod-added hostile mobs (Born in Chaos any-biome injections,
 * Mutant Monsters diluted mutant types and similar) are reserved for the tiered pocket
 * encounter pools instead of flooding overworld nights.
 *
 * <p>The rule is deliberately narrow so everything else stays intact: non-hostile mobs
 * (villagers, animals, ambient and water creatures, modded or vanilla), non-natural spawn
 * reasons (structure placement, spawners, raids, patrols, conversions, reinforcements,
 * commands, spawn eggs, mob summons) and every non-overworld dimension (expedition pockets,
 * limbo, nether, end, the Lost Cities dimension) are never filtered here.</p>
 *
 * <p>Pure function; verified by decision-table tests without a running world.</p>
 */
public final class OverworldSpawnPolicy {
    private OverworldSpawnPolicy() {}

    /**
     * True when this environmental spawn must be denied. Only overworld natural spawns of
     * hostile mobs are considered, and vanilla hostiles (minecraft namespace) always stay.
     *
     * @param overworld whether the spawn happens in {@code minecraft:overworld}
     * @param natural   whether the spawn reason is {@code NATURAL} (environmental spawn cycle)
     * @param hostile   whether the mob is hostile ({@code MONSTER} category or a {@code Monster} subclass)
     * @param namespace entity type namespace ({@code minecraft} for vanilla)
     */
    public static boolean denyOverworldEnvironmentalSpawn(boolean overworld, boolean natural, boolean hostile, String namespace) {
        if (!overworld || !natural || !hostile) return false;
        return !"minecraft".equals(namespace);
    }
}
