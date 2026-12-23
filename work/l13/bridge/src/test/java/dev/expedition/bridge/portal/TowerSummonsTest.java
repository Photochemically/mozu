package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.BossEncounter.*;
import static dev.expedition.bridge.domain.PocketPopulation.*;
import static dev.expedition.bridge.portal.TowerSummons.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class TowerSummonsTest {
    private static final String CALLER_SMALL="born_in_chaos_v1:bonescaller_not_despawn";

    private static PortalRecord instance(BicPilot pilot) {
        var r=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,pilot.tier,
                new PortalRecord.Site("minecraft:overworld",-5,70,6),71);
        r.selectContent(new DungeonCatalog.Choice(pilot.tier,pilot.spec()));
        return r;
    }

    @Test void v5DarkTowersKeepOrdinaryCallersSeparateFromFinalBossDeath(){
        var other=instance(BicPilot.DARK_TOWER);
        for(int tier=1;tier<=5;tier++){
            var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,tier,
                    new PortalRecord.Site("minecraft:overworld",-5,70,6),71);
            p.selectContent(new DungeonCatalog.Choice(tier,ExternalSiteBatch.dark()));
            assertTrue(callerTower(p));
            assertEquals(tier==5,tower(p));
            assertEquals(tier==5,towerMember(p,0,TOWER_CALLER));
            assertEquals(tier==5,towerMember(p,0,STAGE_TWO));
            assertEquals(tier>=4?BIND:REJECT,TowerSummons.decide(p,p,CALLER_SMALL,BABY));
            assertEquals(tier==5?BIND:REJECT,TowerSummons.decide(p,p,STAGE_TWO,IMP));
            assertEquals(REJECT,TowerSummons.decide(p,other,CALLER_SMALL,BABY));
            assertEquals(REJECT,TowerSummons.decide(other,p,STAGE_TWO,IMP));
            assertEquals(List.of(0,0,0,3,6).get(tier-1),DarkSite.summons(tier));
        }
    }

    @Test void parentsMayNotCrossBetweenTwoTowersOrEnterFromAnUnownedCell() {
        var a=instance(BicPilot.DARK_TOWER);
        var b=instance(BicPilot.DARK_TOWER);
        var other=instance(BicPilot.LOOKOUT);
        for(var parent:List.of(TOWER_CALLER,STAGE_TWO,CALLER_SMALL)) {
            var child=parent.equals(CALLER_SMALL)?BABY:IMP;
            assertEquals(BIND,TowerSummons.decide(a,a,parent,child));
            assertEquals(REJECT,TowerSummons.decide(a,a,parent,child.equals(IMP)?BABY:IMP));
            for(var foreign:Arrays.asList(null,b,other)) {
                assertEquals(REJECT,TowerSummons.decide(a,foreign,parent,child));
                assertEquals(REJECT,TowerSummons.decide(foreign,a,parent,child));
            }
            assertEquals(NATIVE,TowerSummons.decide(null,null,parent,child));
            assertEquals(NATIVE,TowerSummons.decide(other,other,parent,child));
        }
        assertEquals(REJECT,TowerSummons.decide(a,a,CALLER,IMP));
    }

    @Test void theEntireChildMustFitInsideTheReservation() {
        var bounds=new BlockBounds(-4,40,-4,5,45,5);
        var box=new net.minecraft.world.phys.AABB(-4,40,-4,6,46,6);
        assertTrue(TowerSummons.fits(bounds,box));
        for(double delta:new double[]{0.01,-0.01}) {
            assertFalse(TowerSummons.fits(bounds,box.move(delta,0,0)));
            assertFalse(TowerSummons.fits(bounds,box.move(0,delta,0)));
            assertFalse(TowerSummons.fits(bounds,box.move(0,0,delta)));
        }
    }

    @Test void babyMinionsAndImpsShareTheCapButCageBabiesAndStageTwoDoNot() {
        var pop=new PocketPopulation(true);
        var imp=ResourceLocation.parse(IMP);
        var baby=ResourceLocation.parse(BABY);
        var caps=new InstanceRespawnRoster.Caps(20,Map.of(),Map.of(),4);
        var first=UUID.randomUUID();
        pop.add(first,baby,true);
        pop.add(first,baby,true);
        pop.add(UUID.randomUUID(),baby,false);
        pop.add(UUID.randomUUID(),ResourceLocation.parse("born_in_chaos_v1:baby_skeleton"),true);
        pop.add(UUID.randomUUID(),ResourceLocation.parse(STAGE_TWO),true);
        for(int i=0;i<3;i++)pop.add(UUID.randomUUID(),imp,true);
        assertEquals(7,pop.total());
        assertEquals(4,pop.summons());
        for(var id:List.of(imp,baby))assertEquals(Vote.SUMMON_CAP,limit(pop.count(id),caps,5,id,true));
        pop.remove(first);
        assertEquals(Vote.ALLOW,limit(pop.count(baby),caps,5,baby,true));
        var other=new PocketPopulation();
        other.add(first,baby,true);
        assertEquals(0,other.summons());
        assertFalse(managedChild(baby));
    }

    @Test void towerCallerNeverEntersABudgetAndOnlyFinalDeathCounts() {
        var tower=instance(BicPilot.DARK_TOWER);
        assertTrue(towerMember(tower,0,TOWER_CALLER));
        assertTrue(towerMember(tower,0,STAGE_TWO));
        assertFalse(towerMember(tower,1,STAGE_TWO));
        assertFalse(towerMember(tower,0,CALLER));
        assertFalse(towerMember(instance(BicPilot.LOOKOUT),0,TOWER_CALLER));
        assertFalse(EncounterPolicy.reviewedRole("boss",TOWER_CALLER));
        assertTrue(BossPhaseGate.trackedCaller(true,TOWER_CALLER,TOWER_CALLER));
        assertFalse(BossPhaseGate.trackedCaller(false,TOWER_CALLER,TOWER_CALLER));
        assertFalse(BossPhaseGate.trackedCaller(true,TOWER_CALLER,CALLER));
        assertFalse(BossPhaseGate.trackedCaller(true,STAGE_TWO,TOWER_CALLER));
        assertFalse(towerTerminal(TOWER_CALLER,TOWER_CALLER,true,true));
        assertFalse(towerTerminal(TOWER_CALLER,STAGE_TWO,true,false));
        assertFalse(towerTerminal(TOWER_CALLER,STAGE_TWO,false,true));
        assertFalse(towerTerminal(CALLER,STAGE_TWO,true,true));
        assertTrue(towerTerminal(TOWER_CALLER,STAGE_TWO,true,true));
    }

    @Test void oneOffCompletionAndSourceSurviveTheRealPortalCodec() {
        var tower=instance(BicPilot.DARK_TOWER);
        var id=idFor(TOWER_CALLER,0);
        assertEquals(TOWER_ID,id);
        assertEquals(id,encounterIdFromTag(TAG_PREFIX+id));
        assertNotEquals(id,idFor(CALLER,0));
        tower.preparationStarted(BicPilot.DARK_TOWER.target);
        tower.reserve(tower.structureId(),new PortalRecord.Destination("dimdoors:dungeon_pockets",27,
                new BlockBounds(0,0,0,99,127,99),new PortalRecord.Site("dimdoors:dungeon_pockets",6,65,7)));
        tower.generationStarted();
        tower.generationComplete();
        assertTrue(tower.recordBossDefeat(id));
        var saved=new ExpeditionSavedData();
        saved.add(tower);
        var loaded=ExpeditionSavedData.load(saved.save(new CompoundTag())).get(tower.id());
        assertTrue(towerMember(loaded,0,STAGE_TWO));
        assertEquals(PortalRecord.Phase.READY,loaded.phase());
        assertEquals(Set.of(TOWER_ID),loaded.defeatedBosses());
        assertFalse(loaded.recordBossDefeat(id));
        assertTrue(instance(BicPilot.DARK_TOWER).defeatedBosses().isEmpty());
    }
}
