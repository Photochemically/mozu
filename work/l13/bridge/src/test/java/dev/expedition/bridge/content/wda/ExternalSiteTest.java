package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSiteTest {
    @Test void exactGatesSaveRoundTripAndPayForRetainedMobsAndWaves() {
        var ledger=new ExpeditionSavedData();
        var ids=new HashSet<String>();
        for(var gate:AcceptanceFixtures.withSiteCases()) {
            assertTrue(ids.add(gate.id()));
            if(!gate.id().startsWith("site_"))continue;
            var choice=gate.choice();
            int tier=choice.tier();
            var spec=choice.content();
            assertTrue(ExternalSiteBatch.candidate(spec));
            assertEquals(spec,DungeonSpecJson.read(spec.id(),DungeonSpecJson.write(spec)));
            var portal=gate.record(new PortalRecord.Site(SourceDimensions.OVERWORLD,ids.size()*16,69,0),gate.defaultSeed());
            ledger.add(portal);
            assertEquals(tier,portal.effectiveTier());
            var cfg=spec.encounterBudget().get(tier);
            if(tier==1){assertNull(cfg);continue;}
            boolean caravan=ExternalLoot.caravan(spec.target());
            boolean well=ExternalLoot.well(spec.target());
            boolean mound=HoundLayout.managed(spec);
            var fleet=FleetSite.selected(spec);
            boolean dark=DarkSite.selected(spec);
            int natives=dark?DarkSite.residents(tier):fleet!=null?fleet.natives(tier):mound?HoundLayout.residents(spec,tier):well?FirewellLayout.residents(spec,tier):caravan?1:0;
            assertEquals(EncounterScale.maxWaves(tier),cfg.reinforcementWaves());
            assertEquals(dark?List.of(3,13,33,60).get(tier-2):fleet==null?List.of(3,7,15,24).get(tier-2)+(caravan||well?2:0)
                    :natives*fleet.cost()+List.of(1,3,9,16).get(tier-2),cfg.battlePoints());
            for(int seed=0;seed<256;seed++) {
                var plan=EncounterBudget.select(cfg,seed,natives,8,"default",choice.snapshot());
                assertEquals(dark?natives*DarkSite.cost(tier):fleet!=null?natives*fleet.cost():mound?natives*2:well?natives*3:caravan?tier:0,plan.pointsDeducted());
                assertTrue(plan.usedBudget()+cfg.reservePoints()<=cfg.battlePoints());
                assertEquals(plan.usedBudget(),plan.pointsDeducted()+plan.mechanicPoints()
                        +plan.squadRoles().stream().mapToInt(r->cfg.role(r).cost()).sum());
                assertFalse(plan.squad().isEmpty());
                assertTrue(plan.squad().size()<=8);
                assertEquals(cfg.leadRole(),plan.squadRoles().get(0));
                assertTrue(plan.squadMechanics().stream().allMatch(m->m.size()<=2));
                assertEquals(tier>=4,plan.squadRoles().contains("elite"));
            }
        }
        assertEquals(60,ledger.records().size());
        var restored=ExpeditionSavedData.load(ledger.save(new CompoundTag()));
        for(var p:ledger.records())assertEquals(p.selection(),restored.get(p.id()).selection());
    }

    @Test void caravanRosterFiltersOnlyTheNoncombatResidentsInHigherTiers() {
        var spec=ExternalSiteBatch.spec(TowerRoutes.CARAVAN);
        var layout=new CaravanLayout(BlockPos.ZERO,Rotation.CLOCKWISE_90);
        var original=List.of(new BicLayout.Spawn(layout.block(4,3,12),"born_in_chaos_v1:zombie_clown_not_despawn"),
                new BicLayout.Spawn(layout.block(6,4,11),"minecraft:item_frame"),
                new BicLayout.Spawn(layout.block(7,1,7),"minecraft:zombie_horse"),
                new BicLayout.Spawn(layout.block(7,1,5),"minecraft:zombie_horse"),
                new BicLayout.Spawn(layout.block(24,3,15),"minecraft:panda"));
        assertTrue(layout.matchesEntities(original));
        for(int tier:spec.tiers()) {
            var kept=original.subList(0,tier==1?5:2);
            assertTrue(layout.matchesEntities(kept,id->EncounterPolicy.keepsTemplateEntity(spec,tier,id)));
            assertFalse(layout.matchesEntities(kept.subList(1,kept.size()),id->EncounterPolicy.keepsTemplateEntity(spec,tier,id)));
        }
    }

    @Test void wellSelectionUsesRotatedOriginalFeetNotChunkArrivalOrder(){
        var spec=ExternalSiteBatch.spec(TowerRoutes.FIREWELL,true);
        for(var rotation:Rotation.values()){
            var layout=new FirewellLayout(new BlockPos(-27,63,16),rotation);
            var original=List.of(layout.block(7,3,5),layout.block(5,2,5),layout.block(4,2,5));
            for(int tier=1;tier<=5;tier++){
                int count=FirewellLayout.residents(spec,tier);
                assertEquals(Math.min(3,tier-1),count);
                assertEquals(3,FirewellLayout.residents(BicPilot.FIREWELL.spec(),tier));
                var kept=original.stream().filter(p->layout.keep(p,count))
                        .map(p->new BicLayout.Spawn(p,FirewellLayout.RESIDENT)).toList();
                assertTrue(layout.matches(kept,count));
                assertFalse(layout.matches(kept,(count+1)%4));
                assertThrows(IllegalStateException.class,()->layout.keep(layout.block(7,3,6),count));
            }
        }
    }

    @Test void exteriorSectorsAlwaysHaveClearFootprintsAwayFromEntrance() {
        for(int[] size:List.of(new int[]{9,9},new int[]{10,10},new int[]{11,11},new int[]{21,21},new int[]{31,32},new int[]{32,31})) {
            var b=new BlockBounds(-300,63,52,-301+size[0],100,51+size[1]);
            var island=new IslandPlan(b,64,8,6,8,IslandPlan.Surface.GRASS);
            var feet=new HashSet<BlockPos>();
            for(var sector:LargeEncounterSites.external(island))for(var pos:sector.feet()) {
                assertTrue(feet.add(pos));
                assertTrue(pos.distSqr(new BlockPos(island.entryX(),64,island.entryZ()))>=144);
                for(var p:BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,0,1))) {
                    assertFalse(b.contains(p.getX(),64,p.getZ()));
                    assertTrue(p.getX()>=island.coreMinX() && p.getZ()>=island.coreMinZ()
                            && p.getX()<=island.coreMaxX() && p.getZ()<=island.coreMaxZ());
                }
            }
            assertEquals(8,feet.size());
        }
    }
}
