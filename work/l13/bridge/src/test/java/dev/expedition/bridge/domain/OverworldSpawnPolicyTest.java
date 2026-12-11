package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Decision table for the approved 2026-12-11 boundary: overworld environmental spawns may
 * only produce vanilla hostiles. Every other dimension, spawn reason and non-hostile mob
 * stays untouched.
 */
class OverworldSpawnPolicyTest {
    private static boolean deny(boolean overworld, boolean natural, boolean hostile, String namespace) {
        return OverworldSpawnPolicy.denyOverworldEnvironmentalSpawn(overworld, natural, hostile, namespace);
    }

    @Test void deniesModHostilesInOverworldNaturalSpawns() {
        // Born in Chaos any-biome injections and Mutant Monsters mutant types.
        assertTrue(deny(true, true, true, "born_in_chaos_v1"), "BiC zombie_lumberjack-style injections must be denied");
        assertTrue(deny(true, true, true, "mutantmonsters"), "mutant zombie/skeleton/creeper types must be denied");
        assertTrue(deny(true, true, true, "apotheosis"), "any non-vanilla hostile natural spawn must be denied");
        // BiC registers even its guide spirits under the monster hierarchy; the rule keys on
        // the hostile classification plus namespace, so they are denied from natural spawns too.
        assertTrue(deny(true, true, true, "born_in_chaos_v1"));
    }

    @Test void keepsVanillaHostilesInOverworldNaturalSpawns() {
        // Every vanilla hostile stays in the overworld; the list documents the common set.
        for (var id : new String[]{"minecraft:zombie", "minecraft:skeleton", "minecraft:creeper",
                "minecraft:spider", "minecraft:cave_spider", "minecraft:witch", "minecraft:slime",
                "minecraft:phantom", "minecraft:enderman", "minecraft:drowned", "minecraft:husk",
                "minecraft:stray", "minecraft:silverfish", "minecraft:guardian"}) {
            assertFalse(deny(true, true, true, namespaceOf(id)), id + " must stay");
        }
    }

    private static String namespaceOf(String id) {
        return id.substring(0, id.indexOf(':'));
    }

    @Test void neverTouchesNonHostileMobs() {
        // Friendly NPCs, animals and ambient creatures stay regardless of namespace, both
        // vanilla and modded (BiC-friendly creatures included).
        assertFalse(deny(true, true, false, "born_in_chaos_v1"), "modded non-hostile must stay");
        assertFalse(deny(true, true, false, "minecraft"), "vanilla villagers/animals must stay");
        assertFalse(deny(true, false, false, "born_in_chaos_v1"), "non-natural non-hostile must stay");
    }

    @Test void neverTouchesNonNaturalSpawnReasons() {
        // Structure placement, spawners, events, raids, patrols, conversions, reinforcements,
        // commands, spawn eggs, chunk generation and mob summons are separate paths recorded
        // for the building-migration batch and runtime notes; they stay untouched here.
        assertFalse(deny(true, false, true, "born_in_chaos_v1"), "SPAWNER/STRUCTURE/EVENT/COMMAND/... must stay");
        assertFalse(deny(true, false, true, "mutantmonsters"));
        assertFalse(deny(true, false, true, "apotheosis"));
    }

    @Test void overworldOnly() {
        // Pockets, limbo, nether, end and the Lost Cities dimension keep their own rules.
        assertFalse(deny(false, true, true, "born_in_chaos_v1"), "pocket natural respawns keep roster rules");
        assertFalse(deny(false, true, true, "mutantmonsters"), "limbo/nether/end/lostcity must stay untouched");
        assertFalse(deny(false, true, true, "apotheosis"));
        assertFalse(deny(false, true, true, "minecraft"));
    }

    @Test void hostileAndNaturalAndOverworldMustAllHold() {
        assertFalse(deny(true, true, false, "born_in_chaos_v1"));
        assertFalse(deny(true, false, true, "born_in_chaos_v1"));
        assertFalse(deny(false, true, true, "born_in_chaos_v1"));
    }
}
