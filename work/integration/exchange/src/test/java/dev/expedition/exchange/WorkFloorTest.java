package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.WorkFloor.Tool.*;
import static dev.expedition.exchange.WorkFloor.Power.*;
import static dev.expedition.exchange.WorkFloor.Level.*;

class WorkFloorTest {
    static final At origin=new At(0,0,0);
    static Node block(String id){return new Node(id,TURNING,0,"");}
    static Node basin(int heat){return new Node(BASIN,UNKNOWN,heat,"");}
    static WorkFloor floor(Map<At,Node> blocks){return new WorkFloor(blocks,Set.of());}

    @Test void itemInPackIsNotAPlacedStation(){
        var f=new WorkFloor(Map.of(origin,block(LOOM)),Set.of(BENCH,MIXER,RAM));
        assertEquals(PLACE,f.site(TABLE).level());
        assertEquals(FIND,f.site(ARC_FURNACE).level());
        assertEquals(READY,f.site(WEAVE).level());
        assertEquals(Set.of(LOOM),f.equipment());
        assertNull(f.site(TABLE).pos());
    }
    @Test void sameColumnAndHeatMatter(){
        for(int dx=-1;dx<=1;dx++)for(int dy=1;dy<=3;dy++)for(int h=0;h<=2;h++)for(var power:Power.values()){
            var f=floor(Map.of(origin,new Node(MIXER,power,0,""),new At(dx,-dy,0),basin(h)));
            boolean aligned=dx==0 && dy==2 && power==TURNING;
            assertEquals(aligned && h>=1,f.site(HEAT).level()==READY);
            assertEquals(aligned && h>=2,f.site(SUPER).level()==READY);
            assertEquals(aligned && h>=1,f.equipment().contains(MIXER));
        }
    }
    @Test void fartherLiveStationBeatsIdleOrMisalignedOne(){
        var far=new At(-4,2,2);
        var other=new At(3,1,0);
        var f=floor(Map.of(origin,block(MIXER),far,block(MIXER),far.down(2),basin(2),other,block(MIXER),other.down(2),basin(1)));
        assertEquals(far,f.site(SUPER).pos());
        assertEquals(other,f.site(HEAT).pos());
        assertEquals("西4南2上2",far.directions());
        assertEquals("脚下",origin.directions());
    }
    @Test void pressingAndCompactingAreDifferentOperations(){
        for(String base:List.of(BASIN,DEPOT,BELT,BENCH)){
            var f=floor(Map.of(origin,block(RAM),origin.down(2),block(base)));
            assertEquals(base.equals(BASIN),f.site(COMPACT).level()==READY);
            assertEquals(base.equals(DEPOT)||base.equals(BELT),f.site(Tool.PRESS).level()==READY);
        }
    }
    @Test void fillRequiresPlatformAndWorkingPressButNeverPromisesLava(){
        var press=new At(2,0,0);
        var parts=new HashMap<At,Node>();
        parts.put(origin,block(SPOUT));
        parts.put(origin.down(2),block(DEPOT));
        parts.put(press,block(RAM));
        assertEquals(ADJUST,floor(parts).site(FILL).level());
        parts.put(press.down(2),block(BELT));
        var result=floor(parts).site(FILL);
        assertEquals(VERIFY,result.level());
        assertTrue(result.reason().contains("500 mB"));
        assertTrue(result.reason().contains("东2"));
    }
    @Test void gridsMustHaveNineParallelPoweredBlocks(){
        var map=new HashMap<At,Node>();
        for(String side:List.of("east","north")){
            map.clear();
            for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)
                map.put(side.equals("east")?new At(0,i,j):new At(j,i,0),new Node(CRAFTER,TURNING,0,side));
            assertEquals(VERIFY,floor(map).site(GRID).level());
            assertEquals(origin,floor(map).site(GRID).pos());
            map.put(origin,new Node(CRAFTER,TURNING,0,"west"));
            assertEquals(ADJUST,floor(map).site(GRID).level());
            map.put(origin,new Node(CRAFTER,STOPPED,0,side));
            assertEquals(ADJUST,floor(map).site(GRID).level());
            map.remove(origin);
            assertEquals(ADJUST,floor(map).site(GRID).level());
        }
    }
    @Test void everyKnownPathHasAnExplicitTool(){
        for(var m:MasterCraft.values())assertNotNull(Tool.craft(m));
        for(var s:List.of("超级加热搅拌","加热搅拌","工作盆辊压","高炉","熔炉","电弧炉"))assertNotNull(Tool.machine(s));
        assertThrows(IllegalArgumentException.class,()->Tool.machine("unmapped"));
        var f=floor(Map.of(origin,block(ARC),new At(0,1,0),block(OVEN),new At(0,-1,0),block(FURNACE)));
        for(var t:List.of(SMELT,BLAST,ARC_FURNACE))assertEquals(VERIFY,f.site(t).level());
    }
    @Test void deterministicEvenWhenBlockVisitOrderIsReversed(){
        var a=new At(-1,0,0);
        var b=new At(1,0,0);
        for(int i=0;i<10;i++){
            var options=new LinkedHashMap<At,Node>();
            options.put(i%2==0?a:b,block(BENCH));
            options.put(i%2==0?b:a,block(BENCH));
            assertEquals(a,floor(options).site(TABLE).pos());
        }
    }
}
