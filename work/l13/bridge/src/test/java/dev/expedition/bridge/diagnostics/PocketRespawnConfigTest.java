package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.expedition.bridge.domain.InstanceRespawnRoster;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the shipped pocket natural respawn configuration: every injected biome modifier is
 * well-formed and targets dangerous_black_void with a registered vanilla entity, the
 * tiered roster only allows entities that are actually injected, tier 0 and tier 1 stay
 * quiet, and higher tiers only widen the allowed set. The roster parser accepts the
 * shipped settings verbatim.
 */
class PocketRespawnConfigTest {
    private static final List<String> ENTITIES=List.of("minecraft:zombie","minecraft:skeleton","minecraft:spider",
            "minecraft:cave_spider","minecraft:creeper","minecraft:witch","minecraft:enderman");

    private String resource(String path) throws IOException {
        try(var in=Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(path),path)) {
            return new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
    }

    @Test void injectedModifiersTargetDangerousBlackVoidWithRegisteredVanillaEntities() throws IOException {
        var injected=new LinkedHashSet<String>();
        for(var id:ENTITIES) {
            var name=id.substring("minecraft:".length());
            var json=JsonParser.parseString(resource("data/expedition_bridge/forge/biome_modifier/pocket_natural_"+name+".json")).getAsJsonObject();
            assertEquals("forge:add_spawns",json.get("type").getAsString(),name);
            assertTrue(json.get("biomes").getAsString().equals("dimdoors:dangerous_black_void"),
                    name+" must only target dangerous_black_void");
            var spawner=json.getAsJsonObject("spawners");
            var type=spawner.get("type").getAsString();
            // Registry lookup needs a bootstrapped game, so unit tests pin the shipped
            // vanilla ID set instead; DungeonCatalogLoader re-validates against the live
            // registry when the server loads the catalog.
            assertTrue(ENTITIES.contains(type),type+" must be a shipped vanilla entity");
            assertTrue(spawner.get("weight").getAsInt()>0,type+" weight must be positive");
            int min=spawner.get("minCount").getAsInt(),max=spawner.get("maxCount").getAsInt();
            assertTrue(min>=1 && max>=min,type+" group sizes must be valid");
            injected.add(type);
        }
        assertEquals(new LinkedHashSet<>(ENTITIES),injected,"every roster candidate must have an injection entry");
    }

    @Test void shippedSettingsParseAndStayQuietAtTierZeroAndOne() throws IOException {
        var root=JsonParser.parseString(resource("data/expedition_bridge/expedition_dungeons/settings.json")).getAsJsonObject();
        assertEquals(1,root.get("schema").getAsInt());
        assertFalse(root.get("enabled").getAsBoolean(),"formal pool stays disabled");
        var roster=InstanceRespawnRoster.read(root);
        assertTrue(roster.filtersPocket(0),"tier 0 must be configured");
        assertTrue(roster.filtersPocket(1),"tier 1 must be configured");
        assertFalse(roster.allowsPocketRespawn(0,ResourceLocation.parse("minecraft:zombie")),
                "native DD pockets and gold rooms keep no natural respawns");
        assertFalse(roster.allowsPocketRespawn(1,ResourceLocation.parse("minecraft:zombie")),
                "tier 1 stays quiet");
    }

    @Test void higherTiersOnlyWidenTheAllowedSetWithinTheInjection() throws IOException {
        var root=JsonParser.parseString(resource("data/expedition_bridge/expedition_dungeons/settings.json")).getAsJsonObject();
        var roster=InstanceRespawnRoster.read(root);
        var previous=new LinkedHashSet<String>();
        for(int tier=2;tier<=5;tier++) {
            assertTrue(roster.filtersPocket(tier),"tier "+tier+" must be configured");
            var allowed=new LinkedHashSet<String>();
            for(var id:ENTITIES)if(roster.allowsPocketRespawn(tier,ResourceLocation.parse(id)))allowed.add(id);
            assertFalse(allowed.isEmpty(),"tier "+tier+" must allow something");
            assertTrue(allowed.containsAll(previous),"tier "+tier+" must widen, never narrow");
            previous=allowed;
        }
        // Tier composition goals: melee baseline from tier 2, swarms at tier 3, control and burst at tier 4,
        // high threat at tier 5.
        assertTrue(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:zombie")));
        assertTrue(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:skeleton")));
        assertFalse(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:enderman")));
        assertTrue(roster.allowsPocketRespawn(3,ResourceLocation.parse("minecraft:spider")));
        assertTrue(roster.allowsPocketRespawn(3,ResourceLocation.parse("minecraft:cave_spider")));
        assertTrue(roster.allowsPocketRespawn(4,ResourceLocation.parse("minecraft:witch")));
        assertTrue(roster.allowsPocketRespawn(4,ResourceLocation.parse("minecraft:creeper")));
        assertTrue(roster.allowsPocketRespawn(5,ResourceLocation.parse("minecraft:enderman")));
        assertFalse(roster.allowsPocketRespawn(5,ResourceLocation.parse("born_in_chaos_v1:zombie_lumberjack")),
                "modded mobs stay out of the natural roster");
    }
}
