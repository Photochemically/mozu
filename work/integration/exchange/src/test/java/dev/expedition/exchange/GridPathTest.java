package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GridPathTest {
    @Test void wireAndSinglePairOfConnectorsBothLimitExport(){
        var lv=new GridPath(16,16,2048,256,.05);
        assertEquals(new GridPath.Transfer(256,243),lv.send(4096,2048));
        var custom=new GridPath(16,16,50,500,0);
        assertEquals(new GridPath.Transfer(50,50),custom.send(100,100));
    }
    @Test void fullSegmentsAndRemainingLengthAreAdditive(){
        var p=new GridPath(40,16,8192,1024,.025);
        assertEquals(3,p.segments());
        assertEquals(.0625,p.loss(),1e-10);
        assertEquals(new GridPath.Transfer(1024,960),p.send(4096,1024));
        assertEquals(new GridPath.Transfer(16,15),p.send(1024,15));
    }
    @Test void useDifferentRoundingAtSourceAndSink(){
        var p=new GridPath(16,16,8192,1024,.025);
        assertEquals(new GridPath.Transfer(513,500),p.send(1024,500));
        assertEquals(new GridPath.Transfer(1,0),p.send(1,500));
        assertEquals(new GridPath.Transfer(1,1),new GridPath(1,16,8192,1024,.025).send(1,500));
        assertEquals(new GridPath.Transfer(0,0),p.send(5,0));
    }
    @Test void unusablePathsCannotGenerateOrConsumePower(){
        for(var p:new GridPath[]{new GridPath(256,4,256,64,.5),new GridPath(16,16,0,64,0)})
            assertEquals(new GridPath.Transfer(0,0),p.send(100,100));
        assertThrows(IllegalArgumentException.class,()->new GridPath(1,1,100,20,Double.NaN));
        assertThrows(IllegalArgumentException.class,()->new GridPath(1,0,100,20,.015));
    }
}
