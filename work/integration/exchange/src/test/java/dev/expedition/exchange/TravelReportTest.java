package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelFrame.*;
import static dev.expedition.exchange.TravelFrame.Field.*;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.TravelReport.*;
import static dev.expedition.exchange.TravelReport.Topic.*;
import static dev.expedition.exchange.TravelReport.Metric.*;

class TravelReportTest {
    final UUID owner=UUID.randomUUID();
    final Discovery discovery;
    final Paper paper;
    final CompoundTag data=new CompoundTag();
    final Set<Site> valid=EnumSet.allOf(Site.class);
    final Set<Site> leads=EnumSet.noneOf(Site.class);
    TravelReportTest()throws Exception{
        discovery=Discovery.read(DiscoveryTest.data());
        paper=Paper.of(discovery);
    }
    TravelFrame snapshot(){
        var r=new TravelFrame.Reader();
        r.traces(discovery,data,owner,valid,leads);
        return r.frame();
    }
    TravelReport report(TravelFrame start,Mode mode,Focus focus){
        return compare(mode,focus,paper,start,snapshot());
    }
    void journal(Set<Site> sites,Set<String> patterns){
        data.put(Discovery.LEDGER,new Journal(owner,sites,patterns).write());
    }
    Goal goal(TravelReport r,Metric m){
        return r.goals().stream().filter(g->g.metric()==m).findFirst().orElseThrow();
    }
    void claim(Relic r,String type){
        var tag=data.getCompound(Claims.KEY);
        tag.putString(r.node.id(),type);
        data.put(Claims.KEY,tag);
    }
    @Test void bitAssignmentsAndRealRoutesRemainStable(){
        assertEquals(List.of(WELL,CRYPT,LANE,HEARTH,COLD,WARM,WRECK,QUAY,HEART,VAULT,VINE,GATE,LIBRARY,Site.ECHO),PLACES);
        assertEquals(List.of(Relic.WELL_BRUSH,Relic.TIDE_ROD,Relic.HUSH),OLD);
        assertEquals(20,SPECIES.size());
        assertEquals(20,new HashSet<>(SPECIES).size());
        assertEquals(20,paper.ids().size());
        int places=0,sherds=0,steps=0;
        for(var m:Mode.values()){
            var r=report(snapshot(),m,Focus.ALL);
            assertTrue(r.warnings().isEmpty());
            assertTrue(r.gains().isEmpty());
            assertTrue(r.goals().stream().allMatch(g->g.done()==0));
            for(var g:r.goals())switch(g.metric()){
                case PLACE -> places+=g.needed();
                case PIECE -> sherds+=g.needed();
                case STEP -> steps+=g.needed();
                default -> fail("unexpected objective");
            }
            assertEquals(PLACES.stream().filter(site->GoalBook.route(site)==m).count(),goal(r,PLACE).needed());
            var old=GoalBook.read(discovery,data,owner,valid,leads,Set.of());
            assertEquals(old.at(m).stream().mapToInt(GoalBook.Stop::missing).sum(),
                r.goals().stream().filter(g->g.metric()==PIECE).mapToInt(Goal::needed).sum());
        }
        assertEquals(14,places);assertEquals(20,sherds);assertEquals(9,steps);
    }
    @Test void aFreshLeadAndItsPrintMakeOneStoryAndPackContentsNeverCount(){
        var from=snapshot();
        leads.add(WELL);
        var lead=report(from,Mode.RUIN,Focus.SITES);
        assertEquals(1,lead.count(LEAD));
        assertEquals(0,goal(lead,PLACE).done());
        data.putString("Inventory","minecraft:brewer_pottery_sherd");
        var pending=snapshot();
        journal(Set.of(WELL),Set.of());
        var full=report(from,Mode.RUIN,Focus.SITES);
        assertEquals(List.of(new Gain(FOUND,"well",true)),full.gains());
        assertEquals(1,goal(full,PLACE).done());
        assertEquals(1,report(pending,Mode.RUIN,Focus.ALL).count(PRINT));
        assertEquals("地点 1",full.headline());
        assertTrue(report(snapshot(),Mode.RUIN,Focus.ALL).gains().isEmpty());
    }
    @Test void twoEligiblePatternsCountAsTwoFindsButOnlyOneRelicCondition(){
        var before=snapshot();
        var pair=Relic.WELL_BRUSH.pairs.get(0);
        leads.add(WELL);
        journal(Set.of(WELL),Set.copyOf(pair));
        var r=report(before,Mode.RUIN,Focus.POTTERY);
        assertEquals(PIECE,r.goals().get(0).metric());
        assertEquals(2,r.count(PATTERN));
        assertEquals(2,goal(r,PIECE).done());
        assertEquals(1,goal(r,STEP).done());
        assertEquals(1,r.count(PROGRESS));
        assertTrue(r.gains().contains(new Gain(PROGRESS,"0/3 → 1/3",true)));
        assertFalse(r.toString().contains(Relic.WELL_BRUSH.name));
        assertFalse(r.toString().contains(Relic.WELL_BRUSH.key()));
        assertFalse(r.toString().contains("skull_pottery_sherd"));
    }
    @Test void crossRouteAnonymousProgressThenUnlockThenReceiptAreDistinct(){
        var r=Relic.HUSH;
        var a=r.pairs.get(0).get(0);
        var b=r.pairs.get(1).get(0);
        var from=snapshot();
        journal(Set.of(HEARTH,COLD),Set.of(a,b));
        var report=report(from,Mode.DIVE,Focus.RELICS);
        assertEquals(1,goal(report,STEP).done());
        assertEquals(1,report.count(PROGRESS));
        assertEquals(1,goal(report,PIECE).done());
        assertTrue(report.gains().contains(new Gain(PATTERN,a,false)));
        assertFalse(report.gains().get(0).key().equals(a));
        var middle=snapshot();
        journal(Set.of(HEARTH,COLD,Site.ECHO),Set.of(a,b));
        var ready=report(middle,Mode.MINE,Focus.RELICS);
        assertEquals(1,ready.count(UNLOCK));
        assertEquals(new Goal(STEP,1,1),goal(ready,STEP));
        var earned=snapshot();
        claim(r,"gear");
        var taken=report(earned,Mode.MINE,Focus.RELICS);
        assertEquals(1,taken.count(CLAIM));
        assertEquals(new Goal(PICKUP,1,1),goal(taken,PICKUP));
        var both=report(from,Mode.MINE,Focus.RELICS);
        assertEquals(1,both.count(BOTH));
        assertEquals(0,both.count(UNLOCK,CLAIM));
        assertTrue(report(snapshot(),Mode.MINE,Focus.ALL).gains().isEmpty());
    }
    @Test void completeJournalClosesAllObjectivesAndPreservesOtherRoutesAsIncidental(){
        var from=snapshot();
        leads.addAll(valid);
        journal(valid,Set.copyOf(paper.ids()));
        for(var r:OLD)claim(r,"gear");
        var original=data.copy();
        for(var m:Mode.values()){
            var report=report(from,m,Focus.ALL);
            assertEquals(14,report.count(FOUND));
            assertEquals(20,report.count(PATTERN));
            assertEquals(3,report.count(BOTH));
            assertEquals(37,report.gains().size());
            assertEquals("新拓印 14 · 新陶纹 20 · 新合拓 3 · 领旧物 3",report.milestones());
            assertTrue(report.goals().stream().allMatch(g->g.done()==g.needed()));
            assertTrue(report.gains().stream().anyMatch(g->!g.related()));
            assertTrue(report(snapshot(),m,Focus.ALL).goals().isEmpty());
        }
        assertEquals(original,data);
    }
    @Test void badOwnershipIncompleteClaimsAndConfigurationChangesAreIsolated(){
        var from=snapshot();
        claim(Relic.WELL_BRUSH,"materials");
        var report=report(from,Mode.RUIN,Focus.ALL);
        assertFalse(report.warnings().isEmpty());
        assertTrue(report.gains().isEmpty());
        data.put(Discovery.LEDGER,new Journal(UUID.randomUUID(),Set.of(WELL),Set.of()).write());
        var foreign=report(from,Mode.RUIN,Focus.ALL);
        assertTrue(foreign.goals().isEmpty());
        assertFalse(foreign.warnings().isEmpty());
        var altered=new TravelFrame(from.marks(),fingerprint("other index"));
        assertFalse(compare(Mode.RUIN,Focus.ALL,paper,altered,from).warnings().isEmpty());
        assertTrue(compare(Mode.RUIN,Focus.ALL,null,from,from).goals().isEmpty());
        data.remove(Discovery.LEDGER);
        data.remove(Claims.KEY);
        leads.add(WELL);
        var prior=snapshot();
        leads.clear();
        assertFalse(report(prior,Mode.RUIN,Focus.ALL).warnings().isEmpty());
        valid.remove(HEARTH);
        assertFalse(report(from,Mode.RUIN,Focus.ALL).warnings().isEmpty());
    }
    TravelFrame wild(GoalRoster roster,Set<String> present){
        var reader=new TravelFrame.Reader();
        reader.animals(data,owner,Mode.RUIN,roster,present::contains);
        return reader.frame();
    }
    @Test void newlyStudiedCreaturesCountOnceAndUseTheDepartureRoster(){
        String a=SPECIES.get(0),b=SPECIES.get(1),c=SPECIES.get(2);
        var pool=new GoalRoster(Map.of(Mode.RUIN,Map.of(a,Set.of(2),b,Set.of(4))));
        var present=Set.copyOf(SPECIES);
        var j=new Bestiary.Journal(owner,Map.of()).observe(a,12,false,20,20);
        data.put(Bestiary.LEDGER,j.write());
        var from=wild(pool,present);
        var next=j.observe(a,6,false,20,20).observe(b,4,false,20,20).observe(b,4,false,20,20)
            .observe(c,20,false,20,20);
        data.put(Bestiary.LEDGER,next.write());
        var to=wild(GoalRoster.EMPTY,present);
        var report=compare(Mode.RUIN,Focus.ALL,null,from,to);
        assertEquals(new Goal(STUDY,2,2),goal(report,STUDY));
        assertEquals(List.of(new Gain(IDENTIFIED,a,true),new Gain(ENCOUNTER,b,true),new Gain(FIRST,c,false)),report.gains());
        assertEquals("生物 3",report.headline());
        assertEquals("初见 2 · 辨明 2",report.milestones());
        assertFalse(report.toString().contains(SPECIES.get(3)));
        var whole=compare(Mode.RUIN,Focus.WILD,null,from,to);
        assertEquals(new Goal(STUDY,20,2),goal(whole,STUDY));
        assertTrue(whole.gains().stream().allMatch(Gain::related));
        var lost=compare(Mode.RUIN,Focus.ALL,null,from,wild(pool,Set.of(a)));
        assertEquals(1,lost.count(IDENTIFIED));
        assertEquals(1,lost.gains().size());
        assertFalse(lost.warnings().isEmpty());
        var reversed=compare(Mode.RUIN,Focus.ALL,null,to,from);
        assertTrue(reversed.gains().isEmpty());
        assertFalse(reversed.warnings().isEmpty());
    }
    TravelFrame shore(int f,int tide,int echoes,int ruins){
        data.putInt(LimboSurvey.KEY,f);data.putInt(LimboTide.KEY,tide);
        data.putInt(LimboShore.KEY,echoes);data.putInt(LimboArchive.KEY,ruins);
        var reader=new TravelFrame.Reader();
        reader.limbo(data,true,true,true);
        return reader.frame();
    }
    @Test void everyLimboCombinationCountsOnlyCompletedBits(){
        var first=shore(0,0,0,0);
        for(int flags=0;flags<8192;flags++){
            var now=shore(flags&7,(flags>>3)&3,(flags>>5)&7,(flags>>8)&31);
            var r=compare(Mode.PATH,Focus.LIMBO,null,first,now);
            assertEquals(Integer.bitCount(flags),r.gains().size());
            assertEquals(Integer.bitCount(flags),r.goals().stream().mapToInt(Goal::done).sum());
            assertEquals(13,r.goals().stream().mapToInt(Goal::needed).sum());
            assertEquals(Integer.bitCount((flags>>8)&24),r.count(RARE));
            assertTrue(r.gains().stream().allMatch(Gain::related));
            assertTrue(r.warnings().isEmpty());
        }
        var sealed=compare(Mode.PATH,Focus.ALL,null,shore(7,3,7,31),shore(15,3,7,31));
        assertTrue(sealed.gains().isEmpty());
        var partial=compare(Mode.PATH,Focus.ALL,null,first,shore(8,3,0,31));
        assertFalse(partial.warnings().isEmpty());
        assertEquals(7,partial.gains().size());
        assertTrue(partial.goals().isEmpty());
        assertFalse(partial.gains().stream().anyMatch(Gain::related));
    }
    @Test void disabledProofCannotCreateAnUnlockOrRevealTheHiddenRelic(){
        var before=snapshot();
        valid.remove(WELL);
        var relic=Relic.WELL_BRUSH;
        journal(Set.of(WELL,CRYPT,VAULT),Set.of(relic.pairs.get(0).get(0),relic.pairs.get(1).get(0)));
        var r=report(before,Mode.RUIN,Focus.RELICS);
        assertTrue(r.warnings().contains("部分合拓来源待核"));
        assertEquals(0,r.count(UNLOCK,BOTH,PROGRESS));
        assertFalse(r.toString().contains(relic.key()));
    }
    @Test void storedIndexesContainNoHiddenNamesAndRejectAReorderedBestiary(){
        var reader=new TravelFrame.Reader();
        reader.animals(data,owner,Mode.RUIN,GoalRoster.EMPTY,id->true);
        reader.traces(discovery,data,owner,valid,leads);
        var frame=reader.frame();
        var tag=frame.write();
        for(var item:paper.ids())assertFalse(tag.toString().contains(item));
        for(var id:SPECIES)assertFalse(tag.toString().contains(id));
        assertEquals(frame,TravelFrame.read(tag));
        tag.putString("SpeciesOrder",fingerprint("replaced roster"));
        var old=TravelFrame.read(tag);
        assertEquals(BAD,old.get(PRESENT));
        var r=compare(Mode.RUIN,Focus.ALL,paper,old,frame);
        assertTrue(r.warnings().contains("异闻记录不全"));
        assertEquals(6,goal(r,PLACE).needed());
        assertTrue(r.gains().isEmpty());
    }
    @Test void wrongJournalCannotEraseIndependentFindsOrExposeNames(){
        data.put(Bestiary.LEDGER,new Bestiary.Journal(UUID.randomUUID(),Map.of(SPECIES.get(3),Bestiary.Rank.STUDIED)).write());
        var reader=new TravelFrame.Reader();
        reader.animals(data,owner,Mode.PATH,GoalRoster.EMPTY,k->true);
        var from=reader.frame();
        data.putInt(LimboShore.KEY,1);
        reader.limbo(data,true,true,true);
        var end=reader.frame();
        var first=new TravelFrame.Reader();
        first.animals(data,owner,Mode.PATH,GoalRoster.EMPTY,k->true);
        first.limbo(new CompoundTag(),true,true,true);
        var r=compare(Mode.PATH,Focus.ALL,null,first.frame(),end);
        assertEquals(BAD,from.get(PRESENT));
        assertEquals(List.of(new Gain(PHOTO,"1",false)),r.gains());
        assertFalse(r.warnings().isEmpty());
        assertFalse(r.toString().contains(SPECIES.get(3)));
    }
}
