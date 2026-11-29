package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.Predicate;

/**
 * Encounter rules for the five-tier pool. The 2026-11-29 Codex baseline is adopted
 * (FORMAL_TIERS.md); the token set and the non-hostile roster below are the shipped
 * conservative roster. Unknown entity ids are KEPT: modded spawns are predominantly
 * hostile, and an outdated roster must never delete original content. Passage-critical
 * NPC exceptions are listed in FORMAL_TIERS.md; none are known for the current filtered
 * maps. Per-tier hostile compositions, elite probabilities and combat caps stay with the
 * B3 follow-up and B4 work — this interface only filters NPCs and does not replace them.
 *
 * Rules for first-generation template entities only. Spawners keep their original data,
 * later re-spawning stays with the L12/L13 partition rules, and no original template file
 * is modified: filtering happens in memory at placement time.
 */
public final class EncounterPolicy {
    /** Tier override roster: keep only hostile template entities, drop friendly/neutral/passive ones. */
    public static final String HOSTILE_ONLY = "hostile_only";
    private static final Set<String> KNOWN_TOKENS = Set.of(HOSTILE_ONLY);
    /**
     * Shipped roster of non-hostile entity ids. Unknown ids are KEPT: modded spawns are
     * predominantly hostile, and an outdated roster must never delete original content.
     * Non-living entities (armor stands, frames, clouds) are outside the roster and kept.
     */
    private static final Set<String> NON_HOSTILE = Set.of(
            "minecraft:villager","minecraft:wandering_trader","minecraft:iron_golem","minecraft:snow_golem",
            "minecraft:turtle","minecraft:cat","minecraft:ocelot","minecraft:wolf","minecraft:parrot",
            "minecraft:fox","minecraft:panda","minecraft:rabbit","minecraft:horse","minecraft:donkey",
            "minecraft:mule","minecraft:llama","minecraft:trader_llama","minecraft:chicken","minecraft:cow",
            "minecraft:pig","minecraft:sheep","minecraft:goat","minecraft:bee","minecraft:bat",
            "minecraft:axolotl","minecraft:cod","minecraft:salmon","minecraft:pufferfish","minecraft:tropical_fish",
            "minecraft:squid","minecraft:glow_squid","minecraft:dolphin","minecraft:strider","minecraft:mooshroom",
            "minecraft:allay","minecraft:camel","minecraft:frog","minecraft:tadpole","minecraft:sniffer");

    private EncounterPolicy() {}

    public static boolean knownToken(String token) { return KNOWN_TOKENS.contains(token); }

    /** Empty or absent roster keeps the original template encounter unchanged. */
    public static boolean keepsTemplateEntity(DungeonSpec spec, int tier, String entityTypeId) {
        var roster = spec.encounters().getOrDefault(tier, List.of());
        if (roster.isEmpty()) return true;
        if (roster.contains(HOSTILE_ONLY)) return !NON_HOSTILE.contains(entityTypeId);
        return true; // Unknown tokens are rejected at configuration time; never delete on doubt.
    }

    public static Predicate<String> keepFor(DungeonSpec spec, int tier) {
        return id -> keepsTemplateEntity(spec, tier, id);
    }
}
