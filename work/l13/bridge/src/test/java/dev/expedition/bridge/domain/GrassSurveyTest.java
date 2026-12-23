package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class GrassSurveyTest {
    private GrassSurvey survey(int n,int strip) {
        var s=new GrassSurvey(n,n);
        for(int x=0;x<n;x++)for(int z=0;z<n;z++)s.sample(x,z,x<strip);
        return s;
    }
    @Test void chanceDependsOnlyOnUsableGrass(){
        assertEquals(5000,GrassSurvey.chance(400,200));
        assertEquals(5000,GrassSurvey.chance(40000,20000));
        assertEquals(0,GrassSurvey.chance(0,0));
        assertEquals(9000,GrassSurvey.chance(1,1));
        assertEquals(0,survey(100,6).usable());
        assertEquals(700,survey(100,7).usable());
        assertEquals(5000,survey(100,50).usable());
        assertEquals(10000,survey(100,100).usable());
    }
    @Test void impossibleAndFragmentedLandAlwaysSkips(){
        var s=survey(40,40);
        for(int x=6;x<40;x+=7)s.exclude(x,0,1,40,0);
        assertEquals(0,s.usable());
        for(int i=0;i<40;i++)assertTrue(s.plan(5,i,FieldTemplates.graves(5)).plots().isEmpty());
        var full=survey(8,8);
        var large=FieldTemplates.ALL.get("grave_rotborne").footprint();
        for(int i=0;i<40;i++){
            var denied=full.plan(5,i,List.of(large));
            assertTrue(denied.plots().isEmpty());
            assertEquals(0,denied.chancePerTenThousand());
        }
    }
    @Test void onlyCurrentlyAffordableCompleteGroundCounts(){
        assertEquals(49,survey(7,7).plan(1,32,FieldTemplates.graves(1)).usable());
        // somfunambulist (7x7, no animals) remains an option above tier I.
        assertEquals(49,survey(7,7).plan(2,32,FieldTemplates.graves(2)).usable());
        var largeOnly=FieldTemplates.graves(2).stream().filter(f->!f.name().equals("grave_somfunambulist")).toList();
        assertFalse(largeOnly.isEmpty());
        assertEquals(0,survey(7,7).plan(2,32,largeOnly).usable());
        assertEquals(0,survey(20,20).plan(2,32,List.of(new GrassSurvey.Footprint("cost",8,8,2,3))).usable());
        var shapes=List.of(new GrassSurvey.Footprint("wide",9,7,1,1),
                new GrassSurvey.Footprint("tall",7,9,1,1),new GrassSurvey.Footprint("large",9,9,1,1));
        var cross=survey(9,9);
        cross.exclude(7,7,2,2,0);
        assertEquals(77,cross.plan(1,5,shapes).usable());
    }
    @Test void intactFlanksFitRotborneWithoutGrowingTheIslandOrClosingTheWalk(){
        var grave=FieldTemplates.ALL.get("grave_rotborne").footprint();
        for(boolean clear:List.of(true,false)){
            var s=survey(62,62);
            if(!clear)for(int z:new int[]{12,49})s.exclude(16,z,1,1,0);
            s.protectWalk(13,13,36,36);
            s.exclude(13,13,36,36,1);
            var r=s.plan(4,23,List.of(grave));
            assertEquals(clear?2*36*12:0,r.usable());
        }
    }
    @Test void noOverlapNoDuplicateAndNoOutOfTierFixedStock(){
        var seen=new HashSet<String>();int triples=0;
        for(int tier=1;tier<=5;tier++)for(int seed=0;seed<200;seed++){
            var a=survey(39,36);var b=survey(39,36);
            a.exclude(12,13,4,3,2);b.exclude(12,13,4,3,2);
            var sites=FieldTemplates.graves(tier);
            var planned=a.plan(tier,seed,sites);
            var reversed=new ArrayList<>(sites);Collections.reverse(reversed);
            assertEquals(planned,b.plan(tier,seed,reversed));
            var plots=planned.plots();
            if(plots.size()==3)triples++;
            assertTrue(plots.size()<=3);
            assertTrue(plots.stream().mapToInt(p->p.site().cost()).sum()<=GrassSurvey.allowance(tier));
            for(var p:plots) {
                var s=p.site();seen.add(s.name());
                assertTrue(s.minTier()<=tier);
                assertTrue(p.x()+s.width()<=36 && p.z()+s.depth()<=39);
                assertTrue(p.x()+s.width()<=10 || p.z()+s.depth()<=11 || p.x()>=18 || p.z()>=18);
                if(tier>1)assertFalse(FieldTemplates.ANIMALS.contains(s.name()));
                if(tier<5)assertNotEquals("grave_tem_187",s.name());
                for(var q:plots)if(p!=q){
                    assertNotEquals(s.name(),q.site().name());
                    assertTrue(q.x()>=p.x()+s.width()+3||p.x()>=q.x()+q.site().width()+3
                            ||q.z()>=p.z()+s.depth()+3||p.z()>=q.z()+q.site().depth()+3);
                }
            }
        }
        assertEquals(19,seen.size());
        assertTrue(triples>0);
    }
}
