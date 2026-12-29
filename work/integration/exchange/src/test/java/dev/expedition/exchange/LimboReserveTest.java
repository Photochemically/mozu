package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboTide.Kind.*;
import static dev.expedition.exchange.LimboTide.PERIOD;
import static dev.expedition.exchange.LimboReserve.Source.*;
import static dev.expedition.exchange.LimboReserve.Status.*;
import static dev.expedition.exchange.LimboReserve.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboReserveTest {
    private static CompoundTag ledger(){
        var tag=new CompoundTag();
        assertTrue(LimboTide.collect(tag,KNOCK));
        assertTrue(LimboTide.collect(tag,MIRROR));
        return tag;
    }
    @Test void firstRelicEnablesItsOwnChannelOnlyAndIsNeverSpent(){
        var t=new CompoundTag();
        assertEquals(NEED_RELIC,status(t,KNOCK,100));
        assertEquals(0,gain(t,KNOCK,100,SILT));assertFalse(spend(t,100));
        LimboTide.collect(t,KNOCK);
        assertEquals(NEED_RELIC,status(t,MIRROR,100));
        assertEquals(1,gain(t,KNOCK,100,HUNT));
        assertTrue(spend(t,100));assertFalse(spend(t,100));
        assertTrue(KNOCK.earned(LimboTide.read(t)));assertFalse(MIRROR.earned(LimboTide.read(t)));
        assertEquals(0,gain(t,KNOCK,101,EYE));
    }
    @Test void sharedCooldownSurvivesSpendAndReloadButDoesNotLeakAcrossPlayers(){
        for(var a:Source.values())for(var b:Source.values()){
            var t=ledger();var peer=t.copy();
            assertEquals(a==EYE?2:1,gain(t,KNOCK,PERIOD+600,a));
            assertTrue(spend(t,PERIOD+600));
            var reload=t.copy();
            assertEquals(COLLECTED,status(reload,MIRROR,2*PERIOD-1));
            assertEquals(0,gain(reload,MIRROR,2*PERIOD-1,b));
            assertTrue(gain(peer,MIRROR,2*PERIOD-1,b)>0);
            assertTrue(gain(reload,MIRROR,2*PERIOD,b)>0);
            assertEquals(2,read(reload).last());
        }
    }
    @Test void overflowIsClippedAndDoesNotRetainABacklog(){
        var t=ledger();
        assertEquals(2,gain(t,KNOCK,0,EYE));
        assertEquals(1,gain(t,KNOCK,PERIOD,SILT));
        assertEquals(1,gain(t,MIRROR,2*PERIOD,EYE));
        assertEquals(CAP,read(t).stock());
        assertEquals(FULL,status(t,KNOCK,3*PERIOD));
        assertEquals(0,gain(t,KNOCK,3*PERIOD,HUNT));
        assertEquals(2,read(t).last());
        for(int i=0;i<CAP;i++)assertTrue(spend(t,3*PERIOD));
        assertFalse(spend(t,3*PERIOD));assertEquals(0,read(t).stock());
        assertEquals(1,gain(t,MIRROR,3*PERIOD,SILT));
    }
    @Test void repeatedSpendingAndHarvestDoNotChangeOtherLedgers(){
        var t=ledger();
        t.putLong(LimboRecord.KEY,-1);t.putInt(LimboArchive.KEY,31);t.putInt(LimboSurvey.KEY,15);t.putInt(LimboShore.KEY,7);
        var original=t.copy();
        for(int round=0;round<32;round++){
            long tick=(long)round*PERIOD+LimboTide.HIGH;
            assertEquals(2,gain(t,MIRROR,tick,EYE));assertTrue(spend(t,tick));
            assertEquals(0,gain(t,MIRROR,tick+50,HUNT));assertTrue(spend(t,tick+75));
        }
        t.remove(KEY);assertEquals(original,t);
    }
    private static CompoundTag roundTrip(CompoundTag t)throws java.io.IOException{
        var bytes=new java.io.ByteArrayOutputStream();
        net.minecraft.nbt.NbtIo.writeCompressed(t,bytes);
        return net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test void compressedPlayerNbtKeepsAnEmptyWalletAndTheTideItCameFrom()throws java.io.IOException{
        var root=new CompoundTag();
        var t=ledger();
        root.put("PlayerPersisted",t);
        t.putLong(LimboRecord.KEY,-1L);
        t.putInt(LimboArchive.KEY,LimboArchive.ALL);
        assertEquals(2,gain(t,MIRROR,PERIOD+1,EYE));
        var loaded=roundTrip(root).getCompound("PlayerPersisted");
        assertEquals(new LimboReserve(2,1),read(loaded));
        assertTrue(spend(loaded,PERIOD+100));assertTrue(spend(loaded,PERIOD+110));
        var again=roundTrip(loaded);
        assertEquals(new LimboReserve(0,1),read(again));
        assertEquals(0,gain(again,KNOCK,2*PERIOD-1,HUNT));
        assertEquals(1,gain(again,KNOCK,2*PERIOD,SILT));
        assertEquals(-1,again.getLong(LimboRecord.KEY));
        assertEquals(LimboArchive.ALL,LimboArchive.read(again));
        assertEquals(3,LimboTide.read(again));
    }
    @Test void timeRollbackAndMalformedValuesFailClosed(){
        var t=ledger();
        assertFalse(spend(null,0));assertEquals(0,gain(null,KNOCK,0,HUNT));
        assertEquals(1,gain(t,MIRROR,2*PERIOD,HUNT));var snapshot=t.copy();
        assertEquals(CLOCK,status(t,MIRROR,PERIOD));assertFalse(spend(t,PERIOD));assertEquals(0,gain(t,KNOCK,0,SILT));assertEquals(snapshot,t);
        for(int bad=0;bad<9;bad++){
            var broken=t.copy();var data=broken.getCompound(KEY);
            switch(bad){
                case 0 -> data.putInt("stock",CAP+1);
                case 1 -> data.putInt("stock",-1);
                case 2 -> data.putLong("stock",1);
                case 3 -> data.putInt("last",1);
                case 4 -> data.putLong("last",-1);
                case 5 -> data.remove("stock");
                case 6 -> data.putBoolean("other",true);
                case 7 -> broken.putString(KEY,"bad");
                case 8 -> broken.putInt(LimboTide.KEY,7);
            }
            var old=broken.copy();
            assertFalse(canSpend(broken,3*PERIOD));assertFalse(spend(broken,3*PERIOD));
            assertEquals(INVALID,status(broken,MIRROR,3*PERIOD));
            assertEquals(0,gain(broken,KNOCK,3*PERIOD,EYE));assertEquals(old,broken);
        }
    }
}
