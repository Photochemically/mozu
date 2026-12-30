package dev.expedition.exchange;

import java.nio.file.*;
import java.util.*;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.GoalBook.*;
import static dev.expedition.exchange.GoalBook.Stage.*;
import static dev.expedition.exchange.Claims.Status.*;

class GoalBookTest {
    final UUID owner=UUID.randomUUID();
    final Discovery data;
    final Set<Site> all=EnumSet.allOf(Site.class);
    final Journal blank=new Journal(owner,Set.of(),Set.of());
    GoalBookTest() throws Exception {data=Discovery.read(DiscoveryTest.data());}
    static String pattern(String s){return "minecraft:"+s+"_pottery_sherd";}
    CompoundTag save(Journal j){
        var root=new CompoundTag();
        root.put(LEDGER,j.write());
        return root;
    }
    GoalBook read(Journal j,Set<Site> leads,Set<String> items){
        return GoalBook.read(data,save(j),owner,all,leads,items);
    }
    static Stop known(GoalBook plan,Site site){
        return plan.stops().stream().filter(s->s.known()==site).findFirst().orElseThrow();
    }
    static Legacy relic(GoalBook plan,Relic relic){return plan.relics().get(relic.ordinal());}
    @Test void switchesAndInvalidSizesAreIsolated()throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"field_goals.json");
        var json=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/goals.json");
        var departures=DepartureTest.file();
        assertEquals(0,Catalog.load(k->null,k->false,(k,e)->fail()).goalPage());
        for(int size:new int[]{0,1,5,6,7,-1}){
            json.getAsJsonArray("goals").get(0).getAsJsonObject().addProperty("pageSize",size);
            var loaded=Catalog.load(k->switch(k){
                case "goals" -> json;
                case "departures" -> departures;
                default -> null;
            },k->false,(k,e)->assertEquals("goals",k));
            boolean ok=size>=1 && size<=6;
            assertTrue(loaded.departure().enabled());
            assertEquals(ok?size:0,loaded.goalPage());
            assertEquals(ok?List.of():List.of("goals"),loaded.invalid());
            assertEquals(0,loaded.haulPage());
        }
    }
    @Test void noSpoilersEvenWithAllThePhysicalSamplesButNoLeads(){
        var items=new HashSet<String>();
        data.pages().values().forEach(page->items.addAll(page.items()));
        var plan=read(blank,Set.of(),items);
        assertEquals(read(blank,Set.of(),Set.of()),plan);
        assertEquals(14,plan.stops().size());
        assertTrue(plan.stops().stream().allMatch(s->s.known()==null && s.stage()==UNVISITED));
        assertTrue(plan.relics().stream().allMatch(r->r.revealed()==null && r.state()==LOCKED
            && r.needs().size()==3 && r.needs().stream().allMatch(n->n.known()==null && !n.ready())));
        for(var r:Relic.values())assertFalse(plan.toString().contains(r.name()));
        assertFalse(plan.toString().contains("minecraft:"));
        assertEquals(13,plan.patterns(Mode.RUIN));
        assertEquals(7,plan.patterns(Mode.DIVE));
        assertEquals(0,plan.patterns(Mode.MINE)+plan.patterns(Mode.PATH));
        assertEquals(2,plan.missing(Mode.MINE));
        assertEquals(6,plan.missing(Mode.RUIN));
        assertEquals(5,plan.missing(Mode.DIVE));
        assertEquals(1,plan.missing(Mode.PATH));
    }
    @Test void rumorsFollowUnvisitedPlacesAndExactNamesWaitForAnImpression(){
        var hidden=read(blank,Set.of(),Set.of());
        assertEquals(14,hidden.stops().stream().map(Stop::rumor).filter(k->!k.isBlank()).distinct().count());
        assertTrue(hidden.stops().stream().allMatch(s->s.reveal().isEmpty()));
        var first=read(blank,Set.of(WELL),Set.of("minecraft:brick"));
        assertTrue(known(first,WELL).rumor().isEmpty());
        assertTrue(known(first,WELL).reveal().isEmpty());
        assertTrue(relic(first,Relic.WELL_BRUSH).needs().stream().allMatch(n->n.choices().isEmpty()));
        var j=data.copy(blank,Set.of(WELL),Set.of("minecraft:brick"));
        var stamped=read(j,Set.of(WELL),Set.of());
        assertEquals(2,known(stamped,WELL).reveal().size());
        assertEquals(1,relic(stamped,Relic.WELL_BRUSH).needs().stream().filter(n->!n.choices().isEmpty()).count());
        assertTrue(known(read(j,Set.of(),Set.of()),WELL).reveal().isEmpty());
    }
    @Test void oneBrickCanBeComparedAtBothKnownSitesButCannotCoverAPattern(){
        var leads=Set.of(WELL,LANE);
        var plan=read(blank,leads,Set.of("minecraft:brick"));
        assertEquals(2,plan.ready(Mode.RUIN));
        assertEquals(new Advice(Mode.RUIN,0,2),plan.suggest().orElseThrow());
        assertEquals(2,known(plan,WELL).missing());
        assertFalse(relic(plan,Relic.WELL_BRUSH).canCopy(Mode.RUIN));
        var j=data.copy(blank,leads,Set.of("minecraft:brick"));
        var after=read(j,leads,Set.of("minecraft:brick"));
        assertEquals(SAMPLE,known(after,WELL).stage());
        assertEquals(STAMPED,known(after,LANE).stage());
        assertEquals(0,after.ready(Mode.RUIN));
        var delivered=read(j,leads,Set.of(pattern("brewer")));
        assertTrue(relic(delivered,Relic.WELL_BRUSH).canCopy(Mode.RUIN));
        assertEquals(Stage.READY,known(delivered,WELL).stage());
    }
    @Test void eachOfTheTwentyMissingPatternsIsVisibleOnlyWhereItBelongs(){
        var items=new HashSet<String>();
        data.pages().values().forEach(page->items.addAll(page.items()));
        int checked=0;
        for(var site:all)for(var id:data.pages().get(site).items())if(Discovery.sherd(id)){
            var stock=new HashSet<>(items);
            stock.remove(id);
            var j=data.copy(blank,all,stock);
            assertEquals(19,j.patterns().size());
            var plan=read(j,all,Set.of(id));
            assertEquals(1,plan.patterns(route(site)));
            assertEquals(1,plan.stops().stream().mapToInt(Stop::missing).sum());
            assertEquals(List.of(id),known(plan,site).carriedPieces());
            assertEquals(List.of(id),known(plan,site).reveal());
            assertEquals(route(site),plan.suggest().orElseThrow().mode());
            assertTrue(plan.relics().stream().allMatch(r->r.state()==Claims.Status.READY));
            checked++;
        }
        assertEquals(20,checked);
    }
    @Test void lastCrossRoutePieceIsPrioritizedButAnUnrelatedSherdWillNotFillIt(){
        var j=data.copy(blank,all,Set.of("minecraft:echo_shard",pattern("danger"),pattern("explorer")));
        var plan=read(j,all,Set.of(pattern("plenty")));
        var hush=relic(plan,Relic.HUSH);
        assertNull(hush.revealed());
        assertEquals(Mode.MINE,hush.home());
        assertEquals(List.of(new Need(Mode.DIVE,COLD,true,false,false,List.of(pattern("mourner"),pattern("blade")))),hush.needs());
        assertEquals(0,plan.advice(Mode.DIVE).priority());
        assertEquals(2,read(j,all,Set.of()).advice(Mode.DIVE).priority());
        assertFalse(hush.canCopy(Mode.DIVE));
        assertTrue(plan.related(Mode.MINE).contains(hush));
        assertTrue(plan.related(Mode.DIVE).contains(hush));
        assertFalse(plan.related(Mode.RUIN).contains(hush));
        assertTrue(relic(read(j,all,Set.of(pattern("blade"))),Relic.HUSH).canCopy(Mode.DIVE));
    }
    @Test void allTwelveAlternativePairingsRequireTheirOwnAnchorAndNeverClaimAnything(){
        for(var r:Relic.values())for(var a:r.pairs.get(0))for(var b:r.pairs.get(1)){
            var j=data.copy(blank,all,Set.of(a,b));
            var pre=relic(read(j,all,Set.of()),r);
            assertEquals(1,pre.needs().size());
            assertFalse(pre.needs().get(0).pattern());
            var complete=data.copy(j,all,Set.of(data.pages().get(r.site).items().get(0)));
            var tag=save(complete);
            var before=tag.copy();
            var view=relic(GoalBook.read(data,tag,owner,all,all,Set.of()),r);
            assertEquals(Claims.Status.READY,view.state());
            assertEquals(r,view.revealed());
            assertEquals(before,tag);
            var records=new CompoundTag();
            tag.put(Claims.KEY,records);
            records.putString(r.node.id(),"gear");
            assertEquals(CLAIMED,relic(GoalBook.read(data,tag,owner,all,all,Set.of()),r).state());
            records.putString(r.node.id(),"materials");
            assertEquals(INVALID,relic(GoalBook.read(data,tag,owner,all,all,Set.of()),r).state());
        }
    }
    @Test void missingRuleOrLostAdvancementNeverInvitesAFutileImpression(){
        var valid=EnumSet.allOf(Site.class);
        valid.remove(COLD);
        var item=Set.of(pattern("blade"));
        var plan=GoalBook.read(data,save(blank),owner,valid,all,item);
        assertTrue(plan.at(Mode.DIVE).stream().anyMatch(s->s.stage()==PAUSED && s.known()==null));
        assertEquals(0,plan.ready(Mode.DIVE));
        assertTrue(relic(plan,Relic.HUSH).needs().stream().anyMatch(Need::paused));
        var j=data.copy(blank,all,item);
        var missing=read(j,Set.of(),Set.of(pattern("mourner")));
        assertEquals(UNVISITED,known(missing,COLD).stage());
        assertEquals(0,missing.ready(Mode.DIVE));
        assertTrue(known(missing,COLD).stamped());
    }
    @Test void badLedgersAndForeignOwnersDoNotRevealPrizes(){
        var records=new CompoundTag();
        records.putString(Relic.HUSH.node.id(),"gear");
        var tag=save(blank);
        tag.put(Claims.KEY,records);
        var r=relic(GoalBook.read(data,tag,owner,all,all,Set.of()),Relic.HUSH);
        assertEquals(INVALID,r.state());
        assertNull(r.revealed());
        assertThrows(IllegalArgumentException.class,()->GoalBook.read(data,tag,UUID.randomUUID(),all,all,Set.of()));
        tag.putInt(LEDGER,99);
        var before=tag.copy();
        assertThrows(IllegalArgumentException.class,()->GoalBook.read(data,tag,owner,all,all,Set.of()));
        assertEquals(before,tag);
    }
    @Test void randomPersonalPlansAgreeWithRealCopyAfterSaveAndReload(){
        var rng=new Random(590);
        var items=data.pages().values().stream().flatMap(p->p.items().stream()).distinct().sorted().toList();
        for(int i=0;i<300;i++){
            var leads=EnumSet.noneOf(Site.class);
            var bag=new HashSet<String>();
            var old=new HashSet<String>();
            for(var site:all)if(rng.nextBoolean())leads.add(site);
            for(String id:items){
                if(rng.nextInt(3)==0)bag.add(id);
                if(rng.nextInt(3)==0)old.add(id);
            }
            var j=data.copy(blank,leads,old);
            var planned=read(j,leads,bag);
            var after=data.copy(j,leads,bag);
            var gained=new HashSet<>(after.patterns());
            gained.removeAll(j.patterns());
            assertEquals(gained.size(),planned.stops().stream().mapToInt(s->s.carriedPieces().size()).sum());
            for(var s:leads)assertEquals(!j.sites().contains(s) && after.sites().contains(s)
                || data.pages().get(s).items().stream().anyMatch(gained::contains),known(planned,s).canCopy());
            assertFalse(read(after,leads,bag).stops().stream().anyMatch(Stop::canCopy));
        }
    }
}
