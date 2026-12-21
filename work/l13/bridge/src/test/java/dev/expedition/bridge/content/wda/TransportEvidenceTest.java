package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.TransportEvidence.*;
import static dev.expedition.bridge.content.wda.TransportEvidence.Phase.*;

class TransportEvidenceTest {
    static CompoundTag item(String id,int n){
        var data=new CompoundTag();data.putString("id",id);data.putByte("Count",(byte)n);return data;
    }
    static Manifest load(int slot,CompoundTag tag){
        return Manifest.read(27,i->i==slot?tag:new CompoundTag());
    }
    static Manifest paper(){return load(2,item("minecraft:paper",3));}
    static TransportEvidence transit(Manifest start,Manifest mounted,Manifest end,Manifest landed){
        var probe=new TransportEvidence("a","chest",start);
        probe.record(TRACKED,mounted);probe.record(MOUNTED,end);probe.record(UNLOADING,landed);
        return probe;
    }
    @Test void strictCopiesTrackMetadataAndSlotsEvenWhenTotalsMatch(){
        var stack=item("minecraft:paper",3);var a=load(2,stack);
        stack.putString("custom","private");
        var b=load(2,stack);var c=load(4,stack);
        assertEquals(0,a.changes(paper()));assertEquals(1,a.changes(b));assertEquals(2,b.changes(c));
        var p=transit(a,b,c,paper());
        p.finish(load(2,item("minecraft:paper",2)),true,true,true);
        assertEquals("[1,2,2,1]",p.report().get("changedSlots").toString());
        assertEquals("[3,3,3,3,2]",p.report().get("counts").toString());
        assertFalse(p.report().toString().contains("private"));assertFalse(p.report().toString().contains("paper"));
    }
    @Test void noSilentSkipOrReplay(){
        var p=new TransportEvidence("a","barrel",paper());
        assertThrows(IllegalStateException.class,()->p.record(MOUNTED,paper()));
        assertThrows(IllegalStateException.class,()->p.finish(paper(),true,true,true));
        p.record(TRACKED,paper());p.record(MOUNTED,paper());p.record(UNLOADING,paper());
        p.finish(paper(),true,true,true);
        assertEquals(CHECKED,p.phase());assertTrue(p.report().get("moved").getAsBoolean());
        assertEquals("[0,0,0,0]",p.report().get("changedSlots").toString());
        assertThrows(IllegalStateException.class,()->p.finish(paper(),true,true,true));
    }
    @Test void samePositionIsNotAMove(){
        var p=transit(paper(),paper(),paper(),paper());
        p.finish(paper(),false,false,true);assertFalse(p.report().get("moved").getAsBoolean());
    }
    @Test void duplicateOrDebitChangeCannotPass(){
        for(boolean account:new boolean[]{true,false}){
            var p=transit(paper(),paper(),paper(),paper());
            p.finish(paper(),true,false,account);
            p.fail(Issue.REPLACED);
            assertEquals(ERROR,p.phase());
            assertEquals(account?"SOURCE_OCCUPIED":"ACCOUNT_CHANGED",p.report().get("issue").getAsString());
            assertFalse(p.report().has("moved"));
        }
    }
    @Test void emptyUnsupportedOrOversizedInventoriesAreNotEvidence(){
        assertThrows(IllegalArgumentException.class,()->Manifest.read(54,i->new CompoundTag()));
        assertThrows(IllegalArgumentException.class,()->load(0,item("minecraft:paper",65)));
        assertThrows(IllegalArgumentException.class,()->new TransportEvidence("b","chest",load(0,new CompoundTag())));
        var large=item("minecraft:paper",1);large.putByteArray("nested",new byte[1024*1024]);
        assertThrows(IllegalArgumentException.class,()->load(0,large));
    }
}
