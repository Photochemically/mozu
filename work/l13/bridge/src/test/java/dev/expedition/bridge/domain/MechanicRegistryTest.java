package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Registry loading, validation and the shared cost tables for the combat-mechanic system. */
class MechanicRegistryTest {
    private static MechanicRegistry production() throws Exception {
        var json=JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/data/expedition_bridge/expedition_dungeons/mechanics.json"))).getAsJsonObject();
        return MechanicRegistry.read(json);
    }

    @Test void productionRegistryLoadsWithReviewedDefinitions() throws Exception {
        var registry=production();
        assertEquals(Set.of("guard","frenzy","armor","tough","tough_rare","strong","symbiosis","adaptation"),registry.ids());
        assertEquals(4,registry.def("guard").cost());
        assertTrue(registry.def("guard").allowedFor("elite"));
        assertFalse(registry.def("guard").allowedFor("melee"),"guardians stay an elite pick in the first batch");
        assertTrue(registry.def("frenzy").allowedFor("melee"));
        assertTrue(registry.def("armor").allowedFor("ranged"));
        assertTrue(registry.def("strong").conflicts().contains("armor"));
        assertTrue(registry.def("armor").conflicts().contains("strong"));
        assertEquals(1,registry.synergyCost("strong","frenzy"));
        assertEquals(1,registry.synergyCost("frenzy","strong"));
        assertEquals(0,registry.synergyCost("armor","frenzy"));
        assertEquals(0,registry.synergyCost("symbiosis","guard"));
        assertEquals(5,registry.noneWeight());
    }

    @Test void nativeAbilityCountsKeepMobTotalsInsideTheCaps() throws Exception {
        var registry=production();
        assertEquals(1,registry.nativeCount("born_in_chaos_v1:skeleton_thrasher"));
        assertEquals(1,registry.nativeCount("born_in_chaos_v1:zombie_bruiser"));
        assertEquals(2,registry.nativeCount("born_in_chaos_v1:door_knight"));
        assertEquals(2,registry.nativeCount("born_in_chaos_v1:supreme_bonescaller"));
        assertEquals(0,registry.nativeCount("minecraft:zombie"));
    }

    @Test void emptyRegistryAssignsNoMechanicsAndKeepsBudgetsUsable() {
        assertEquals(Set.of(),MechanicRegistry.EMPTY.ids());
        assertNull(MechanicRegistry.EMPTY.def("armor"));
        assertEquals(0,MechanicRegistry.EMPTY.nativeCount("minecraft:zombie"));
        var cfg=new EncounterBudget.Config(10,Map.of("melee",
                new EncounterBudget.Role("melee",1,1,6,List.of("minecraft:zombie"))));
        var plan=EncounterBudget.select(cfg,42,0,6);
        assertTrue(plan.byMechanic().isEmpty());
        assertEquals(0,plan.mechanicPoints());
        assertTrue(plan.squadMechanics().stream().allMatch(List::isEmpty));
    }

    @Test void validationRejectsBadDefinitions() {
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":1,"mechanics":{"armor":{"cost":0,"weight":1,"roles":["melee"]}}}""")),
                "zero cost is not a valid mechanic");
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":1,"mechanics":{"armor":{"cost":2,"weight":1,"roles":["archer"]}}}""")),
                "unknown roles are rejected");
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":1,"mechanics":{"armor":{"cost":2,"weight":1,"roles":["melee"],"conflicts":["missing"]}}}""")),
                "conflicts must reference existing mechanics");
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":1,"mechanics":{"armor":{"cost":2,"weight":1,"roles":["melee"]}},"synergy_costs":[{"a":"armor","b":"ghost","cost":1}]}""")),
                "synergies must reference existing mechanics");
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":1,"none_weight":0,"mechanics":{}}""")),
                "the none weight must stay positive");
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(json("""
                {"schema":2,"mechanics":{}}""")),
                "unknown registry schema");
    }

    private static JsonObject json(String raw) {
        return JsonParser.parseString(raw).getAsJsonObject();
    }
}
