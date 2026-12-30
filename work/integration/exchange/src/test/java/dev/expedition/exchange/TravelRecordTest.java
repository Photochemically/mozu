package dev.expedition.exchange;

import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.TravelRecord.*;
import static dev.expedition.exchange.TravelReport.Topic.*;

class TravelRecordTest {
    final UUID owner=UUID.randomUUID();
    final Snapshot bag=new Snapshot(new Stock(1,1,1),-1,0,0,0,0,Map.of());
    final JourneyBook trip=JourneyBook.start(owner,Mode.MINE,true,bag);
    final CompoundTag data=new CompoundTag();

    TravelFrame frame(int flags){
        var root=new CompoundTag();
        root.putInt(LimboSurvey.KEY,flags);
        var reader=new TravelFrame.Reader();
        reader.limbo(root,true,true,true);
        return reader.frame();
    }
    void depart(){
        data.put(LIVE,trip.write());
        assertTrue(begin(data,trip,Focus.LIMBO,frame(1)));
    }
    CompoundTag reload(CompoundTag tag)throws IOException{
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test void policyFailureOnlyDisablesNotes()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"field_notes.json");
        var json=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/notes.json");
        var rule=json.getAsJsonArray("notes").get(0).getAsJsonObject();
        var dep=DepartureTest.file();
        for(int size:new int[]{5,1,6,7,0,-1,80}){
            if(size==5)assertEquals(size,rule.get("pageSize").getAsInt());
            rule.addProperty("pageSize",size);
            var result=Catalog.load(k->switch(k){case "notes"->json;case "departures"->dep;default->null;},
                k->false,(k,x)->assertEquals("notes",k));
            boolean ok=size>=1 && size<=6;
            assertEquals(ok?size:0,result.notePage());
            assertEquals(ok?List.of():List.of("notes"),result.invalid());
            assertTrue(result.departure().enabled());
        }
    }
    @Test void realCommandTreeIncludesOldStartsAndRejectsIrrelevantChoices(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        for(var mode:Mode.values())for(boolean extended:List.of(false,true)){
            var route=TripCrew.key(mode,extended);
            for(var sub:List.of(" aim"," goals"," start"," start sites"," start limbo"," start wild"))
                assertTrue(accept(d,route+sub),route+sub);
            assertEquals(mode!=Mode.PATH,accept(d,route+" start relics"));
            assertEquals(mode==Mode.RUIN || mode==Mode.DIVE,accept(d,route+" start pottery"));
        }
        assertTrue(accept(d,"trip notes"));
        for(var v:TravelView.values()){
            assertTrue(accept(d,"trip notes "+v.path));
            assertTrue(accept(d,v.link(trip,1)));
            assertFalse(accept(d,v.link(trip,0)));
            assertFalse(accept(d,v.link(trip,129)));
        }
        assertFalse(accept(d,"trip notes @a"));
    }
    boolean accept(CommandDispatcher<CommandSourceStack> d,String cmd){
        var parse=d.parse(cmd,(CommandSourceStack)null);
        return !parse.getReader().canRead() && parse.getContext().getCommand()!=null;
    }
    @Test void reloadingRefillingAndChangingDeathCountPreserveTheSameBaseline()throws Exception{
        depart();
        var changed=trip.use(Use.MEAL).refill(Map.of("minecraft:torch",2));
        data.put(LIVE,changed.write());
        var restored=reload(data);
        var live=JourneyBook.get(restored,owner,false);
        assertEquals(changed,live);
        var notes=find(restored,live,false);
        assertEquals(frame(1),notes.start());
        assertEquals(Focus.LIMBO,notes.focus());
        assertEquals(1,TravelView.NOW.report(notes,null,frame(3)).count(THREE));
        assertEquals(restored,data);
        assertFalse(TravelRecord.finish(restored,live,frame(3)));
        assertTrue(close(restored,owner,live.key(),new Snapshot(new Stock(0,0,0),-1,0,0,1,0,Map.of())));
        var baseline=restored.getCompound(LAST).copy();
        assertTrue(TravelRecord.finish(restored,live,frame(3)));
        assertEquals(baseline,restored.getCompound(LAST));
        assertFalse(restored.contains(ACTIVE));
        var saved=reload(restored);
        assertEquals(1,JourneyBook.get(saved,owner,true).end().deaths());
        assertEquals(frame(3),find(saved,live,true).end());
        assertFalse(TravelRecord.finish(saved,live,frame(7)));
        assertEquals(restored,saved);
    }
    @Test void lastIsFrozenAndLaterStartsAtReturnWithoutReusingTheGoals(){
        depart();
        assertTrue(close(data,owner,trip.key(),bag));
        assertTrue(TravelRecord.finish(data,trip,frame(3)));
        var notes=find(data,trip,true);
        var last=TravelView.LAST.report(notes,null,frame(7));
        var later=TravelView.LATER.report(notes,null,frame(7));
        assertEquals("2",last.gains().get(0).key());
        assertEquals("4",later.gains().get(0).key());
        assertEquals(1,last.count(THREE));
        assertEquals(1,later.count(THREE));
        assertTrue(later.goals().isEmpty());
        assertEquals(last,TravelView.LAST.report(notes,null,null));
        assertThrows(IllegalArgumentException.class,()->TravelView.NOW.report(notes,null,frame(7)));
    }
    @Test void sameRouteCannotReuseStaleKeysOrOvercountAnotherTrip(){
        depart();
        var next=JourneyBook.start(owner,trip.mode(),true,bag);
        assertFalse(begin(data,trip,Focus.LIMBO,frame(3)));
        assertFalse(begin(data,next,Focus.LIMBO,frame(3)));
        assertFalse(close(data,owner,next.key(),bag));
        assertTrue(close(data,owner,trip.key(),bag));
        assertTrue(TravelRecord.finish(data,trip,frame(3)));
        data.put(LIVE,next.write());
        assertTrue(begin(data,next,Focus.ALL,frame(7)));
        assertNotNull(find(data,trip,true));
        assertNull(find(data,next,true));
        assertNull(find(data,trip,false));
        assertFalse(TravelView.NOW.matches(next,trip.key().toString()));
        assertFalse(TravelView.LAST.matches(next,null));
        assertTrue(TravelView.NOW.matches(next,next.key().toString()));
        assertTrue(close(data,owner,next.key(),bag));
        assertFalse(TravelRecord.finish(data,trip,frame(7)));
        assertTrue(TravelRecord.finish(data,next,frame(7)));
        assertNull(find(data,trip,true));
        assertTrue(TravelView.LAST.report(find(data,next,true),null,null).gains().isEmpty());
    }
    @Test void olderJourneysNeverAcquireAnInventedZeroBaseline(){
        data.put(LIVE,trip.write());
        assertNull(find(data,trip,false));
        assertTrue(close(data,owner,trip.key(),bag));
        assertFalse(TravelRecord.finish(data,trip,frame(7)));
        assertNull(find(data,trip,true));
        assertFalse(data.contains(RETURNED));
        assertEquals(trip.finish(bag),JourneyBook.get(data,owner,true));
    }
    @Test void alteredOwnerRouteStateOrMaskCannotClaimASnapshot(){
        depart();
        var note=find(data,trip,false);
        var saved=note.write();
        assertThrows(IllegalArgumentException.class,()->TravelRecord.read(saved,UUID.randomUUID(),false));
        assertThrows(IllegalArgumentException.class,()->TravelRecord.read(saved,owner,true));
        for(var field:saved.getAllKeys()){
            var n=saved.copy();n.remove(field);
            assertThrows(IllegalArgumentException.class,()->TravelRecord.read(n,owner,false));
        }
        var tag=data.getCompound(ACTIVE);
        tag.putBoolean("Long",false);
        assertNull(find(data,trip,false));
        tag.putBoolean("Long",true);
        tag.putString("Route","dive");
        assertNull(find(data,trip,false));
        tag.putByte("Long",(byte)2);
        assertThrows(IllegalArgumentException.class,()->find(data,trip,false));
        for(var field:TravelFrame.Field.values()){
            var f=frame(1).write();f.putInt(field.name(),field.limit+1);
            assertThrows(IllegalArgumentException.class,()->TravelFrame.read(f));
            f.putShort(field.name(),(short)1);
            assertThrows(IllegalArgumentException.class,()->TravelFrame.read(f));
        }
    }
    @Test void corruptPriorNotesSurviveWithoutHoldingUpAValidCargoReceipt(){
        depart();
        data.putString(RETURNED,"preserve");
        assertTrue(close(data,owner,trip.key(),bag));
        var prior=data.copy();
        assertThrows(IllegalArgumentException.class,()->TravelRecord.finish(data,trip,frame(7)));
        assertEquals(prior,data);
        assertEquals(trip.finish(bag),JourneyBook.get(data,owner,true));
    }
}
