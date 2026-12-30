package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.util.*;
import java.nio.file.*;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.GearDecision.*;
import static dev.expedition.exchange.GearDecision.Way.*;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.Weaves.Quality;
import static dev.expedition.exchange.ArmorSets.Family.*;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.GearPlanMenu.Query;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.PartFitPlan.Input;

class GearDecisionTest {
    static final Supply IRON=Supply.plain("test:metal");
    static final Reserve NONE=new Reserve(0,0,0,0);
    static final Plan EMPTY=solve(List.of(),Map.of());
    static RepairWatch.Wear wear(int max,int left){return new RepairWatch.Wear("test:gear",max,max-left);}
    static Job job(String name,int max,int damage,Step... options){
        return new Job(name,max,damage,Arrays.stream(options).map(step->new Route(step)).toList());
    }

    @Test void moduleRequiresExactLimitsAndDoesNotEnableItsPeers()throws Exception{
        var file=Path.of(System.getProperty("modulesDir"),"gear_decisions.json");
        var data=JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/decisions.json");
        assertTrue(GearDecision.read(data));
        var loaded=Catalog.load(s->s.equals("decisions")?data:null,s->false,(n,e)->fail(n));
        assertTrue(loaded.decisions());
        assertFalse(loaded.roster() || loaded.loadout() || loaded.fitting());
        assertFalse(Catalog.load(s->null,s->false,(n,e)->fail(n)).decisions());
        for(var key:List.of("parts","schema","page","spares","equip")){
            var bad=data.deepCopy();bad.addProperty(key,3);
            var invalid=Catalog.load(s->s.equals("decisions")?bad:null,s->false,(n,e)->assertEquals("decisions",n));
            assertFalse(invalid.decisions());
            assertEquals(List.of("decisions"),invalid.invalid());
        }
    }
    @Test void realCommandTreeAllTargetsModesAndMenuButtons(){
        var d=new com.mojang.brigadier.CommandDispatcher<CommandSourceStack>();
        d.register(GearPlanMenu.commands());
        var root=d.parse("plan",(CommandSourceStack)null);
        assertNotNull(root.getContext().getCommand());
        for(var slot:GearPlanMenu.TARGETS)for(String suffix:List.of(""," 7"," 0 37"," 37 9 10"))
            for(var mix:List.of(""," mix"))for(var action:List.of(""," spare 1"," part 7"," details"," mark")){
                var line="plan "+slot+suffix+mix+action;
                var parsed=d.parse(line,(CommandSourceStack)null);
                assertFalse(parsed.getReader().canRead(),line);
                assertNotNull(parsed.getContext().getCommand(),line);
            }
        for(var slot:RepairWatch.SLOTS)assertEquals(switch(slot){
            case OFFHAND->"offhand";case MAINHAND->"hand";default->slot.name().toLowerCase(Locale.ROOT);
        },GearPlanMenu.key(slot));
        var plus=d.parse("plan hand 0 37 mix plus 2",(CommandSourceStack)null);
        assertNotNull(plus.getContext().getCommand());
        assertFalse(plus.getReader().canRead());
    }
    @Test void rejectsExtraInputSlotsAndAmbiguousBranches(){
        var d=new com.mojang.brigadier.CommandDispatcher<CommandSourceStack>();
        d.register(GearPlanMenu.commands());
        for(var suffix:List.of(" -1"," 38"," 10 0"," 1 1 38"," 1 2 3 4"," 3 plus 1"," plus 1"," spare 8"," mix part 0",
            " 1 2 3 plus 1"," 10 37 details mix"," mark mix"," mix mark details")){
            var parsed=d.parse("plan feet"+suffix,(CommandSourceStack)null);
            assertTrue(parsed.getReader().canRead(),suffix);
        }
        assertThrows(IllegalArgumentException.class,()->new Query("other",0,0,0));
        assertThrows(IllegalArgumentException.class,()->new Query("hand",0,0,12));
    }
    @Test void changingFirstPartClearsSecondButRetainsSpareAndMode(){
        var request=new Query("head",0,0,0);
        assertEquals("gear plan head",request.path());
        var first=request.pick("part",37);
        assertEquals("gear plan head 0 37",first.path());
        var pair=first.pick("plus",7).pick("spare",12);
        assertEquals("gear plan head 12 37 7 mix",pair.mode(true));
        assertEquals("gear plan head 12 19",pair.pick("part",19).path());
        assertEquals("gear plan held 0 10 37",GearPlanMenu.fitLink(HEAD,List.of(PartFitTest.FIRST,PartFitTest.SECOND)));
        assertEquals("gear plan hand 0 37",GearPlanMenu.fitLink(MAINHAND,List.of(PartFitTest.SECOND)));
    }
    @Test void highestFractionThenAbsoluteDurabilityThenLowestIndexWithoutIntOverflow(){
        var items=new ArrayList<>(List.of(new Spare(1,wear(1000,999)),new Spare(8,wear(100,100)),
            new Spare(9,wear(10000000,10000000)),new Spare(3,wear(10000000,10000000)),new Spare(4,wear(10000000,9999999))));
        items.sort(ORDER);
        assertEquals(List.of(3,9,8,4,1),items.stream().map(Spare::index).toList());
        assertThrows(IllegalArgumentException.class,()->new Spare(0,wear(10,0)));
    }
    @Test void eachStrategyStartsFreshAndSpareOnlyMovesOldPieceOnce(){
        var frame=PartFitTest.frame(4);
        var fit=frame.refit("fitted",HEAD,Map.of(4,"one less",36,"empty"));
        var swap=frame.preview(List.of(new Pick(10,HEAD)));
        assertEquals("helm",frame.at(HEAD));
        assertEquals("gear",frame.at(MAINHAND));
        assertEquals("off",frame.at(OFFHAND));
        assertEquals("fitted",fit.at(HEAD));
        assertEquals("one less",fit.at(MAINHAND));
        assertEquals("empty",fit.at(OFFHAND));
        assertFalse(fit.bag().contains("helm"));
        assertEquals("slot10",swap.at(HEAD));
        assertEquals("helm",swap.source(10));
        assertEquals("gear",swap.at(MAINHAND));
        assertEquals("off",swap.at(OFFHAND));
    }
    @Test void heldArmorStartsWithIdenticalDisplacementInEachBranch(){
        var hand=PartFitTest.frame(4);
        for(var slot:List.of(HEAD,CHEST,LEGS,FEET)){
            var before=hand.preview(List.of(new Pick(4,slot)));
            var fit=before.refit("fitted",slot,Map.of(9,"empty"));
            var swap=before.preview(List.of(new Pick(36,slot)));
            for(var frame:List.of(before,fit,swap)){
                assertEquals(hand.at(slot),frame.at(MAINHAND));
                assertEquals(hand.at(slot),frame.source(4));
            }
            assertEquals("gear",swap.at(OFFHAND));
            assertEquals("off",swap.at(slot));
            assertEquals(hand.fitted("fitted",slot,Map.of(9,"empty")),fit);
        }
    }
    @Test void equippedArmorCanUseAnySourceIncludingSelectedButToolCannotConsumeItself(){
        for(int h=0;h<9;h++)for(int i=0;i<=36;i++){
            var source=PartFitTest.frame(h);
            var next=source.refit("assembled",LEGS,Map.of(i,"one less"));
            for(int j=0;j<=36;j++)assertEquals(i==j?"one less":source.source(j),next.source(j));
            assertEquals("assembled",next.at(LEGS));
            var pick=new Input(i,PartFitTest.FINISH);
            assertEquals(PartFitTest.ARMOR.swap(pick.part()),PartFitPlan.worn(PartFitTest.ARMOR,List.of(pick)).expected());
            if(i!=h)assertEquals(source.fitted("tool",MAINHAND,Map.of(i,"empty")),source.refit("tool",MAINHAND,Map.of(i,"empty")));
        }
        assertThrows(IllegalArgumentException.class,()->PartFitPlan.worn(PartFitTest.TOOL,List.of(PartFitTest.SECOND)));
        var frame=PartFitTest.frame(0);
        assertThrows(IllegalArgumentException.class,()->frame.refit("tool",MAINHAND,Map.of(0,"empty")));
        assertThrows(IllegalArgumentException.class,()->frame.refit("shield",OFFHAND,Map.of(9,"empty")));
        assertThrows(IllegalArgumentException.class,()->frame.refit("assembled",HEAD,Map.of(37,"empty")));
        assertThrows(IllegalArgumentException.class,()->frame.refit("assembled",HEAD,Map.of()));
    }
    @Test void nativeRepairsWaitForFullStackWhileIndustrialRepairsCanAdvance(){
        var nativeStep=vanilla(IRON,1000,750,0,64);
        var industry=ordinary(new Maintenance.Rule(IRON.id(),25,250,2,2),1000,750,0);
        var stock=Map.of(IRON,1);
        var a=solve(List.of(job("a",1000,750,nativeStep)),stock);
        var b=solve(List.of(job("a",1000,750,industry)),stock);
        assertEquals(250,projected(wear(1000,250),a,"a"));
        assertEquals(500,projected(wear(1000,250),b,"a"));
        assertEquals(-1,projected(wear(1000,250),b,"b"));
        assertEquals(-1,projected(wear(1001,250),a,"a"));
        assertEquals(1000,projected(wear(1000,1000),a,"a"));
        assertEquals(1000,projected(wear(1000,250),solve(List.of(job("a",1000,750,nativeStep)),Map.of(IRON,3)),"a"));
    }
    @Test void restoredLinkRequiresEveryDamagedFaradayPieceAndRoundsOddMaxUp(){
        var suit=new ArmorSets.Result(Map.of(FARADAY,2,THREAD,2),Set.of(THREAD));
        var current=LoadoutReviewTest.state(suit,Map.of());
        var step=new Step(Method.GRID,IRON,1,1,0,null);
        var jobs=List.of(job("head",101,51,step),job("feet",101,51,step));
        var shortPlan=solve(jobs,Map.of(IRON,1));
        var funded=solve(jobs,Map.of(IRON,2));
        for(var plan:List.of(EMPTY,shortPlan))
            assertFalse(serviced(current,plan,Set.of("feet","head")).suit().linked());
        assertTrue(serviced(current,funded,Set.of("feet","head")).suit().linked());
        assertFalse(current.suit().linked());
        assertFalse(serviced(current,funded,Set.of()).suit().linked());
        var noMending=LoadoutReviewTest.state(new ArmorSets.Result(suit.counts(),Set.of()),Map.of());
        assertFalse(serviced(noMending,funded,Set.of("feet","head")).suit().linked());
    }
    @Test void actualHandThresholdUsesOnlyTheMatchingDurabilityRow(){
        var low=new Weaves.Rule(Weaves.Effect.LOW,List.of(new Weaves.Part(Weaves.Slot.rod,Weaves.Material.mutant_bone)),12);
        var table=new Weaves(List.of(low));
        var now=new LoadoutReview.Effects(LoadoutReviewTest.EMPTY,new Weaves.Worn(Map.of()),PartFitTest.TOOL,
            new Weaves.Job(10,false,false,25,100),Set.of(),LoadoutReviewTest.AIR);
        var material=new Step(Method.GRID,IRON,1,1,0,null);
        var job=job(RepairWatch.place(MAINHAND),100,75,material);
        assertEquals(12,serviced(now,EMPTY,Set.of()).work(table));
        var next=serviced(now,solve(List.of(job),Map.of(IRON,1)),Set.of());
        assertEquals(0,next.work(table));
        assertTrue(LoadoutReview.diff(now,next,table,LimboGuard.NONE).stream().anyMatch(LoadoutReview.Change::lost));
        var mismatch=job(job.place(),100,74,material);
        assertEquals(12,serviced(now,solve(List.of(mismatch),Map.of(IRON,1)),Set.of()).work(table));
    }
    @Test void unresolvedOrUnreadableItemsCannotBeAdvertisedAsFreeFullRepairs(){
        var missing=solve(List.of(job("a",120,50)),Map.of());
        assertEquals(0,missing.missing());
        var facts=Facts.of(KEEP,missing,false,List.of(),Fees.ZERO,false,false,false);
        assertFalse(facts.complete());
        assertFalse(Facts.of(FIT,EMPTY,true,List.of(),Fees.ZERO,true,true,false).complete());
        assertTrue(Facts.of(SWAP,EMPTY,false,List.of(),Fees.ZERO,true,false,false).complete());
        assertTrue(hints(List.of(facts),true,false).get(0).contains("没有确认"));
    }
    @Test void reserveTracksExactInputsAndNeverSpendsTheLastStone(){
        var stone=Supply.plain("test:stone");
        var kit=new Supply("test:kit",Quality.NONE,7);
        var grade=new Supply("test:grade",Quality.A,-1);
        var a=job("a",100,20,new Step(Method.STONE,stone,1,20,0,null));
        var b=job("b",100,20,new Step(Method.KIT,kit,1,20,0,null));
        var c=job("c",100,20,new Step(Method.SMITH,grade,2,20,0,null));
        var parts=List.of(PartFitTest.FIRST,PartFitTest.SECOND);
        var single=solve(List.of(a,b,c),Map.of(stone,1,kit,1,grade,2));
        assertEquals(new Reserve(2,2,0,1),Reserve.count(single,parts));
        var extra=solve(List.of(a,b,c),Map.of(stone,2,kit,1,grade,2));
        assertEquals(new Reserve(2,2,1,1),Reserve.count(extra,parts));
        assertTrue(Reserve.count(EMPTY,List.of()).spared());
    }
    @Test void compareOnlyLikeForLikeMaintenanceIncludingGradeAndKitSlot(){
        var grade=new Supply(IRON.id(),Quality.A,-1);
        var kit1=new Supply("test:kit",Quality.NONE,3);
        var kit2=new Supply("test:kit",Quality.NONE,5);
        var single=new Plan(List.of(),Map.of(IRON,new Need(1,1)),false);
        var more=new Plan(List.of(),Map.of(IRON,new Need(2,2)),false);
        var other=new Plan(List.of(),Map.of(grade,new Need(2,2)),false);
        var both=new Plan(List.of(),Map.of(IRON,new Need(1,1),grade,new Need(2,2)),false);
        assertTrue(lighter(EMPTY,single));
        assertTrue(lighter(single,more));
        assertTrue(lighter(single,both));
        assertFalse(lighter(more,single));
        assertFalse(lighter(more,both));
        assertFalse(lighter(single,single));
        assertFalse(lighter(single,other));
        assertFalse(lighter(new Plan(List.of(),Map.of(kit1,new Need(1,1)),false),
            new Plan(List.of(),Map.of(kit2,new Need(1,1)),false)));
        assertFalse(lighter(single,new Plan(List.of(),more.needs(),true)));
        assertFalse(lighter(EMPTY,new Plan(List.of(),Map.of(IRON,new Need(2,1)),false)));
        assertFalse(lighter(solve(List.of(job("a",100,5)),Map.of()),single));
    }
    @Test void changedEnchantmentsAffixesAndGemsWarnWithoutRevealingPrivateData(){
        var tag=new net.minecraft.nbt.CompoundTag();
        var list=new net.minecraft.nbt.ListTag();
        var enchant=new net.minecraft.nbt.CompoundTag();
        enchant.putString("id","test:private");
        list.add(enchant);
        tag.put("Enchantments",list);
        var affix=new net.minecraft.nbt.CompoundTag();
        affix.putInt("sockets",2);
        affix.putString("gems","test:secret");
        tag.put("affix_data",affix);
        var same=tag.copy();
        same.putInt("Damage",500);
        assertEquals("",upgrades(tag,same));
        assertEquals("",upgrades(null,tag));
        String both=upgrades(tag,null);
        assertTrue(both.contains("附魔") && both.contains("神化"));
        assertFalse(both.contains("private") || both.contains("secret"));
        same.getCompound("affix_data").remove("gems");
        assertTrue(upgrades(tag,same).startsWith("神化"));
        var removed=tag.copy();
        removed.remove("Enchantments");
        assertEquals("附魔",upgrades(tag,removed));
    }
    @Test void postponingPartialNativeServiceCannotRestoreFaradayInExistingSwapView(){
        var suit=new ArmorSets.Result(Map.of(FARADAY,2,THREAD,2),Set.of(THREAD));
        var state=LoadoutReviewTest.state(suit,Map.of());
        var piece=job("head",1000,750,vanilla(IRON,1000,750,0,64));
        var few=solve(List.of(piece),Map.of(IRON,1));
        assertEquals(500,few.rows().get(0).after());
        assertEquals(250,few.rows().get(0).advised());
        assertFalse(serviced(state,few,Set.of("head")).suit().linked());
        assertTrue(LoadoutReview.maintenance(state,Weaves.EMPTY,Set.of("head"),few).get(0).contains("差 250"));
        var full=solve(List.of(piece),Map.of(IRON,3));
        assertTrue(serviced(state,full,Set.of("head")).suit().linked());
        assertTrue(LoadoutReview.maintenance(state,Weaves.EMPTY,Set.of("head"),full).get(0).contains("可恢复"));
    }
    @Test void scarcityAbilityLossAndExperienceRemainIndependent(){
        var keep=new Facts(KEEP,true,false,NONE,10,true);
        var fit=new Facts(FIT,true,false,new Reserve(1,0,0,0),2,false);
        var swap=new Facts(SWAP,false,false,NONE,0,false);
        var result=hints(List.of(keep,fit,swap),true,false);
        assertEquals(4,result.size());
        assertTrue(result.get(0).contains("修原件、换部件"));
        assertTrue(result.get(1).endsWith("修原件"));
        assertTrue(result.get(2).endsWith("换部件"));
        assertTrue(result.get(3).contains("换部件（2 点）"));
        for(var line:result)assertFalse(line.contains("换整件"));
    }
    @Test void nativeStockSweepKeepsAvailabilityAndSpendingAdviceSeparate(){
        for(int max:new int[]{4,99,100,101,1000,9999999})for(int damage:new int[]{1,max/4,max/2,max-1,max}){
            var step=vanilla(IRON,max,damage,0,64);
            for(int have=0;have<=step.units()+1;have++){
                var plan=solve(List.of(job("a",max,damage,step)),Map.of(IRON,have));
                var row=plan.rows().get(0);
                boolean enough=have>=step.units();
                int now=max-damage;
                assertEquals(enough,plan.ready()==1);
                assertEquals(now+Math.min(damage,(max/4)*have),row.after());
                assertEquals(enough?max:now,projected(wear(max,now),plan,"a"));
                assertEquals(have==0 || enough,row.splitNote().isEmpty());
                assertEquals(Math.max(0,step.units()-have),plan.missing());
            }
        }
    }
    @Test void omitLowestFeeAdviceForMissingConversionsTruncationCreativeAndTies(){
        var a=new Facts(KEEP,true,false,NONE,1,false);
        for(var b:List.of(new Facts(FIT,true,false,NONE,-1,false),new Facts(FIT,true,true,NONE,0,false),
            new Facts(FIT,true,false,NONE,1,false)))
            assertEquals(1,hints(List.of(a,b),true,false).size());
        var tied=new Facts(FIT,true,false,NONE,1,false);
        var third=new Facts(SWAP,true,false,NONE,5,false);
        assertTrue(hints(List.of(a,tied,third),false,false).get(1).contains("修原件、换部件"));
        assertEquals(1,hints(List.of(a,third),false,true).size());
    }
}
