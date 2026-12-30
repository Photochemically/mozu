package dev.expedition.exchange;

import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import java.nio.file.*;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.GearOutcome.*;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.Weaves.Quality;
import static org.junit.jupiter.api.Assertions.*;

class GearOutcomeTest {
    static final Supply METAL=Supply.plain("test:metal");
    static final Maintenance.Rule RULE=new Maintenance.Rule(METAL.id(),20,200,2,2);
    static final String HEAD_SLOT="头部";
    static Piece item(int left,int prior){
        return Piece.read("test:helmet",1000,left,prior,null);
    }
    static Job job(String where,Step... steps){
        return new Job(where,1000,900,List.of(new Route(steps)));
    }
    static Plan single(Step step,int stock){
        return solve(List.of(job(HEAD_SLOT,step)),Map.of(step.material(),stock));
    }
    static Budget budget(Plan plan){
        return Budget.quote(plan,Map.of(HEAD_SLOT,new Tariff(RULE,3)),x->x*x);
    }
    @Test void quickReturnMustConfirmTheSameEventExactlyOnce(){
        var first=item(100,3);
        var repaired=item(500,3);
        var takes=new Takes(Map.of(HEAD,new Goal(first,1000)),anvilPlan());
        var shift=new QuickTake(repaired);
        assertTrue(shift.stage(first,METAL,7));
        assertFalse(shift.stage(first,METAL,7));
        assertEquals(0,takes.visits());
        shift.finish(takes,repaired,n->n*n);
        shift.finish(takes,repaired,n->n*n);
        assertFalse(shift.stage(first,METAL,7));
        takes.accept(repaired,METAL,item(900,3),4,n->n*n);
        assertEquals(2,takes.visits());
        assertEquals(65,takes.points());
        assertEquals(0,takes.unknown());
    }
    @Test void noCreditForBlockedOrDifferentQuickOutput(){
        var first=item(100,3);
        var repaired=item(500,3);
        var takes=new Takes(Map.of(HEAD,new Goal(first,1000)),anvilPlan());
        var blocked=new QuickTake(repaired);
        blocked.finish(takes,null,n->n);
        assertFalse(blocked.stage(first,METAL,7));
        assertEquals(0,takes.unknown());
        for(var result:new Piece[]{null,item(501,3),item(500,4),Piece.EMPTY}){
            var shift=new QuickTake(repaired);
            assertTrue(shift.stage(first,METAL,7));
            shift.finish(takes,result,n->n);
        }
        assertEquals(4,takes.unknown());
        assertEquals(0,takes.visits());
        takes.accept(first,METAL,repaired,7,n->n);
        assertEquals(1,takes.visits());
    }
    @Test void strictResourceIsOptionalAndCannotForceOtherModules()throws Exception{
        var file=Path.of(System.getProperty("modulesDir"),"gear_receipts.json");
        var data=JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/receipts.json");
        assertTrue(GearOutcome.read(data));
        var loaded=Catalog.load(s->s.equals("receipts")?data:null,s->false,(n,e)->fail(n));
        assertTrue(loaded.receipts());
        assertFalse(loaded.decisions() || loaded.roster() || loaded.loadout() || loaded.fitting());
        assertFalse(Catalog.load(s->null,s->false,(n,e)->fail(n)).receipts());
        for(var field:List.of("minutes","slots","schema","player")){
            var bad=data.deepCopy();bad.addProperty(field,2);
            var rejected=Catalog.load(s->s.equals("receipts")?bad:null,s->false,(n,e)->assertEquals("receipts",n));
            assertFalse(rejected.receipts());
            assertEquals(List.of("receipts"),rejected.invalid());
        }
    }
    @Test void commandTreeKeepsOldRoutesAndLimitsMarksToTheCaller(){
        var tree=new CommandDispatcher<CommandSourceStack>();
        tree.register(GearPlanMenu.commands());
        tree.register(LoadoutDesk.commands());
        tree.register(RepairDesk.commands());
        for(String line:List.of("plan check","plan check details","plan clear","plan chest repair","plan held mix repair",
            "plan hand 12 replace","plan feet 37 mix replace","plan held 0 12 37 mix mark",
            "swap 12 mark","swap 37 4 mix mark","swap 10 9 details","service set mark","service set mix mark")){
            var parsed=tree.parse(line,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),line);
            assertNotNull(parsed.getContext().getCommand(),line);
        }
        for(String invalid:List.of("plan check other","plan clear @a","plan check details 1","plan feet 38 replace",
            "swap 0 mark","swap 1 2 3 mark","service set mark other","service set mark mix"))
            assertTrue(tree.parse(invalid,(CommandSourceStack)null).getReader().canRead(),invalid);
    }
    @Test void isolatedMarksOverwriteExpireAndClearIndependently(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var book=new Window<String>();
        book.put(a,1,"a");book.put(b,1,"b");book.put(a,2,"a2");
        assertEquals("a2",book.get(a,2));
        assertEquals("b",book.get(b,WINDOW));
        assertNull(book.get(b,WINDOW+1));
        assertEquals("a2",book.get(a,WINDOW+1));
        assertNull(book.get(a,WINDOW+2));
        assertNull(book.get(a,4));
        book.put(a,8,"a");book.put(b,8,"b");
        assertNull(book.get(a,7));
        assertEquals("b",book.get(b,8));
        book.forget(b);assertNull(book.get(b,8));
        book.put(a,9,"a");book.clear();assertNull(book.get(a,9));
    }
    @Test void noChargeForDeferredVanillaStackEvenWhenOtherGearIsReady(){
        var nativeStep=vanilla(METAL,1000,900,3,64);
        var plan=single(nativeStep,3);
        assertEquals(4,nativeStep.units());
        assertEquals(3,plan.needs().get(METAL).allocated());
        assertEquals(850,plan.rows().get(0).after());
        assertEquals(100,plan.rows().get(0).advised());
        assertEquals(0,budget(plan).units().get(METAL));
        assertEquals(Fees.ZERO,budget(plan).fees());
        var enough=budget(single(nativeStep,4));
        assertEquals(4,enough.units().get(METAL));
        assertEquals(new Fees(1,7,7,49),enough.fees());
        var two=solve(List.of(job("first",nativeStep),job("second",nativeStep)),Map.of(METAL,6));
        assertEquals(4,budget(two).units().get(METAL));
        assertEquals(enough.fees(),budget(two).fees());
    }
    @Test void industrialSlicesRepriceEachVisitIncludingExistingCost(){
        var step=ordinary(RULE,1000,900,3);
        int[] xp={0,5,7,12,14,19},points={0,25,49,74,98,123};
        for(int i=0;i<=5;i++){
            var bill=budget(single(step,i));
            assertTrue(bill.known());
            assertEquals(i,bill.units().get(METAL));
            assertEquals((i+1)/2,bill.fees().visits());
            assertEquals(xp[i],bill.fees().levels());
            assertEquals(points[i],bill.fees().points());
        }
        assertFalse(Budget.quote(single(step,1),Map.of(),x->x).known());
        assertEquals(-1,Budget.quote(single(step,5),Map.of(),x->{throw new IllegalStateException();}).fees().points());
    }
    @Test void mixedRouteDoesNotChargeForUnallocatedOrdinaryMaterials(){
        var rare=new Supply("test:rare",Quality.A,-1);
        var special=new Maintenance.Rule(rare.id(),35,350,4,1);
        var split=mixed(rare,special,1,RULE,1000,900,3,false);
        var required=List.of(new Job(HEAD_SLOT,1000,900,List.of(split)));
        var paid=budget(solve(required,Map.of(rare,1,METAL,1)));
        assertTrue(paid.known());
        assertEquals(Map.of(rare,1,METAL,1),paid.units());
        assertEquals(new Fees(2,7,12,74),paid.fees());
    }
    @Test void kitsRemainPerSlotAndGradesRemainDistinct(){
        var kitA=new Supply("test:kit",Quality.NONE,4);
        var kitB=new Supply("test:kit",Quality.NONE,5);
        var grade=new Supply(METAL.id(),Quality.S,-1);
        var amounts=Map.of(kitA,1,kitB,1,METAL,2,grade,1);
        var jobs=List.of(job("a",new Step(Method.KIT,kitA,1,900,0,null)),job("b",new Step(Method.KIT,kitB,1,900,0,null)),
            job("c",new Step(Method.GRID,METAL,2,900,0,null)),job("d",new Step(Method.GRID,grade,1,900,0,null)));
        var bill=budget(solve(jobs,amounts));
        assertEquals(amounts,bill.units());
        assertEquals(Fees.ZERO,bill.fees());
        assertThrows(UnsupportedOperationException.class,()->bill.units().clear());
    }
    @Test void experienceUsesWholeLevelsOrFractionalPointsButNotCumulativeXp(){
        assertEquals(100,Experience.capture(false,false,100,0.75f,x->-1).value());
        assertEquals(37,Experience.capture(true,false,3,0.375f,x->10*x+3).value());
        assertEquals(-1,Experience.capture(true,false,1501,0,x->fail()).value());
        assertEquals(-1,Experience.capture(true,false,0,Float.NaN,x->fail()).value());
        assertEquals(-1,Experience.capture(true,false,1,0,x->{throw new LinkageError();}).value());
        assertFalse(new Experience(true,true,0).comparable(new Experience(true,true,0)));
        assertFalse(new Experience(true,false,10).comparable(new Experience(false,false,10)));
        assertFalse(new Experience(true,false,10).comparable(new Experience(true,false,-1)));
    }
    @Test void pointDeductionsAcrossLevelsDoNotMultiplyProgressByCumulativeExperience(){
        int[] totals=new int[102];
        for(int i=0;i<101;i++)totals[i+1]=totals[i]+(i<15?7+2*i:i<30?37+5*(i-15):112+9*(i-30));
        for(int level=1;level<=100;level++){
            int size=totals[level+1]-totals[level];
            for(int in=0;in<size;in++){
                float fraction=Math.nextDown((float)in/size);
                var current=Experience.capture(true,false,level,in==0?0:fraction,n->totals[n]);
                assertEquals(totals[level]+in,current.value());
            }
            var before=Experience.capture(true,false,level,0,n->totals[n]);
            int span=totals[level]-totals[level-1];
            var after=Experience.capture(true,false,level-1,(float)(span-7)/span,n->totals[n]);
            assertEquals(7,before.value()-after.value());
        }
    }
    @Test void netGainsAndModeChangesAreNotSuccessSignals(){
        var now=new Experience(true,false,120);
        var bill=budget(single(vanilla(METAL,1000,900,3,64),4));
        assertFalse(new Balance(7,2,8).matches());
        assertTrue(new Balance(7,2,5).matches());
        assertTrue(GearReceiptView.experienceLine(now,new Experience(true,false,133),bill).contains("净增 13"));
        assertTrue(GearReceiptView.experienceLine(now,new Experience(true,true,0),bill).contains("模式已变"));
        assertTrue(GearReceiptView.experienceLine(now,new Experience(true,false,71),bill).contains("净减 49 点"));
    }
    static CompoundTag setup(UUID uid){
        var root=new CompoundTag();
        if(uid!=null)root.putUUID("SGear_UUID",uid);
        var gear=new CompoundTag();var construction=new CompoundTag();var parts=new ListTag();
        var part=new CompoundTag();part.putString("Grade","A");parts.add(part);
        construction.put("Parts",parts);gear.put("Construction",construction);root.put("SGear_Data",gear);
        var upgrades=new CompoundTag();upgrades.putInt("sockets",2);root.put("affix_data",upgrades);
        var list=new ListTag();list.add(new CompoundTag());root.put("Enchantments",list);
        return root;
    }
    @Test void durabilityIsCheckedIndependentlyFromChargeAndIdentity(){
        var original=item(200,3);
        var goal=new Goal(original,800);
        assertTrue(goal.advances());
        assertEquals(State.EXACT,goal.check(item(800,7)));
        assertEquals(State.ABOVE,goal.check(item(1000,7)));
        assertEquals(State.SHORT,goal.check(item(700,5)));
        assertEquals(State.CHANGED,goal.check(Piece.read(original.item(),1200,800,3,null)));
        assertEquals(State.DIFFERENT,goal.check(Piece.EMPTY));
        assertEquals(State.EXACT,new Goal(Piece.EMPTY,0).check(Piece.EMPTY));
        assertTrue(GearReceiptView.prior(original,item(800,7)).contains("3 → 7"));
        assertThrows(IllegalArgumentException.class,()->new Goal(original,199));
        assertThrows(IllegalArgumentException.class,()->new Goal(original,1001));
    }
    @Test void detachedSamplesKeepExistingIdAndDetectMutationWithoutEchoingPrivateTags(){
        var id=UUID.randomUUID();
        var tag=setup(id);
        var goal=new Goal(Piece.read("test:hood",500,200,1,tag),500);
        var same=Piece.read("test:hood",500,500,3,tag.copy());
        assertEquals(State.EXACT,goal.check(same));
        for(var other:List.of(setup(null),setup(UUID.randomUUID())))
            assertEquals(State.DIFFERENT,goal.check(Piece.read("test:hood",500,500,1,other)));
        tag.getCompound("SGear_Data").getCompound("Construction").getList("Parts",10).getCompound(0).putString("Grade","private");
        tag.remove("Enchantments");
        tag.getCompound("affix_data").putInt("sockets",0);
        var changed=Piece.read("test:hood",500,500,3,tag);
        assertEquals(State.CHANGED,goal.check(changed));
        var text=goal.start().changed(changed);
        assertTrue(text.contains("部件或品质") && text.contains("神化") && text.contains("附魔"));
        assertFalse(text.contains("private") || text.contains(id.toString()));
        assertEquals(State.EXACT,goal.check(same));
    }
    @Test void malformedAndOversizedRecordsAreRejectedBeforeSaving(){
        var malformed=new CompoundTag();malformed.putString("SGear_UUID","bad");
        assertThrows(IllegalArgumentException.class,()->Piece.read("test:hat",200,100,1,malformed));
        var huge=new CompoundTag();huge.putByteArray("x",new byte[65536]);
        assertThrows(IllegalArgumentException.class,()->Piece.read("test:hat",200,100,1,huge));
        assertThrows(IllegalArgumentException.class,()->item(1001,3));
        assertThrows(IllegalArgumentException.class,()->item(30,-1));
    }
    static Plan anvilPlan(){
        return solve(List.of(job("头部",ordinary(RULE,1000,900,3)),job("胸部",ordinary(RULE,1000,900,3))),Map.of(METAL,10));
    }
    @Test void repeatedAnvilVisitsMustStartAtThePreviousResult(){
        var start=item(100,3);
        var second=item(500,3);
        var third=item(900,3);
        var end=item(1000,3);
        var takes=new Takes(Map.of(HEAD,new Goal(start,1000)),anvilPlan());
        takes.accept(start,METAL,second,7,n->n*n);
        takes.accept(start,METAL,second,7,n->n*n);
        takes.accept(item(500,4),METAL,third,7,n->n*n);
        takes.accept(second,METAL,third,7,n->n*n);
        takes.accept(third,METAL,end,5,n->n*n);
        assertEquals(3,takes.visits());
        assertEquals(2,takes.unknown());
        assertEquals(19,takes.levels());
        assertEquals(123,takes.points());
    }
    @Test void ambiguousGearAndUnrelatedRenamesCannotBeChargedAsRepairs(){
        var start=item(100,3);
        var goal=new Goal(start,900);
        var ambiguous=new Takes(Map.of(HEAD,goal,CHEST,goal),anvilPlan());
        ambiguous.accept(start,METAL,item(900,3),4,x->x);
        assertEquals(0,ambiguous.visits());
        var single=new Takes(Map.of(HEAD,goal),anvilPlan());
        single.accept(start,METAL,start,3,x->x);
        single.accept(start,METAL,item(200,4),40,x->x);
        single.accept(start,METAL,item(200,4),0,x->x);
        single.accept(start,METAL,Piece.read(start.item(),1000,200,4,setup(null)),3,x->x);
        assertEquals(0,single.visits());
        assertEquals(4,single.unknown());
        single.accept(start,METAL,item(600,4),4,x->{throw new LinkageError();});
        assertEquals(1,single.visits());
        assertEquals(-1,single.points());
    }
    @Test void anvilTraceUsesExactIngredientAndOrderedPartialBatches(){
        var grade=new Supply("test:rare",Quality.B,-1);
        var split=mixed(grade,new Maintenance.Rule(grade.id(),35,350,4,1),1,RULE,1000,900,3,false);
        var plan=solve(List.of(new Job(HEAD_SLOT,1000,900,List.of(split))),Map.of(grade,1,METAL,1));
        assertEquals(List.of(new Batch(grade,450),new Batch(METAL,650)),batches(plan.rows().get(0)));
        var trace=new Takes(Map.of(HEAD,new Goal(item(100,3),650)),plan);
        trace.accept(item(100,3),METAL,item(300,3),5,x->x);
        trace.accept(item(100,3),Supply.plain(grade.id()),item(450,3),7,x->x);
        trace.accept(item(100,3),grade,item(700,3),7,x->x);
        assertEquals(3,trace.unknown());
        assertEquals(0,trace.visits());
        trace.accept(item(100,3),grade,item(450,3),7,x->x);
        trace.accept(item(450,3),METAL,item(650,3),5,x->x);
        assertEquals(2,trace.visits());
        assertEquals(12,trace.levels());
        assertTrue(batches(single(vanilla(METAL,1000,900,3,64),3).rows().get(0)).isEmpty());
        assertTrue(batches(single(new Step(Method.GRID,METAL,1,900,0,null),1).rows().get(0)).isEmpty());
    }
    @Test void movedGearLocationIsOnlyAHintAndDuplicateCandidatesStayAmbiguous(){
        var expected=item(490,3);
        assertEquals(-1,locate(expected,7,i->i==7?expected:null));
        assertEquals(36,locate(expected,7,i->i==36?expected:item(490,6)));
        assertEquals(-2,locate(expected,7,i->i<2?expected:null));
        assertEquals(-1,locate(Piece.EMPTY,0,i->fail()));
        var id=UUID.randomUUID();
        var identified=Piece.read("test:hat",100,20,3,setup(id));
        var repaired=Piece.read("test:hat",100,100,7,setup(id));
        assertEquals(13,locate(identified,0,i->i==13?repaired:Piece.EMPTY));
    }
    @Test void pairedReplacementsIncludeHandAndOffhandAndNeverMutateOriginalFrame(){
        var before=PartFitTest.frame(3);
        var first=new LoadoutFrame.Pick(3,HEAD);
        var second=new LoadoutFrame.Pick(36,FEET);
        var replaced=before.preview(List.of(first,second));
        assertEquals(before.at(HEAD),replaced.at(MAINHAND));
        assertEquals(before.at(FEET),replaced.at(OFFHAND));
        assertEquals(before.source(3),replaced.at(HEAD));
        assertEquals(before.source(36),replaced.at(FEET));
        assertEquals(before,replaced.preview(List.of(first,second)));
    }
}
