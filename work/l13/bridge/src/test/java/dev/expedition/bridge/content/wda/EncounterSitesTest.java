package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EncounterSitesTest {
    static DungeonSpec pilot() {
        return AcceptanceFixtures.all().stream().filter(f->f.id().equals("fort_sites_iv")).findFirst().orElseThrow().choice().content();
    }
    private static FortLayout fort() {
        return new FortLayout(new BlockPos(50,90,-400),Rotation.CLOCKWISE_90,List.of(),List.of());
    }
    @Test void siteOrderPinsWithSelectionAndOldEntriesKeepLegacyMode() {
        var spec=pilot();
        assertEquals(Set.of(4),spec.tiers());
        var data=DungeonSpecJson.write(spec);
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),data));
        assertThrows(UnsupportedOperationException.class,()->spec.encounterSites().sectors().get(0).clear());
        data.remove("encounter_sites");
        var legacy=DungeonSpecJson.readSnapshot(spec.id(),data);
        assertFalse(legacy.encounterSites().configured());
        assertEquals(data,DungeonSpecJson.write(legacy));
        var original=AcceptanceFixtures.all().stream().filter(f->f.id().equals("ember_fort")).findFirst().orElseThrow().choice().content();
        assertEquals(original.environment(),spec.environment());
        assertEquals(original.exits(),spec.exits());
        assertFalse(original.encounterSites().configured());
        assertTrue(original.encounterBudget().isEmpty());
    }

    @Test void malformedLocationsAndUnsafeGeometryCannotBecomeImplicitPositions() {
        for(var raw:List.of("null","{}","[]","[[]]","[[[5,12]]]","[[[5,12,14,6]]]",
                "[[[5.5,12,14]]]","[[[2147483653,12,14]]]","[[[\"5\",12,14]]]","[[[5,12,24]]]",
                "[[[5,13,14]]]","[[[-5,12,14]]]","[[[5,12,14],[5,12,14]]]","[[[5,12,14],[6,12,15]]]",
                "[[[5,12,14],[49,12,14]]]","[[[5,12,14]],[[6,12,31]]]",
                "[[[4,12,14],[6,12,14],[8,12,14],[10,12,14],[12,12,14]]]")) {
            var data=DungeonSpecJson.write(pilot());
            data.add("encounter_sites",JsonParser.parseString(raw));
            assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read("test:fort",data),raw);
        }
    }
    @Test void explicitModeRequiresAnAuditedAnchorAndTierBudget() {
        var data=DungeonSpecJson.write(pilot());
        data.addProperty("target","dungeons_arise:bathhouse");
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read("test:fort",data));
        data.addProperty("target",FortLayout.TARGET);
        data.remove("encounter_budget");
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read("test:fort",data));
        assertThrows(IllegalStateException.class,()->LargeEncounterSites.explicit(null,pilot().encounterSites()));
        var wrongTier=DungeonSpecJson.write(pilot());
        wrongTier.add("tiers",JsonParser.parseString("[2]"));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read("test:fort",wrongTier));
    }
    @Test void coordinatesFollowPocketTranslationAndAllProtectedSpotsExcludeFeet() {
        var fort=fort();
        var sites=pilot().encounterSites();
        var p=LargeEncounterSites.explicit(fort,sites).get(0).feet().get(0);
        assertEquals(fort.origin().offset(-14,12,5),p);
        assertEquals(p.offset(-300,5,104),LargeEncounterSites.explicit(fort.move(-300,5,104),sites).get(0).feet().get(0));
        var at=new Cell(p.getX(),p.getY(),p.getZ());
        var far=at.move(12,0,0);
        assertFalse(LargeEncounterSites.clearOfFortContent(fort,p,List.of()));
        assertFalse(LargeEncounterSites.clearOfFortContent(fort,p,List.of(at.move(11,0,0))));
        assertFalse(LargeEncounterSites.clearOfFortContent(fort,p,List.of(far,at.move(0,0,3))));
        assertTrue(LargeEncounterSites.clearOfFortContent(fort,p,List.of(far,at.move(0,0,4))));
        var occupied=new FortLayout(fort.origin(),fort.rotation(),List.of(),List.of(new FortLayout.Spawn(p.above(),"minecraft:pillager")));
        assertFalse(LargeEncounterSites.clearOfFortContent(occupied,p,List.of(far)));
        for(String block:List.of("chest","barrel","spawner")) {
            var feature=new FortLayout.Feature(at.move(0,0,2),"minecraft:"+block,"");
            var protectedFort=new FortLayout(fort.origin(),fort.rotation(),List.of(feature),List.of());
            assertFalse(LargeEncounterSites.clearOfFortContent(protectedFort,p,List.of(far)));
        }
    }
    @Test void blockedLeaderRefundsOnlyItsFeeAndNoMemberIsMovedOutsideTheTable() {
        var spec=pilot();var cfg=spec.encounterBudget().get(4);
        var sectors=LargeEncounterSites.explicit(fort(),spec.encounterSites());
        var plan=EncounterBudget.select(cfg,42,116,6);
        var used=new HashSet<BlockPos>();
        var slots=LargeEncounterSites.place(sectors,plan.squadRoles(),(i,p)->i!=0 && used.add(p));
        assertEquals(List.of(1,2,3),slots);
        assertEquals(3,used.size());
        assertTrue(sectors.get(0).feet().stream().anyMatch(used::contains));
        assertTrue(sectors.get(1).feet().stream().anyMatch(used::contains));
        var settled=plan.placedSlots(cfg,slots,(a,b)->false,(a,b)->false);
        assertEquals(120,settled.usedBudget());
        assertEquals(Map.of("melee",2,"ranged",1),settled.byRole());
        var report=new WdaBuildReport(UUID.randomUUID(),spec.target(),42,0);
        report.encounter(cfg,plan,116,6,settled);
        report.explicitSites(2,used.stream().map(p->new Cell(p.getX(),p.getY(),p.getZ())).toList());
        var data=report.snapshot(1).getAsJsonObject("encounterBudget");
        assertEquals("encounter_sites",data.get("siteSource").getAsString());
        assertEquals(2,data.get("sectors").getAsInt());
        assertEquals(3,data.getAsJsonArray("placedFeet").size());
        assertEquals(4,data.get("refundedPoints").getAsInt());
    }
    @Test void noFootingAndExhaustedBudgetBothPreserveAllNativeThreats() {
        var spec=pilot();var cfg=spec.encounterBudget().get(4);
        var sectors=LargeEncounterSites.explicit(fort(),spec.encounterSites());
        var plan=EncounterBudget.select(cfg,42,111,6);
        var noFeet=LargeEncounterSites.place(sectors,plan.squadRoles(),(i,p)->false);
        assertTrue(noFeet.isEmpty());
        assertEquals(111,plan.placedSlots(cfg,noFeet,(a,b)->false,(a,b)->false).usedBudget());
        assertTrue(EncounterBudget.select(cfg,42,124,6).squad().isEmpty());
        assertTrue(EncounterBudget.select(cfg,42,500,6).squad().isEmpty());
        assertEquals(4,EncounterBudget.select(cfg,42,0,6).squad().size());
    }
}
