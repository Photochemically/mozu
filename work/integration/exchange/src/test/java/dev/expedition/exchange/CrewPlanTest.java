package dev.expedition.exchange;

import java.util.*;
import java.util.function.BiPredicate;
import java.nio.file.*;
import com.google.gson.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.CrewPlan.Job.*;
import static dev.expedition.exchange.CrewPlan.Wish.*;
import static dev.expedition.exchange.FieldKits.Mode;

class CrewPlanTest {
    final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID();
    final FieldLogistics policy=new FieldLogistics(4,16,5);
    final SupplyTeams teams=new SupplyTeams();
    final BiPredicate<UUID,UUID> near=(leader,id)->true;
    final SupplyTeams.Group solo=teams.create(a,Mode.RUIN,true,0,policy);
    final SupplyTeams.Group pair=teams.join(b,solo.code(),1,policy,near);
    final CrewRules all=new CrewRules(true,true,true);
    final CrewRules.Options options=all.options(Mode.RUIN,true,true,true);
    SupplyTeams.Group edit(UUID who,Edit edit){
        var g=teams.current(who,3);
        var updated=teams.change(who,g.plan().revision(),edit,options,3,near);
        assertNotNull(updated);
        if(!g.plan().equals(updated.plan()) && edit.change()!=Change.READ)
            assertNotEquals(g.plan().revision(),updated.plan().revision());
        assertEquals(pair.until(),updated.until());
        return updated;
    }
    @Test void policyIsOptionalStrictAndIsolated()throws Exception{
        var original=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"field_coordination.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/coordination.json");
        assertEquals(all,CrewRules.read(original));
        for(String key:List.of("directions","tools","supplies","unexpected","empty","extra","missing")){
            var data=original.deepCopy();
            var rows=data.getAsJsonArray("coordination");
            switch(key){
                case "missing" -> rows.get(0).getAsJsonObject().remove("tools");
                case "empty" -> rows.remove(0);
                case "extra" -> rows.add(rows.get(0).deepCopy());
                default -> rows.get(0).getAsJsonObject().addProperty(key,"true");
            }
            var trip=DepartureTest.file();
            var load=Catalog.load(k->switch(k){
                case "coordination" -> data;
                case "departures" -> trip;
                default -> null;
            },k->false,(k,error)->assertEquals("coordination",k));
            assertEquals(List.of("coordination"),load.invalid());
            assertFalse(load.coordination().enabled());
            assertTrue(load.departure().enabled());
        }
    }
    @Test void allRouteSwitchesOfferOnlyRelevantChoices(){
        for(var mode:Mode.values())for(int i=0;i<64;i++){
            boolean directions=(i&1)>0,tools=(i&2)>0,supply=(i&4)>0,traces=(i&8)>0,animals=(i&16)>0,powder=(i&32)>0;
            var rules=new CrewRules(directions,tools,supply);
            var o=rules.options(mode,traces,animals,powder);
            boolean dig=mode==Mode.RUIN || mode==Mode.DIVE;
            assertEquals(directions || tools || supply,rules.enabled());
            assertEquals(directions,o.wishes().contains(SURVEY));
            assertEquals(directions && traces,o.wishes().contains(SITES));
            assertEquals(directions && traces && dig,o.wishes().contains(PATTERNS));
            assertEquals(directions && traces && mode!=Mode.PATH,o.wishes().contains(RELICS));
            assertEquals(directions && animals,o.wishes().contains(WATCH));
            assertEquals(tools,o.jobs().contains(GLASS));
            assertEquals(tools && dig,o.jobs().contains(BRUSH));
            assertEquals(tools && animals,o.jobs().contains(BOOK));
            assertEquals(tools && mode==Mode.PATH,o.jobs().contains(COMPASS));
            assertEquals(supply,o.jobs().contains(LIGHTS));
            assertEquals(supply,o.jobs().contains(MEALS));
            assertEquals(supply && powder,o.jobs().contains(POWDERS));
        }
    }
    @Test void nobodySharesByDefaultAndTiesRemainJoint(){
        assertFalse(pair.plan().has(a));
        assertEquals(List.of(),pair.plan().leading());
        assertNotNull(teams.join(c,pair.code(),2,policy,near));
        edit(a,Edit.share(WATCH));
        assertEquals(List.of(SITES,WATCH),edit(b,Edit.share(SITES)).plan().leading());
        assertEquals(List.of(WATCH),edit(c,Edit.share(WATCH)).plan().leading());
        var newPlan=edit(a,Edit.share(SITES)).plan();
        assertEquals(List.of(SITES),newPlan.leading());
        assertEquals(3,newPlan.wishes().size());
        assertThrows(UnsupportedOperationException.class,()->newPlan.wishes().clear());
        assertEquals(List.of(SITES,WATCH),edit(a,Edit.hide()).plan().leading());
        assertFalse(pair.plan().has(a));
    }
    @Test void directionAndDutyAreIndependentAndPrimaryPassesToNextVolunteer(){
        edit(b,Edit.share(PATTERNS));
        edit(b,Edit.duty(BRUSH,true));
        edit(b,Edit.duty(BRUSH,true));
        edit(a,Edit.duty(BRUSH,true));
        var hidden=edit(b,Edit.hide()).plan();
        assertTrue(hidden.wishes().isEmpty());
        assertEquals(List.of(b,a),hidden.volunteers(BRUSH));
        assertThrows(UnsupportedOperationException.class,()->hidden.volunteers(BRUSH).clear());
        assertEquals(List.of(a),edit(b,Edit.duty(BRUSH,false)).plan().volunteers(BRUSH));
        edit(b,Edit.share(RELICS));
        edit(b,Edit.duty(MEALS,true));
        var left=edit(b,Edit.clear()).plan();
        assertFalse(left.has(b));
        assertTrue(left.takes(a,BRUSH));
    }
    @Test void previewAndFailedJoinNeverReadOrChangeTheBoardAndANewAudienceStartsBlank(){
        var first=edit(a,Edit.share(WATCH));
        assertNull(teams.join(c,first.code(),4,policy,(l,id)->false));
        assertEquals(new SupplyTeams.Invite(a,Mode.RUIN,true),teams.preview(c,first.code(),5,policy,near));
        assertNull(teams.current(c,5));
        assertEquals(first,teams.current(a,5));
        var next=teams.join(c,first.code(),6,policy,near);
        assertTrue(next.plan().wishes().isEmpty());
        assertTrue(next.plan().duties().isEmpty());
        assertNotEquals(first.plan().revision(),next.plan().revision());
        assertNull(teams.change(a,first.plan().revision(),Edit.share(RELICS),options,7,near));
        assertEquals(next,teams.current(c,7));
    }
    @Test void staleClicksAcrossLeaveRejoinRecreateCannotPublish(){
        var old=edit(b,Edit.share(RELICS));
        var oldToken=old.plan().revision();
        assertTrue(teams.leave(b));
        assertFalse(teams.current(a,4).plan().has(b));
        assertTrue(teams.join(b,old.code(),5,policy,near).plan().wishes().isEmpty());
        assertNull(teams.change(b,oldToken,Edit.share(WATCH),options,5,near));
        teams.clear();
        assertNull(teams.current(a,6));
        var fresh=teams.create(b,Mode.PATH,false,8,policy);
        assertNull(teams.change(b,oldToken,Edit.duty(MEALS,true),options,9,near));
        assertEquals(fresh,teams.current(b,9));
    }
    @Test void onlyCurrentMembersCanChangeThemselvesAndCannotReplayOrActAcrossTeams(){
        UUID revision=pair.plan().revision();
        assertNull(teams.change(c,revision,Edit.share(WATCH),options,1,near));
        var other=teams.create(c,Mode.RUIN,true,2,policy);
        assertNull(teams.change(c,revision,Edit.share(WATCH),options,2,near));
        assertNull(teams.change(a,other.plan().revision(),Edit.share(WATCH),options,2,near));
        var changed=edit(a,Edit.share(WATCH));
        assertNull(teams.change(b,revision,Edit.clear(),options,4,near));
        assertEquals(changed,teams.current(b,4));
        assertEquals(other,teams.current(c,4));
        assertThrows(IllegalArgumentException.class,()->pair.with(pair.members(),pair.plan().edit(d,Edit.share(WATCH))));
    }
    @Test void staleRangeDeathAndTimeNeverExtendConsent(){
        edit(b,Edit.duty(BOOK,true));
        var live=edit(a,Edit.duty(BOOK,true));
        assertNull(teams.change(a,live.plan().revision(),Edit.share(WATCH),options,4,(owner,id)->!id.equals(b)));
        var remaining=teams.current(a,5);
        assertEquals(List.of(a),remaining.plan().volunteers(BOOK));
        assertNull(teams.current(b,5));
        assertNull(teams.change(a,remaining.plan().revision(),Edit.share(SITES),options,live.until(),near));
        assertNull(teams.current(a,live.until()));
        var next=teams.create(a,Mode.RUIN,false,live.until()+1,policy);
        assertNull(teams.change(a,next.plan().revision(),Edit.share(WATCH),options,live.until()+2,(x,y)->false));
        assertNull(teams.current(a,live.until()+3));
    }
    @Test void policyCannotBeBypassedByManualCommands(){
        var locked=CrewRules.OFF.options(Mode.RUIN,true,true,true);
        assertThrows(IllegalArgumentException.class,()->new Edit(Change.CLEAR,WATCH,null));
        assertThrows(IllegalArgumentException.class,()->new Edit(Change.SHARE,WATCH,BOOK));
        for(var edit:List.of(Edit.duty(POWDERS,true),Edit.share(WATCH),Edit.duty(BRUSH,true))){
            assertNull(teams.change(b,pair.plan().revision(),edit,locked,2,near));
            assertEquals(pair,teams.current(a,2));
        }
        assertNull(teams.change(a,pair.plan().revision(),Edit.duty(COMPASS,true),options,3,near));
    }
    @Test void parallelAcknowledgmentsDoNotRaceAndConsentIsNotReadiness(){
        var start=edit(a,Edit.share(PATTERNS));
        var rev=start.plan().revision();
        assertNotNull(teams.change(a,rev,Edit.check(true),options,4,near));
        var both=teams.change(b,rev,Edit.check(true),options,4,near);
        assertEquals(Set.of(a,b),both.plan().checked());
        assertFalse(both.plan().has(b));
        assertEquals(List.of(BRUSH),both.plan().openTools(Mode.RUIN,options));
        var same=teams.change(a,rev,Edit.share(PATTERNS),options,5,near);
        assertEquals(both,same);
        var withdrawn=teams.change(b,rev,Edit.clear(),options,6,near);
        assertEquals(Set.of(a),withdrawn.plan().checked());
        assertNull(teams.change(b,rev,Edit.check(true),options,7,near));
        assertEquals(PATTERNS,withdrawn.plan().wishes().get(a));
    }
    @Test void changedProposalNewVolunteerAndSilentDepartureRevokeReadReceipts(){
        edit(a,Edit.check(true));
        assertTrue(edit(b,Edit.share(WATCH)).plan().checked().isEmpty());
        edit(a,Edit.check(true));
        assertTrue(edit(b,Edit.duty(BOOK,true)).plan().checked().isEmpty());
        edit(b,Edit.check(true));
        assertTrue(edit(b,Edit.clear()).plan().checked().isEmpty());
        var prior=edit(a,Edit.check(true));
        teams.leave(b);
        assertTrue(teams.current(a,4).plan().checked().isEmpty());
        assertNotEquals(prior.plan().revision(),teams.current(a,4).plan().revision());
    }
    @Test void uncoveredToolsAreDrivenOnlyByPublishedInterests(){
        var plan=edit(a,Edit.share(WATCH)).plan();
        assertEquals(List.of(GLASS,BOOK),plan.openTools(Mode.RUIN,options));
        edit(b,Edit.share(SURVEY));
        var next=edit(a,Edit.duty(GLASS,true)).plan();
        assertEquals(List.of(BOOK),next.openTools(Mode.RUIN,options));
        assertTrue(next.openTools(Mode.RUIN,new CrewRules(true,false,true).options(Mode.RUIN,true,true,true)).isEmpty());
        assertTrue(edit(b,Edit.duty(BOOK,true)).plan().openTools(Mode.RUIN,options).isEmpty());
    }
    @Test void brigadierParsesEveryButtonAndRejectsTargetsAndUnstructuredText(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        var ok=new ArrayList<>(List.of(""," share"," tools"," supplies"," me"," clear"," hide"," read"," unread"));
        for(var w:Wish.values())ok.add(" share "+w.name().toLowerCase(Locale.ROOT));
        for(var j:Job.values())for(String branch:List.of(" take "," release "))ok.add(branch+j.name().toLowerCase(Locale.ROOT));
        for(var suffix:ok){
            boolean writes=suffix.split(" ").length>2 || List.of(" clear"," hide"," read"," unread").contains(suffix);
            String cmd="trip plan"+suffix+(writes?" "+pair.plan().revision():"");
            var result=d.parse(cmd,(CommandSourceStack)null);
            assertFalse(result.getReader().canRead(),cmd);
            assertNotNull(result.getContext().getCommand(),cmd);
        }
        for(var cmd:List.of("take","share patterns","share free text","invite @a","take other brush","clear @s extra","take glass 1 2","share @p")){
            var result=d.parse("trip plan "+cmd,(CommandSourceStack)null);
            assertTrue(result.getReader().canRead() || result.getContext().getCommand()==null,cmd);
        }
    }
}
