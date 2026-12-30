package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopPairTest {
    record Point(Object state,String label){}
    @Test void reciprocalRequestBelongsToOneSessionAndExpires(){
        var request=new WorkshopPair();
        var peer=new String("Alex");
        assertFalse(request.accepts(peer));
        request.invite(peer);
        assertFalse(request.accepts(new String("Alex")));
        for(int i=1;i<1200;i++)request.step();
        assertTrue(request.accepts(peer));
        request.step();assertFalse(request.accepts(peer));
        request.invite(peer);request.reset();assertFalse(request.accepts(peer));
    }
    @Test void duplicatesMergeByDeviceIdentityAndKeepFirstPickedPart(){
        Object a=new String("press"),b=new String("press");
        var first=new Point(a,"first");
        var second=new Point(b,"second");
        var merged=WorkshopPair.combine(List.of(first),List.of(new Point(a,"duplicate"),second),Point::state);
        assertEquals(List.of(first,second),merged);
        assertThrows(UnsupportedOperationException.class,()->merged.add(first));
    }
    @Test void tooManyDistinctPointsLeaveOriginalSelectionsIntact(){
        var group=new ArrayList<Point>();
        for(int i=0;i<8;i++)group.add(new Point(new Object(),"p"));
        assertEquals(8,WorkshopPair.combine(group,List.of(group.get(3)),Point::state).size());
        assertTrue(WorkshopPair.combine(group,List.of(new Point(new Object(),"ninth")),Point::state).isEmpty());
        assertEquals(8,group.size());
    }
    @Test void leavingOneNetworkDoesNotResetTheOtherObserversMeasurements(){
        var idx=new PlantSample.Index();
        var one=new PlantSample();var two=new PlantSample();
        Object device=new Object(),port=new Object(),tank=new Object();
        for(var m:List.of(one,two)){
            m.grid=new GridLoad();
            m.grid.attach(port,0);
            for(var point:List.of(device,port,tank))idx.add(point,m);
        }
        for(var m:idx.lookup(port))m.grid.load(port,true,100,100);
        for(var m:idx.lookup(tank))m.flow.port(true,40,40,100,60);
        for(var key:List.of(device,port,tank))idx.remove(key,one);
        for(var m:idx.lookup(port))m.grid.load(port,false,25,25);
        for(var m:idx.lookup(tank))m.flow.port(true,40,40,60,20);
        for(var m:idx.lookup(device))m.draw(512);
        assertEquals(0,one.used);
        assertEquals(512,two.used);
        assertEquals(40,one.flow.pulled);
        assertEquals(80,two.flow.pulled);
        assertEquals(0,one.grid.pushed);
        assertEquals(25,two.grid.pushed);
        assertEquals(100,two.grid.pulled);
        idx.clear();assertTrue(idx.lookup(port).isEmpty());
    }
}
