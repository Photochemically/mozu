package dev.expedition.exchange;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Claims.Status.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.Discovery.Volume.*;
import static dev.expedition.exchange.FieldFindTest.*;

class DiscoveryTest {
    final UUID owner=UUID.randomUUID();
    final Journal blank=new Journal(owner,Set.of(),Set.of());
    final Discovery book;
    DiscoveryTest() throws Exception {book=Discovery.read(data());}
    static JsonObject resources() throws Exception {
        var path=Path.of(System.getProperty("modulesDir"),"field_discoveries.json");
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources");
    }
    static JsonObject data() throws Exception {
        return resources().getAsJsonObject("kubejs/data/expedition/expedition_exchange/discoveries.json");
    }
    Journal all(Volume v,int n){
        var sites=Set.copyOf(v.sites().subList(0,n));
        var items=new HashSet<String>();
        for(var s:sites)items.addAll(book.pages().get(s).items());
        return book.copy(blank,sites,items);
    }
    CompoundTag save(Journal j)throws Exception{
        var root=new CompoundTag();
        root.put(LEDGER,j.write());
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(root,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test void nativeTableIdsAndSingleOrGroupMatchEveryRegisteredSite()throws Exception{
        var assets=resources();
        assertEquals(14,Site.values().length);
        var tables=new HashSet<String>();
        for(var site:Site.values()){
            assertEquals(site,site(site.key()));
            var a=assets.getAsJsonObject("kubejs/data/expedition/advancements/traces/"+site.key()+".json");
            assertEquals(Set.of("requirements","criteria"),a.keySet());
            var conditions=a.getAsJsonObject("criteria");
            assertEquals(1,a.getAsJsonArray("requirements").size());
            var names=a.getAsJsonArray("requirements").get(0).getAsJsonArray();
            var actual=new ArrayList<String>();
            for(var name:names){
                var criterion=conditions.getAsJsonObject(name.getAsString());
                String table=criterion.getAsJsonObject("conditions").get("loot_table").getAsString();
                assertTrue(table.endsWith("/"+name.getAsString()));
                assertTrue(tables.add(table));
                actual.add(table);
            }
            assertEquals(site.tables,actual);
            assertEquals(names.size(),conditions.size());
        }
        assertEquals(17,tables.size());
        assertEquals(3,WRECK.tables.size());
        assertEquals(2,QUAY.tables.size());
    }
    @Test void catalogRejectsDuplicateUnknownAndUnsafeEntries()throws Exception{
        var data=data();
        var list=data.getAsJsonArray("discoveries");
        var first=list.get(0).getAsJsonObject();
        list.add(first);
        assertThrows(IllegalArgumentException.class,()->Discovery.read(data));
        list.remove(list.size()-1);
        first.addProperty("id","another");
        assertThrows(IllegalArgumentException.class,()->Discovery.read(data));
        first.addProperty("id","well");
        for(String bad:List.of(" ","\u202E","§7","a\nb","x".repeat(90))){
            first.addProperty("title",bad);
            assertThrows(IllegalArgumentException.class,()->Discovery.read(data));
        }
        first.addProperty("title","井");
        var items=first.getAsJsonArray("items");
        for(String bad:List.of("minecraft:brick","minecraft:air","anything:abc","minecraft:../stone")){
            items.add(bad);
            assertThrows(IllegalArgumentException.class,()->Discovery.read(data));
            items.remove(items.size()-1);
        }
        items.remove(1);
        assertThrows(IllegalArgumentException.class,()->Discovery.read(data));
    }
    @Test void badResourceNeverActivatesOrCorruptsOtherChoices()throws Exception{
        var other=BestiaryTest.file();
        var d=data();
        d.addProperty("payout","unbounded");
        var state=Catalog.load(k->switch(k){
            case "discoveries" -> d;
            case "bestiary" -> other;
            default -> null;
        },k->false,(k,ex)->assertEquals("discoveries",k));
        assertEquals(List.of("discoveries"),state.invalid());
        assertEquals(EMPTY,state.discovery());
        assertEquals(20,state.bestiary().pages().size());
        assertSame(blank,EMPTY.copy(blank,Set.of(WELL),Set.of("minecraft:brick")));
    }
    @Test void neitherOpeningAloneNorItemsAloneAreEvidence(){
        var item=Set.of("minecraft:brick");
        assertSame(blank,book.copy(blank,Set.of(),item));
        assertSame(blank,book.copy(blank,Set.of(WELL),Set.of()));
        assertSame(blank,book.copy(blank,Set.of(WRECK),item));
        var well=book.copy(blank,Set.of(WELL),item);
        assertEquals(Set.of(WELL),well.sites());
        assertSame(well,book.copy(well,Set.of(WELL),item));
        assertEquals(Set.of(WELL,LANE),book.copy(well,Set.of(LANE),item).sites());
    }
    @Test void laterSherdsFillGapsButDoNotGrantAnotherSite()throws Exception{
        var j=book.copy(blank,Set.of(WELL),Set.of("minecraft:brick"));
        var pot=Set.of("minecraft:brewer_pottery_sherd","minecraft:arms_up_pottery_sherd");
        assertSame(j,book.copy(j,Set.of(COLD),pot));
        var full=book.copy(j,Set.of(WELL),pot);
        assertEquals(1,full.count(SAND));
        assertEquals(pot,full.patterns());
        assertEquals(full,book.load(save(full),owner));
        assertThrows(UnsupportedOperationException.class,()->full.patterns().clear());
    }
    @Test void allPatternsAndSitesAreReachableRegardlessOfOrder()throws Exception{
        var random=new Random(57);
        for(int i=0;i<120;i++){
            var order=new ArrayList<>(book.pages().keySet());
            Collections.shuffle(order,random);
            var j=blank;
            for(var s:order){
                for(String id:book.pages().get(s).items())j=book.copy(j,Set.of(s),Set.of(id));
                j=book.load(save(j),owner);
            }
            assertEquals(20,j.patterns().size());
            assertEquals(14,j.sites().size());
        }
    }
    @Test void archivedImpressionsArePersonalAndUnrelatedPersistentTagsSurvive()throws Exception{
        var j=all(SEA,4);
        var tag=save(j);
        tag.putString("other","ok");
        var saved=tag.copy();
        assertThrows(IllegalArgumentException.class,()->book.load(tag,UUID.randomUUID()));
        assertEquals(j,book.load(tag,owner));
        assertEquals(saved,tag);
        assertEquals(blank,book.load(new CompoundTag(),owner));
        assertThrows(IllegalArgumentException.class,()->book.load(null,owner));
    }
    @Test void corruptedOrUnpairedEvidenceFailsClosed()throws Exception{
        var data=save(all(SAND,1));
        var tag=data.getCompound(LEDGER);
        var sites=tag.getCompound("Sites");
        sites.putBoolean("unmapped",true);
        assertThrows(IllegalArgumentException.class,()->book.load(data,owner));
        sites.remove("unmapped");
        sites.putInt("well",1);
        assertThrows(IllegalArgumentException.class,()->book.load(data,owner));
        sites.putBoolean("well",true);
        tag.getCompound("Patterns").putBoolean("minecraft:angler_pottery_sherd",true);
        assertThrows(IllegalArgumentException.class,()->book.load(data,owner));
        tag.putString("Patterns","rewritten");
        assertThrows(IllegalArgumentException.class,()->book.load(data,owner));
    }
    @Test void chaptersAndThresholdsAreIndependentOfOneAnother(){
        var ids=new HashSet<String>();
        for(var v:Volume.values()){
            for(var choice:v.choices){
                assertTrue(ids.add(choice.id()));
                assertFalse(Catalog.KEYS.contains(choice.id()));
                assertNotEquals(choice.gear().item(),choice.materials().item());
            }
            for(int i=0;i<=v.sites().size();i++){
                var j=all(v,i);
                assertFalse(j.trained(FieldKits.Mode.MINE));
                for(var x:Volume.values()){
                    assertEquals(x==v && i>=2,j.trained(x.mode));
                    assertEquals(x==v && i>=1,x.choices.get(0).unlocked(j::qualifies));
                    assertEquals(x==v && i>=3,x.choices.get(1).unlocked(j::qualifies));
                }
            }
        }
        assertEquals(6,ids.size());
        assertFalse(blank.qualifies("craft"));
    }
    @Test void sixChoicesRejectRepeatOrAlternativeAfterReload()throws Exception{
        for(var v:Volume.values())for(var option:List.of("gear","materials")){
            var j=all(v,3);
            var data=save(j);
            for(var reward:v.choices){
                var bag=new ClaimsTest.Bag(0);
                assertEquals(LOCKED,Claims.deliver(data,reward,option,blank::qualifies,bag));
                assertEquals(PAID,Claims.deliver(data,reward,option,j::qualifies,bag));
                assertEquals(reward.reward(option).count(),bag.values[0].intValue());
                var bytes=new ByteArrayOutputStream();
                NbtIo.writeCompressed(data,bytes);
                data=NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
                for(var again:List.of("gear","materials"))
                    assertEquals(CLAIMED,Claims.deliver(data,reward,again,book.load(data,owner)::qualifies,bag));
                assertEquals(1,bag.writes);
            }
        }
    }
    @Test void overflowAndRejectedWritesLeaveTheChoiceOpen()throws Exception{
        var j=all(STONE,3);
        var data=save(j);
        var copy=data.copy();
        var node=STONE.choices.get(0);
        assertEquals(FULL,Claims.deliver(data,node,"gear",j::qualifies,new ClaimsTest.Bag(63,-1)));
        var bag=new ClaimsTest.Bag(63,0);
        bag.rejectOn=2;
        assertThrows(IllegalStateException.class,()->Claims.deliver(data,node,"gear",j::qualifies,bag));
        assertEquals(copy,data);
        assertArrayEquals(new Integer[]{63,0},bag.values);
        assertEquals(PAID,Claims.deliver(data,node,"gear",j::qualifies,bag));
    }
    @Test void eachPatternChoiceLeadsToTheSameSingleTool()throws Exception{
        for(var relic:Relic.values()){
            var claim=relic.node;
            assertEquals(1,claim.gear().count());
            assertEquals(claim.gear(),claim.materials());
            var data=new CompoundTag();
            for(var a:relic.pairs.get(0))for(var b:relic.pairs.get(1)){
                var bag=Set.of(a,b,book.pages().get(relic.site).items().get(0));
                var leads=EnumSet.allOf(Site.class);
                leads.remove(relic.site);
                var partial=book.copy(blank,leads,bag);
                assertFalse(relic.ready(partial));
                var one=book.copy(blank,EnumSet.allOf(Site.class),Set.of(a,book.pages().get(relic.site).items().get(0)));
                assertFalse(claim.unlocked(one::qualifies));
                var full=book.copy(partial,Set.of(relic.site),bag);
                assertTrue(relic.ready(full));
                var loaded=book.load(save(full),owner);
                assertTrue(claim.unlocked(loaded::qualifies));
                for(var other:Relic.values())if(other!=relic)assertFalse(other.ready(loaded));
                boolean first=data.isEmpty();
                var slots=new ClaimsTest.Bag(0);
                assertEquals(first?PAID:CLAIMED,Claims.deliver(data,claim,"gear",loaded::qualifies,slots));
                assertEquals(first?1:0,slots.writes);
            }
        }
    }
    @Test void onlyTheLastPatternTrainsMiningEvenIfAllSitesHaveBeenCopied(){
        var all=EnumSet.allOf(Site.class);
        var items=new HashSet<String>();
        book.pages().values().forEach(page->items.addAll(page.items()));
        assertTrue(book.copy(blank,all,items).trained(FieldKits.Mode.MINE));
        for(var id:items.stream().filter(Discovery::sherd).toList()){
            var missing=new HashSet<>(items);
            missing.remove(id);
            var journal=book.copy(blank,all,missing);
            assertEquals(all,journal.sites());
            assertFalse(journal.trained(FieldKits.Mode.MINE));
            assertTrue(book.copy(journal,all,Set.of(id)).trained(FieldKits.Mode.MINE));
        }
    }
    @Test void extraTargetDoesNotIncreaseRangeRaysOrPenetrateWalls(){
        for(boolean kit:new boolean[]{false,true}){
            var sweep=FieldLens.sweep(EYE,LOOK,p->p.getZ()==16?ORE:FieldLens.Surface.AIR,kit,true);
            assertEquals(kit?6:4,sweep.hits().size());
            assertTrue(sweep.rays()<=49);
            assertEquals(sweep.hits().size(),sweep.hits().stream().map(FieldLens.Hit::pos).distinct().count());
            var far=FieldLens.sweep(EYE,LOOK,p->p.getZ()>FieldLens.range(kit)?ORE:FieldLens.Surface.AIR,kit,true);
            assertEquals(49,far.rays());
            assertFalse(far.spend(false));
            for(var stop:List.of(FieldLens.Surface.WALL,FieldLens.Surface.UNKNOWN)){
                var blocked=FieldLens.sweep(EYE,LOOK,p->p.getZ()>4?ORE:stop,kit,true);
                assertTrue(blocked.hits().isEmpty());
                assertFalse(blocked.spend(false));
            }
        }
    }
}
