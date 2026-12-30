package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.OutlookResearch.Source;
import static dev.expedition.exchange.TravelRecord.Focus;

class OutlookResearchTest {
    final Discovery data;
    final UUID owner=UUID.randomUUID();
    final CompoundTag tag=new CompoundTag();
    final Set<Site> valid=EnumSet.allOf(Site.class);
    final Set<Site> leads=EnumSet.noneOf(Site.class);
    final String paper="minecraft:paper",brick="minecraft:brick",bone="minecraft:bone";
    OutlookHistory history=OutlookHistory.NONE;
    OutlookResearchTest()throws Exception{data=Discovery.read(DiscoveryTest.data());}
    OutlookResearch read(String... ids){
        return OutlookResearch.read(data,tag,owner,valid,leads,Set.of(ids),history);
    }
    void save(Set<Site> sites,Set<String> patterns){
        tag.put(LEDGER,new Journal(owner,sites,patterns).write());
    }
    void paid(Catalog.Node node,String option){
        var claims=tag.getCompound(Claims.KEY);
        claims.putString(node.id(),option);
        tag.put(Claims.KEY,claims);
    }
    @Test void onlyPersonallyTriggeredValidatedSourcesCanOfferCarriedOrStoredItems(){
        history=new OutlookHistory(Mode.DIVE,Focus.ALL,Set.of(paper,brick),Set.of(paper),Set.of(),Set.of(),false,false);
        assertTrue(read(paper).samples().isEmpty());
        leads.addAll(Set.of(WELL,LANE,WRECK,LIBRARY));
        valid.remove(LIBRARY);
        var h=read(paper);
        assertTrue(h.uncertain());
        assertEquals(1,h.samples(Source.NET));
        assertEquals(1,h.samples(Source.CHECK));
        assertEquals(1,h.sites());
        assertEquals(List.of(WRECK),h.samples().get(0).sites());
        assertEquals(List.of(WELL,LANE),h.samples().get(1).sites());
        assertFalse(h.checkFirst().contains(Mode.MINE));
        assertEquals(0,tag.size());
        assertThrows(UnsupportedOperationException.class,()->h.samples().clear());
    }
    @Test void oneSampleCoversTwoPlacesButDoesNotGrantOrConsumeAnything(){
        leads.addAll(Set.of(WRECK,LIBRARY));
        var home=read(paper);
        assertEquals(1,home.portable());
        assertEquals(2,home.sites());
        assertEquals(List.of(WRECK,LIBRARY),home.samples().get(0).sites());
        assertEquals(0,home.ready());
        assertEquals(2,home.rewards().size());
        assertTrue(home.rewards().stream().allMatch(OutlookResearch.Reward::projected));
        assertTrue(tag.isEmpty());
        assertEquals(home,read(paper));
        tag.put(LEDGER,data.copy(data.load(tag,owner),leads,Set.of(paper)).write());
        var done=read(paper);
        assertEquals(0,done.portable());
        assertEquals(2,done.ready());
        assertFalse(tag.contains(Claims.KEY));
        paid(Volume.SEA.choices.get(0),"materials");
        assertEquals(1,read(paper).ready());
    }
    @Test void currentlyHeldAlternativeSupersedesAnOlderOneButNotAMissingPattern(){
        var sherd="minecraft:angler_pottery_sherd";
        leads.add(WARM);
        history=new OutlookHistory(Mode.DIVE,Focus.ALL,Set.of("minecraft:sniffer_egg",sherd),Set.of(),Set.of(),Set.of(),false,false);
        var h=read("minecraft:wheat");
        assertEquals(1,h.samples(Source.CHECK));
        assertEquals(1,h.sites());
        assertEquals(0,h.patterns());
        assertEquals(sherd,h.samples().get(1).id());
        assertEquals(0,read(sherd).samples(Source.CHECK));
    }
    @Test void forecastSeparatesVolumeRewardsTrainingAndCompletion(){
        leads.addAll(Set.of(WELL,CRYPT,LANE,HEARTH));
        var h=read(brick);
        assertEquals(2,h.sites());
        assertEquals(Set.of(Mode.RUIN),h.training());
        assertEquals(1,h.rewards().size());
        assertTrue(h.endings().isEmpty());
        save(Set.of(WELL,LANE),Set.of());
        var next=read("minecraft:emerald","minecraft:music_disc_relic");
        assertEquals(1,next.ready());
        assertEquals(2,next.rewards().size());
        assertTrue(next.training().isEmpty());
        assertEquals(Set.of(Volume.SAND),next.endings());
        assertEquals(0,next.patterns());
        assertTrue(next.remaining().patterns(Mode.RUIN)>0);
    }
    @Test void lastSherdUnlocksMineTrainingOnceAndDoesNotRestampCompletedSites(){
        var patterns=new HashSet<>(TravelFrame.Paper.of(data).ids());
        var sherd="minecraft:blade_pottery_sherd";
        assertTrue(patterns.remove(sherd));
        save(valid,patterns);
        leads.addAll(valid);
        var plan=read(sherd);
        assertEquals(1,plan.patterns());
        assertEquals(0,plan.sites());
        assertEquals(Set.of(Mode.MINE),plan.training());
        assertTrue(plan.endings().isEmpty());
        assertEquals(0,plan.remaining().patterns(Mode.DIVE));
        patterns.add(sherd);
        save(valid,patterns);
        assertTrue(read(sherd).training().isEmpty());
        assertTrue(read(sherd).samples().isEmpty());
    }
    @Test void hiddenRelicNamesOnlyBecomeOffersAfterTheRealImpression(){
        var r=Relic.WELL_BRUSH;
        leads.addAll(Set.of(WELL,CRYPT,VAULT));
        String first=r.pairs.get(0).get(0),other=r.pairs.get(0).get(1),last=r.pairs.get(1).get(0);
        var h=read(first,other,bone);
        assertEquals(2,h.patterns());
        assertEquals(0,h.unlocks());
        assertEquals(1,h.remaining().relics().get(0).needs().size());
        h=read(first,other,last,bone);
        assertEquals(1,h.unlocks());
        assertTrue(h.rewards().stream().noneMatch(row->row.relic()!=null));
        assertEquals(0,h.ready());
        save(leads,Set.of(first,other,last));
        var current=read();
        assertEquals(0,current.unlocks());
        assertTrue(current.rewards().stream().anyMatch(row->row.relic()==r && !row.projected()));
        paid(r.node,"gear");
        assertTrue(read().rewards().stream().noneMatch(row->row.relic()!=null));
        paid(r.node,"materials");
        assertTrue(read().uncertain());
        assertTrue(read().rewards().stream().noneMatch(row->row.relic()!=null));
    }
    @Test void prematureOrBrokenClaimsAndAnotherOwnerNeverBecomeAvailable(){
        leads.addAll(valid);
        paid(Volume.SAND.choices.get(0),"gear");
        paid(Relic.WELL_BRUSH.node,"gear");
        var before=tag.copy();
        var forecast=read(brick,bone);
        assertEquals(0,forecast.ready());
        assertTrue(forecast.uncertain());
        assertEquals(before,tag);
        tag.putString(Claims.KEY,"keep");
        assertTrue(read(brick,bone).rewards().isEmpty());
        assertTrue(read(brick,bone).uncertain());
        tag.put(LEDGER,new Journal(UUID.randomUUID(),Set.of(COLD),Set.of()).write());
        assertThrows(IllegalArgumentException.class,()->read(paper));
        assertEquals("keep",tag.getString(Claims.KEY));
    }
    @Test void projectedNeedsMatchTheExistingCopyRoutineForMixedPersonalHistories(){
        var random=new Random(620);
        var all=data.pages().values().stream().flatMap(page->page.items().stream()).distinct().toList();
        for(int run=0;run<512;run++){
            var known=EnumSet.noneOf(Site.class);
            leads.clear();
            for(var s:Site.values()){
                if(random.nextBoolean())known.add(s);
                if(random.nextBoolean())leads.add(s);
            }
            var old=new HashSet<String>();
            var bag=new HashSet<String>();
            for(var id:all){
                if(random.nextBoolean())old.add(id);
                if(random.nextBoolean())bag.add(id);
            }
            var base=data.copy(new Journal(owner,Set.of(),Set.of()),known,old);
            tag.put(LEDGER,base.write());
            var unchanged=tag.copy();
            var preview=OutlookResearch.read(data,tag,owner,valid,leads,bag,history);
            assertEquals(unchanged,tag);
            var after=data.copy(base,leads,bag);
            assertEquals(after.sites().size()-base.sites().size(),preview.sites());
            assertEquals(after.patterns().size()-base.patterns().size(),preview.patterns());
            var simulated=tag.copy();
            simulated.put(LEDGER,after.write());
            assertEquals(GoalBook.read(data,simulated,owner,valid,leads,bag),preview.remaining());
            assertEquals(Arrays.stream(Relic.values()).filter(r->r.ready(after) && !r.ready(base)).count(),preview.unlocks());
            assertEquals(preview.samples().size(),preview.samples().stream().map(OutlookResearch.Sample::id).distinct().count());
            assertTrue(preview.samples().stream().allMatch(s->bag.contains(s.id()) && leads.containsAll(s.sites())));
        }
    }
}
