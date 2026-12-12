package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class NaturalEntryPlanTest {
    @Test void approvedDefaultsProduceOneOrTwoUnbiasedAttempts() {
        var policy=NaturalEntryPlan.Policy.defaults();assertEquals(12,policy.regionChunks());assertEquals(48,policy.minDistance());
        var plan=new NaturalEntryPlan(42,policy);int two=0;
        for(int x=-5000;x<5000;x++) {int count=plan.region(x,13).size();assertTrue(count==1 || count==2);if(count==2)two++;}
        assertTrue(two>4800 && two<5200,"Equal one/two proposal distribution");
    }
    @Test void exactTypeWeightIntervalsMatchApprovedPercentages() {
        var weights=NaturalEntryPlan.Policy.defaults().weights();int[] counts=new int[7];
        for(int i=0;i<1000;i++)counts[NaturalEntryPlan.choose(weights,i).ordinal()]++;
        assertArrayEquals(new int[]{150,300,300,150,50,25,25},counts);
        assertThrows(IllegalArgumentException.class,()->NaturalEntryPlan.choose(weights,1000));
    }
    @Test void negativeCoordinatesAndChunkEdgesRemainInsideTheirRegion() {
        var plan=new NaturalEntryPlan(917,NaturalEntryPlan.Policy.defaults());
        for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(var c:plan.region(x,z)) {
            assertEquals(x,Math.floorDiv(c.chunkX(),12));assertEquals(z,Math.floorDiv(c.chunkZ(),12));
            assertTrue(Math.floorMod(c.x(),16)>=2 && Math.floorMod(c.x(),16)<=13);
            assertTrue(Math.floorMod(c.z(),16)>=2 && Math.floorMod(c.z(),16)<=13);
            assertTrue(plan.chunk(c.chunkX(),c.chunkZ()).contains(c));
        }
    }
    @Test void loadingOrderDoesNotChangeSurvivorsAndNeighborRegionsRespectDistance() {
        var plan=new NaturalEntryPlan(351,NaturalEntryPlan.Policy.defaults());var candidates=new ArrayList<NaturalEntryPlan.Candidate>();
        for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)candidates.addAll(plan.region(x,z));
        var first=candidates.stream().filter(plan::survivesSpacing).toList();Collections.shuffle(candidates,new Random(7));
        assertEquals(new HashSet<>(first),new HashSet<>(candidates.stream().filter(plan::survivesSpacing).toList()));
        assertTrue(first.size()<candidates.size(),"Exercise real spacing rejections");
        for(int i=0;i<first.size();i++)for(int j=i+1;j<first.size();j++) {
            var a=first.get(i);var b=first.get(j);assertFalse(NaturalEntryPlan.tooClose(a.x(),a.z(),b.x(),b.z(),48));
        }
    }
    @Test void typeWeightsDoNotMoveProposalsOrChangeSpacingPriorities() {
        var original=new NaturalEntryPlan(71,NaturalEntryPlan.Policy.defaults());
        var onlyGold=new NaturalEntryPlan(71,new NaturalEntryPlan.Policy(12,1,2,48,List.of(0,0,0,0,0,1,0)));
        for(int x=-10;x<10;x++) {
            var a=original.region(x,3);var b=onlyGold.region(x,3);assertEquals(a.size(),b.size());
            for(int i=0;i<a.size();i++) {
                assertEquals(a.get(i).id(),b.get(i).id());assertEquals(a.get(i).x(),b.get(i).x());assertEquals(a.get(i).z(),b.get(i).z());
                assertEquals(a.get(i).priority(),b.get(i).priority());assertEquals(NaturalEntryPlan.Type.GOLD,b.get(i).type());
            }
        }
    }
    @Test void spacingBoundaryAndLargeCoordinatesDoNotOverflow() {
        assertFalse(NaturalEntryPlan.tooClose(0,0,48,0,48));assertTrue(NaturalEntryPlan.tooClose(0,0,47,0,48));
        assertFalse(NaturalEntryPlan.tooClose(Integer.MIN_VALUE,0,Integer.MAX_VALUE,0,48));
        var plan=new NaturalEntryPlan(3,NaturalEntryPlan.Policy.defaults());
        assertEquals(plan.region(-156250,156250),new NaturalEntryPlan(3,NaturalEntryPlan.Policy.defaults()).region(-156250,156250));
    }
    @Test void invalidOrEmptyPoliciesCannotActivate() {
        assertThrows(IllegalArgumentException.class,()->new NaturalEntryPlan.Policy(12,2,1,48,List.of(1,1,1,1,1,1,1)));
        assertThrows(IllegalArgumentException.class,()->new NaturalEntryPlan.Policy(12,1,2,48,List.of(0,0,0,0,0,0,0)));
    }
    @Test void overworldLayoutStaysByteIdenticalAcrossTheDimensionAwareConstructor() {
        var legacy=new NaturalEntryPlan(71,NaturalEntryPlan.Policy.defaults());
        var aware=new NaturalEntryPlan(71,NaturalEntryPlan.Policy.defaults(),"minecraft:overworld");
        for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++) {
            assertEquals(legacy.region(x,z),aware.region(x,z));
        }
    }
    @Test void overworldCandidatesCarryOverworldDimensionAndStandardDoors() {
        var plan=new NaturalEntryPlan(9,NaturalEntryPlan.Policy.defaults());
        for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++)for(var c:plan.region(x,z)) {
            assertEquals("minecraft:overworld",c.dimension());
            assertNotNull(c.type());
            assertEquals(DimensionDoorProfile.Door.values()[c.type().ordinal()],c.door());
        }
    }
    @Test void netherAndEndDeriveDifferentLayoutsFromTheSameSeed() {
        var policy=NaturalEntryPlan.Policy.defaults();
        var overworld=new NaturalEntryPlan(51,policy);
        var nether=new NaturalEntryPlan(51,policy,"minecraft:the_nether");
        var end=new NaturalEntryPlan(51,policy,"minecraft:the_end");
        var o=overworld.region(2,-3);var n=nether.region(2,-3);var e=end.region(2,-3);
        assertNotEquals(o,n,"nether layout must not reuse overworld proposals");
        assertNotEquals(o,e,"end layout must not reuse overworld proposals");
        assertNotEquals(n,e,"nether and end layouts must differ");
        for(var c:java.util.stream.Stream.concat(n.stream(),e.stream()).toList()) {
            assertTrue(c.dimension().equals("minecraft:the_nether")||c.dimension().equals("minecraft:the_end"));
        }
    }
    @Test void exclusiveDoorsOccupyOnlyWeightSlotZeroWithTheirRegisteredTypes() {
        var policy=NaturalEntryPlan.Policy.defaults();
        var nether=new NaturalEntryPlan(51,policy,"minecraft:the_nether");
        var end=new NaturalEntryPlan(51,policy,"minecraft:the_end");
        int ember=0,echo=0,total=0;
        for(int x=-20;x<=20;x++)for(int z=-20;z<=20;z++) {
            for(var c:nether.region(x,z)) {
                total++;
                if(c.door()==DimensionDoorProfile.Door.EMBER){ember++;assertEquals(NaturalEntryPlan.Type.EMBER,c.type());}
                else assertNotNull(c.type());
            }
            for(var c:end.region(x,z)) {
                if(c.door()==DimensionDoorProfile.Door.ECHO){echo++;assertEquals(NaturalEntryPlan.Type.ECHO,c.type());}
                else assertNotNull(c.type());
            }
        }
        assertTrue(ember>0,"ember candidates appear");assertTrue(echo>0,"echo candidates appear");
        assertTrue(total>0);
    }
    @Test void perDimensionSpacingIsDeterministicAndRejectsForeignCandidates() {
        var policy=NaturalEntryPlan.Policy.defaults();
        var plan=new NaturalEntryPlan(51,policy,"minecraft:the_nether");
        var foreign=new NaturalEntryPlan(51,policy);
        var candidate=plan.region(0,0).get(0);
        // Spacing may legitimately accept or reject this candidate; it must be deterministic and never accept foreign ones.
        assertEquals(plan.survivesSpacing(candidate),new NaturalEntryPlan(51,policy,"minecraft:the_nether").survivesSpacing(candidate));
        var foreignCandidate=foreign.region(0,0).get(0);
        assertThrows(IllegalArgumentException.class,()->plan.survivesSpacing(foreignCandidate));
    }
    @Test void pinnedWeightsAlsoControlNonOverworldDraws() {
        for(var dimension:List.of(SourceDimensions.NETHER,SourceDimensions.END)) {
            var onlyGold=new NaturalEntryPlan(9,new NaturalEntryPlan.Policy(12,1,2,48,List.of(0,0,0,0,0,1,0)),dimension);
            for(int x=-4;x<=4;x++)for(var c:onlyGold.region(x,1))assertEquals(NaturalEntryPlan.Type.GOLD,c.type());
        }
    }
}
