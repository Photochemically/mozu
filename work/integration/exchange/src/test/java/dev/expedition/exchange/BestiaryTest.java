package dev.expedition.exchange;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Bestiary.*;
import static dev.expedition.exchange.Bestiary.Rank.*;
import static dev.expedition.exchange.BestiaryTraits.*;

class BestiaryTest {
    final UUID owner=UUID.randomUUID();
    final String id="minecraft:zombie";
    final Journal empty=new Journal(owner,Map.of());
    final Journal seen=empty.observe(id,12,false,20,20);
    final Journal studied=seen.observe(id,12,true,20,20);

    static JsonObject file() throws Exception {
        var path=Path.of(System.getProperty("modulesDir"),"field_bestiary.json");
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject()
            .getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/bestiary.json");
    }
    @Test void strictRosterMatchesFourChaptersAndAllTextIsBoundToSpecies()throws Exception{
        var data=file();
        var book=Bestiary.read(data);
        assertEquals(20,book.pages().size());
        assertEquals(Set.copyOf(IDS),book.pages().keySet());
        assertEquals(10,IDS.stream().filter(s->!BestiaryDesk.clue(s).isEmpty()).count());
        for(String key:IDS){
            assertTrue(Section.of(key).ids.contains(key));
            assertEquals(key,book.pages().get(key).id());
        }
        var rows=data.getAsJsonArray("bestiary");
        var last=rows.remove(rows.size()-1);
        rows.add(rows.get(0));
        assertThrows(IllegalArgumentException.class,()->Bestiary.read(data));
        rows.set(rows.size()-1,last);
        for(String bad:List.of(" ","x".repeat(85),"x\ny","§k","a\u202Eb")){
            last.getAsJsonObject().addProperty("note",bad);
            assertThrows(IllegalArgumentException.class,()->Bestiary.read(data));
        }
    }
    @Test void invalidPagesDisableOnlyTheBook()throws Exception{
        var data=file();
        data.getAsJsonArray("bestiary").get(0).getAsJsonObject().addProperty("command","bad");
        var departures=DepartureTest.file();
        var result=Catalog.load(k->switch(k){
            case "bestiary" -> data;
            case "departures" -> departures;
            default -> null;
        },k->false,(k,e)->assertEquals("bestiary",k));
        assertEquals(List.of("bestiary"),result.invalid());
        assertEquals(EMPTY,result.bestiary());
        assertTrue(result.departure().enabled());
    }
    @Test void firstObservationCannotSkipAStageAndRepeatedSafeLooksDoNothing(){
        assertEquals(UNKNOWN,empty.rank(id));
        assertEquals(SEEN,empty.observe(id,1,true,1,20).rank(id));
        assertSame(seen,seen.observe(id,8.01,false,10.01f,20));
        assertEquals(STUDIED,studied.rank(id));
        assertEquals(studied,seen.observe(id,32,false,10,20));
        assertEquals(studied,seen.observe(id,8,false,20,20));
        assertSame(studied,studied.observe(id,3,true,5,20));
        assertEquals(UNKNOWN,studied.rank("minecraft:skeleton"));
    }
    @Test void rejectsDeadInvalidAndUnrecognizedTargets(){
        for(double d:new double[]{0,-1,Double.NaN,32.001,Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class,()->seen.observe(id,d,false,20,20));
        for(float value:new float[]{-1,0,Float.NaN,Float.POSITIVE_INFINITY}){
            assertThrows(IllegalArgumentException.class,()->seen.observe(id,1,true,value,20));
            assertThrows(IllegalArgumentException.class,()->seen.observe(id,1,true,1,value));
        }
        assertThrows(IllegalArgumentException.class,()->seen.observe("minecraft:player",3,true,1,20));
        assertThrows(IllegalArgumentException.class,()->seen.observe("born_in_chaos_v1:siamese_skeletonsleft",4,true,1,20));
    }
    @Test void pagesStayWithReaderAndDoNotOverwriteOtherRecords(){
        var root=new CompoundTag();
        root.putString(JourneyBook.LIVE,"sentinel");
        assertEquals(empty,Journal.load(root,owner));
        var book=studied;
        for(var key:IDS)book=book.observe(key,14,false,20,20);
        root.put(LEDGER,book.write());
        var copy=root.copy();
        assertEquals(book,Journal.load(copy,owner));
        assertEquals("sentinel",copy.getString(JourneyBook.LIVE));
        assertThrows(IllegalArgumentException.class,()->Journal.load(copy,UUID.randomUUID()));
        assertEquals(root,copy);
        assertEquals(Set.of("Owner","Pages"),copy.getCompound(LEDGER).getAllKeys());
        assertEquals(20,copy.getCompound(LEDGER).getCompound("Pages").size());
    }
    @Test void reverseLookupShowsOnlyStudiedSpeciesAndAllApplicableMatches(){
        String item="born_in_chaos_v1:pieceofdarkmetal";
        var journal=empty;
        for(String key:List.of("zombie_bruiser","door_knight","fallen_chaos_knight")){
            var mob="born_in_chaos_v1:"+key;
            journal=journal.observe(mob,5,false,10,10);
        }
        assertEquals(List.of(),BestiaryDesk.matching(journal,item));
        journal=journal.observe("born_in_chaos_v1:door_knight",2,false,10,10)
            .observe("born_in_chaos_v1:zombie_bruiser",6,false,10,10);
        assertEquals(List.of("born_in_chaos_v1:zombie_bruiser","born_in_chaos_v1:door_knight"),BestiaryDesk.matching(journal,item));
        assertTrue(BestiaryDesk.matching(journal,"").isEmpty());
        assertTrue(BestiaryDesk.matching(journal,"minecraft:bone").isEmpty());
    }
    @Test void damagedOrForeignProgressCannotBeInterpretedAsAFreeDiscovery(){
        var root=new CompoundTag();
        root.put(LEDGER,studied.write());
        var levels=root.getCompound(LEDGER).getCompound("Pages");
        for(var value:List.of(ByteTag.valueOf((byte)0),ByteTag.valueOf((byte)3),IntTag.valueOf(1),StringTag.valueOf("1"))){
            levels.put(id,value);
            assertThrows(IllegalArgumentException.class,()->Journal.load(root,owner));
        }
        levels.putByte(id,(byte)2);
        levels.putByte("other:test",(byte)1);
        assertThrows(IllegalArgumentException.class,()->Journal.load(root,owner));
        root.putString(LEDGER,"bad");
        assertThrows(IllegalArgumentException.class,()->Journal.load(root,owner));
    }
    private CompoundTag traits(int nativeCost,String... names){
        var n=new CompoundTag();
        n.putUUID("Unit",owner);
        n.putUUID("Portal",UUID.randomUUID());
        n.putInt("Native",nativeCost);
        var list=new ListTag();
        for(String name:names)list.add(StringTag.valueOf(name));
        n.put("Ids",list);
        return n;
    }
    @Test void noForeignOverBudgetOrTagOnlyAdvice(){
        var tags=Set.of(PREFIX+"strong",PREFIX+"tough");
        var state=traits(0,"strong","tough");
        assertEquals(List.of("强壮","坚韧"),describe(owner,tags,state));
        assertTrue(describe(UUID.randomUUID(),tags,state).isEmpty());
        assertTrue(describe(owner,Set.of(PREFIX+"strong"),state).isEmpty());
        for(var broken:List.of(new CompoundTag(),traits(-1,"strong"),traits(1,"strong","tough"),
            traits(0,"strong","strong"),traits(2,"tough")))assertTrue(describe(owner,tags,broken).isEmpty());
        state.remove("Portal");
        assertTrue(describe(owner,tags,state).isEmpty());
    }
    @Test void brokenArmorAndTriggeredFrenzyAreNotAdvertisedAsFresh(){
        var tags=Set.of(PREFIX+"armor",PREFIX+"frenzy");
        var n=traits(0,"armor","frenzy");
        assertTrue(describe(owner,tags,n).isEmpty());
        n.putDouble("ArmorPool",2.25);
        n.putBoolean("FrenzyWarned",true);
        var copy=n.copy();
        assertEquals(List.of("剩余护甲 3","狂乱将至"),describe(owner,tags,n));
        assertEquals(copy,n);
        n.putDouble("ArmorPool",0);
        n.putBoolean("FrenzyTriggered",true);
        assertEquals(List.of("已破甲","狂乱已触发"),describe(owner,tags,n));
        n.putDouble("ArmorPool",Double.NaN);
        assertTrue(describe(owner,tags,n).isEmpty());
    }
}
