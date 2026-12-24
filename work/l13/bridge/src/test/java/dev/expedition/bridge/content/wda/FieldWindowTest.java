package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.IslandCursor.Chunk;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldWindowTest {
    static final class Remote implements TerrainChunkWindow.Access {
        Set<Chunk> held=new HashSet<>(),warm=new HashSet<>();
        int requests;
        public void request(Chunk c){held.add(c);requests++;}
        public boolean loaded(Chunk c){return held.contains(c)&&warm.contains(c);}
        public void release(Chunk c){assertTrue(held.remove(c));}
    }

    @Test void bothFailedFootprintsRequireEveryChunkAndHoldThroughJobClaim(){
        for(var b:List.of(new BlockBounds(320,44,698,327,49,706),new BlockBounds(286,47,218,294,54,227))){
            var access=new Remote();
            var group=FieldWindow.tiles(b);
            try(var window=new FieldWindow(access)){
                assertFalse(window.ready(group,0));
                access.warm.addAll(group.subList(1,group.size()));
                assertFalse(window.ready(group,1));
                access.warm.add(group.get(0));
                assertTrue(window.ready(group,2));
                assertTrue(window.ready(group,24));
                assertEquals(2*group.size(),access.requests);
                assertEquals(group.size(),access.held.size());
                assertEquals(2,window.waits());
                assertEquals(group.size(),window.cold());
            }
            assertTrue(access.held.isEmpty());
        }
    }

    @Test void pubScanCoversColdNegativeAndPositiveChunksOnceAndFitsWholePlots(){
        for(int x0:new int[]{-303,721}){
            var access=new Remote();
            var area=new BlockBounds(x0,62,209,x0+78,62,311);
            var all=FieldWindow.tiles(area);
            var seen=new HashSet<Integer>();
            var survey=new GrassSurvey(79,103);
            try(var window=new FieldWindow(access)){
                for(int i=0;i<all.size();i+=FieldWindow.LIMIT){
                    var group=all.subList(i,Math.min(i+FieldWindow.LIMIT,all.size()));
                    assertFalse(window.ready(group,0));
                    access.warm.addAll(group);
                    assertTrue(window.ready(group,1));
                    for(var tile:group)FieldWindow.scan(area,tile,(x,z)->{
                        assertTrue(access.loaded(new Chunk(x>>4,z>>4)));
                        int dx=x-x0,dz=z-209;
                        assertTrue(seen.add(dz*79+dx));
                        if(Math.hypot(Math.max(0,Math.abs(dx-39)-34),Math.max(0,Math.abs(dz-51)-46))<=6)
                            survey.sample(dx,dz,true);
                    });
                    window.close();
                    assertTrue(access.held.isEmpty());
                }
            }
            assertEquals(79*103,seen.size());
            survey.exclude(13,13,53,77,3);
            var result=survey.plan(1,20261104,FieldTemplates.graves(1,true));
            assertEquals(8125,result.ground());
            assertTrue(result.usable()>0);
            assertTrue(result.chancePerTenThousand()>0);
            // A healthy survey can still miss. Keep a second fixture with a zero first roll.
            assertTrue(result.plots().isEmpty());
            var allowed=FieldTemplates.graves(2,true).stream().filter(f->!f.name().equals("grave_2_dling")).toList();
            var hit=survey.plan(2,20263778L,allowed);
            assertEquals(1,hit.plots().size());
            assertEquals("grave_somfunambulist",hit.plots().get(0).site().name());
        }
    }

    @Test void timeoutDoesNotCountUnknownColumnsAsBlockedAndAlwaysReleases(){
        var access=new Remote();
        var group=FieldWindow.tiles(new BlockBounds(15,1,15,32,8,26));
        assertEquals(6,group.size());
        try(var window=new FieldWindow(access)){
            for(int t=0;t<FieldWindow.MAX_WAITS;t++)assertFalse(window.ready(group,t));
            assertThrows(IllegalStateException.class,()->window.ready(group,201));
        }
        assertTrue(access.held.isEmpty());
    }

    @Test void controlsUseTheActualCareerAndARealZeroDrawWithoutBypassingRules(){
        var fixtures=dev.expedition.bridge.diagnostics.AcceptanceFixtures.withSiteCases();
        var abbey=fixtures.stream().filter(f->f.id().equals("recheck_abbey_electrician")).findFirst().orElseThrow();
        assertEquals("dungeons_arise:monastery",abbey.choice().content().target());
        assertEquals(NaturalEntryPlan.Type.CHERRY,abbey.door());
        assertEquals("electrician",abbey.choice().field());
        assertEquals("electrician",FieldEdition.job(abbey.defaultSeed()));
        assertEquals("desert_electrician",FieldTemplates.house(abbey.choice().field(),abbey.defaultSeed()).id());
        var pub=fixtures.stream().filter(f->f.id().equals("recheck_pub_grave")).findFirst().orElseThrow();
        assertEquals(NaturalEntryPlan.Type.OAK,pub.door());
        assertEquals("dungeons_arise:greenwood_pub",pub.choice().content().target());
        assertEquals(0,new Random(pub.defaultSeed()^0x47524156454cL).nextInt(10000));
        var empty=new GrassSurvey(16,16);
        empty.sample(0,0,false);
        assertTrue(empty.plan(2,pub.defaultSeed(),FieldTemplates.graves(2,true)).plots().isEmpty());
    }

    @Test void allCareerAndMemorialOrientationsFitBound(){
        for(var site:FieldTemplates.ALL.values())for(int x=-16;x<0;x++)for(int z=-16;z<0;z++)
            assertTrue(FieldWindow.tiles(new BlockBounds(x,0,z,x+site.width()-1,1,z+site.depth()-1)).size()<=FieldWindow.LIMIT);
    }
}
