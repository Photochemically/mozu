package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.Weaves.*;
import static dev.expedition.exchange.Weaves.Quality.*;
import static dev.expedition.exchange.SilentPartsTest.*;
import static dev.expedition.exchange.RepairPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class FinishingTest {
    private static final Job NORMAL=new Job(65,false,false,50,100);
    private static Part graded(String token,Quality value) {
        var p=Part.read(token);
        return new Part(p.slot(),p.mat(),value);
    }
    @Test void ordinaryHeatedAndPrecisionGiveThreeDistinctOutcomes() throws Exception {
        var table=rules();
        for(var g:List.of(NONE,C,A,SS,MAX)) {
            var tool=tool().swap(graded("tip/rose_tip",g)).swap(graded("coating/azure_electrum_finish",g));
            var plate=armor().swap(graded("lining/crimson_steel_finish",g)).swap(graded("coating/tyrian_steel_finish",g));
            assertEquals(14+Math.min(4,g.points*2),table.chance(tool,NORMAL));
            assertEquals(18+Math.min(4,g.points*2),table.reduction(plate,Effect.HEAT));
            assertEquals(0,table.reduction(plate,Effect.COLD));
        }
    }
    @Test void gradeBandsAreBoundedForEveryExistingRule() throws Exception {
        assertArrayEquals(new int[]{0,1,1,1,2,2,3,3,4,4},Arrays.stream(Quality.values()).mapToInt(g->g.points).toArray());
        for(var r:rules().rules())for(var g:Quality.values()) {
            var base=equipped(r.effect().tool);
            for(var part:r.parts())base=base.swap(new Part(part.slot(),part.mat(),g));
            assertEquals(r.rate()+Math.min(4,g.points*r.parts().size()),base.rate(r));
            assertTrue(base.rate(r)<=(r.effect().tool?MAX_WORK:MAX_GUARD));
        }
        assertEquals(0,Weaves.wear(1,24,23));
        assertEquals(1,Weaves.wear(1,24,24));
        assertEquals(71,Weaves.damage(100,29),0.001f);
    }
    @Test void lowestGradeWinsAndCannotMigrateAcrossReplacements() throws Exception {
        assertEquals(C,Quality.lower(MAX,C));
        assertEquals(NONE,Quality.lower(NONE,A));
        var high=tool("tip/rose_tip").swap(graded("main/dark_metal",MAX));
        assertEquals(8,rules().chance(high,NORMAL));
        var replaced=high.swap(graded("tip/rose_tip",A)).swap(Part.read("tip/rift_tip"));
        assertEquals(NONE,replaced.grade(Slot.tip));
        assertEquals(MAX,replaced.grade(Slot.main));
        assertEquals(0,rules().chance(replaced,NORMAL));
        assertThrows(IllegalArgumentException.class,()->new Layout(true,Map.of(),Map.of(Slot.main,MAX)));
    }
    @Test void bagOffersUsefulSameMaterialUpgradesOnly() throws Exception {
        var old=tool("tip/rose_tip");
        var choices=Set.of(graded("tip/rose_tip",C),graded("tip/rose_tip",A));
        var options=PartGuide.options(rules(),old,NORMAL,choices);
        assertEquals(1,options.size());
        assertEquals(A,options.get(0).result().grade(Slot.tip));
        assertTrue(PartGuide.options(rules(),options.get(0).result(),NORMAL,choices).isEmpty());
        var pair=PartGuide.options(rules(),old,NORMAL,Set.of(graded("tip/rose_tip",C),
                graded("coating/azure_electrum_finish",MAX))).get(0);
        assertEquals(1,pair.needed().size());
        assertEquals(Slot.coating,pair.needed().get(0).slot());
        assertEquals(18,pair.result().rate(pair.rule()));
    }
    @Test void surplusQualityStaysInTheBagAndOnlyTheActiveRuleCounts() throws Exception {
        var table=rules();
        var owned=tool().swap(graded("tip/rose_tip",SS));
        var pick=PartGuide.options(table,owned,NORMAL,Set.of(graded("coating/azure_electrum_finish",C),
            graded("coating/azure_electrum_finish",MAX))).get(0);
        assertEquals(List.of(graded("coating/azure_electrum_finish",C)),pick.needed());
        assertEquals("此处每 1000 次有效判定预计少耗 180 点基础耐久，其中品质贡献 40 点。",PartGuide.savings(table,pick.result(),NORMAL));
        assertEquals("此处每 1000 次有效判定预计少耗 0 点基础耐久。",PartGuide.savings(table,tool().swap(graded("binding/steelwoven_fiber",MAX)),NORMAL));
        var lining=armor().swap(graded("lining/crimson_steel_finish",A));
        var coating=armor().swap(graded("coating/tyrian_steel_finish",MAX));
        var separate=new Worn(Map.of(1,lining,2,coating));
        assertEquals(12,separate.protection(table,Effect.HEAT));
        assertEquals(22,separate.replace(2,lining.swap(graded("coating/tyrian_steel_finish",MAX))).protection(table,Effect.HEAT));
    }
    @Test void anvilRoundsOnceAndRecommendsAnExactSplit() {
        var plan=estimate(15,64,49,0,1f,.1f,0);
        assertEquals(new Quote(3,15,0),plan.anvil());
        assertNull(plan.quick());
        assertNull(plan.best(2));
        assertEquals(plan.anvil(),plan.best(3));
        assertEquals(new Quote(2,13,7),estimate(13,2,10,5,1,1,1).anvil());
    }
    @Test void looseRecipeAppliesBothEfficienciesAndUsesAtMostEightSlots() {
        var p=estimate(125,64,10,10,1.5f,2,.5f);
        assertEquals(new Quote(5,125,25),p.anvil());
        assertEquals(new Quote(8,90,0),p.quick());
        assertEquals(p.quick(),p.best(4));
        assertEquals(p.anvil(),p.best(5));
        assertEquals(new Quote(39,39,0),estimate(500,64,1,1,1,1,1).anvil());
        assertEquals(new Quote(2,1,0),estimate(20,3,1,1,.5f,1,1).quick());
    }
    @Test void invalidOrDisabledRoutesNeverProduceFreeRepairs() {
        for(float factor:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertEquals(new RepairPlan(null,null),estimate(50,8,10,10,factor,1,1));
            assertEquals(new RepairPlan(null,null),estimate(50,8,10,10,1,factor,factor));
        }
        assertNull(estimate(12,1,0,Integer.MAX_VALUE,1,1,1e-11f).quick());
        assertNull(estimate(12,65,2,3,1,1,1).best(39));
        assertNull(estimate(0,1,2,3,1,1,1).best(39));
        assertNull(estimate(12,1,0,0,1,1,1).best(39));
    }
    @Test void gradeComparisonUsesTheOfferedSplitAndClipsAtMissingDurability() {
        var upgraded=estimate(30,12,24,10,1,1,1);
        var ordinary=estimate(30,upgraded.anvil().units(),18,6,1,1,1);
        assertEquals("（普通料同效）",RepairPlan.compare(upgraded.anvil(),ordinary.anvil()));
        ordinary=estimate(30,upgraded.quick().units(),18,6,1,1,1);
        assertEquals("（比普通料多修 12）",RepairPlan.compare(upgraded.quick(),ordinary.quick()));
        assertEquals("",RepairPlan.compare(upgraded.quick(),null));
        assertEquals("",RepairPlan.compare(upgraded.quick(),new Quote(4,30,0)));
        assertEquals("（普通料多修 12）",RepairPlan.compare(ordinary.quick(),upgraded.quick()));
    }
    @Test void usableRestoreFirstThenPreserveGradedAndHighTierStock() {
        var common=new Rank(new Quote(2,50,4),2,NONE);
        var rich=new Rank(new Quote(1,50,0),2,A);
        assertTrue(PREFERENCE.compare(common,rich)<0);
        assertTrue(PREFERENCE.compare(common,new Rank(rich.ready(),3,NONE))<0);
        assertTrue(PREFERENCE.compare(new Rank(new Quote(1,51,0),3,MAX),common)<0);
        assertTrue(PREFERENCE.compare(new Rank(null,0,NONE),rich)>0);
    }
}
