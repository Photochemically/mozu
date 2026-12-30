package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.Weaves.*;
import static dev.expedition.exchange.Weaves.Material.*;
import static dev.expedition.exchange.PartFitPlan.*;

class PartFitTest {
    static final Part LINING=new Part(Slot.lining,monster_hide,Quality.S);
    static final Part FINISH=new Part(Slot.coating,etherium_finish,Quality.A);
    static final Layout ARMOR=new Layout(false,Map.of(Slot.main,dark_metal,Slot.lining,sturdy_lining),
        Map.of(Slot.main,Quality.SSS,Slot.lining,Quality.A));
    static final Layout TOOL=new Layout(true,Map.of(Slot.rod,mutant_bone));
    static final Input FIRST=new Input(9,LINING),SECOND=new Input(36,FINISH);
    static LoadoutFrame<String> frame(int hand){
        var bag=new ArrayList<String>();
        for(int i=0;i<36;i++)bag.add("slot"+i);
        bag.set(hand,"gear");
        return new LoadoutFrame<>(bag,hand,Map.of(HEAD,"helm",CHEST,"chest",LEGS,"leggings",FEET,"boots",OFFHAND,"off"));
    }

    @Test void partButtonsRoundTripAndRejectBadPositions(){
        var d=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        d.register(PartFit.commands());
        for(var suffix:List.of(""," page 7"," 37 with 1"," 1"," 1 37"," 1 37 mix"," 4 9 details"," 3 mix details",
            " 1 2 mix details"," 2 mark"," 1 37 mark"," 2 mix mark"," 1 2 mix mark"," 4 wear page 2"," 1 37 wear 11 mix details"," 1 3 wear 9 mark"," 2 wear 37"," check"," clear")){
            var parsed=d.parse("fit"+suffix,(net.minecraft.commands.CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),suffix);
            assertNotNull(parsed.getContext().getCommand(),suffix);
        }
        for(var suffix:List.of(" 0"," 1 38"," -1"," 2 with 8"," page 0"," 1 details mix"," 2 3 4"," 2 3 with 1"," 3 wear page 8"," 1 2 wear 0"," 4 wear 38"," mark"," check 2")){
            var parsed=d.parse("fit"+suffix,(net.minecraft.commands.CommandSourceStack)null);
            assertTrue(parsed.getReader().canRead(),suffix);
        }
    }
    @Test void strictRecipeAndSwitch()throws Exception{
        var data=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"part_fitting.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/fitting.json");
        assertTrue(PartFitPlan.read(data));
        var loaded=Catalog.load(s->s.equals("fitting")?data:null,s->false,(n,e)->fail(n));
        assertTrue(loaded.fitting());
        assertFalse(loaded.loadout());
        assertFalse(Catalog.load(s->null,s->false,(n,e)->fail(n)).fitting());
        for(var field:List.of("parts","schema","recipe","autoEquip")){
            var invalid=data.deepCopy();
            invalid.addProperty(field,3);
            assertThrows(RuntimeException.class,()->PartFitPlan.read(invalid));
            var broken=Catalog.load(s->s.equals("fitting")?invalid:null,s->false,(n,e)->assertEquals("fitting",n));
            assertEquals(List.of("fitting"),broken.invalid());
            assertFalse(broken.fitting());
        }
    }
    @Test void rejectsOtherRecipesEvenWithSameId(){
        assertTrue(PartRecipe.nativeType("silentgear:swap_gear_part","net.silentchaos512.gear.crafting.recipe.GearPartSwapRecipe"));
        assertFalse(PartRecipe.nativeType("pack:swap_gear_part",PartRecipe.TYPE));
        assertFalse(PartRecipe.nativeType(PartRecipe.ID,"moved."+PartRecipe.TYPE));
    }
    @Test void bagLinkUsesExactGradeAndFirstMatchingPhysicalSlot(){
        var stock=Map.of(4,new Part(Slot.lining,monster_hide),9,LINING,15,LINING,36,FINISH);
        var selected=locate(List.of(LINING,FINISH),stock);
        assertEquals(List.of(FIRST,SECOND),selected);
        assertEquals("gear fit 10 37",command(selected));
        assertEquals("gear fit 37 10",command(locate(List.of(FINISH,LINING),stock)));
        assertTrue(locate(List.of(FINISH,new Part(Slot.lining,monster_hide,Quality.SS)),stock).isEmpty());
    }
    @Test void fittingTwoDifferentPartsRetainsUnchangedBaseAndItsGrade(){
        var plan=build(2,ARMOR,List.of(FIRST,SECOND));
        assertEquals(ARMOR.swap(LINING).swap(FINISH),plan.expected());
        assertEquals(Quality.SSS,plan.expected().grade(Slot.main));
        assertEquals(Quality.S,plan.expected().grade(Slot.lining));
        assertEquals(Quality.A,plan.expected().grade(Slot.coating));
        assertEquals(sturdy_lining,ARMOR.slots().get(Slot.lining));
        assertEquals(Quality.NONE,build(2,ARMOR,List.of(new Input(1,new Part(Slot.lining,monster_hide)))).expected().grade(Slot.lining));
    }
    @Test void impossibleSelectionsCannotBecomeOrders(){
        assertThrows(IllegalArgumentException.class,()->new Input(1,new Part(Slot.main,dark_metal)));
        assertThrows(IllegalArgumentException.class,()->new Input(37,LINING));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of()));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of(FIRST,SECOND,FIRST)));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of(FIRST,new Input(9,FINISH))));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of(FIRST,new Input(10,LINING))));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of(new Input(2,LINING))));
        assertThrows(IllegalArgumentException.class,()->build(2,TOOL,List.of(FIRST)));
        assertThrows(IllegalArgumentException.class,()->build(2,ARMOR,List.of(new Input(8,new Part(Slot.rod,mutant_bone)))));
    }
    @Test void consumedStocksAndReplacedArmorAreAccountedForInEverySlot(){
        for(int hot=0;hot<9;hot++)for(var to:List.of(HEAD,CHEST,LEGS,FEET)){
            var before=frame(hot);
            var after=before.fitted("assembled",to,Map.of(9,"one less",36,"empty"));
            assertEquals("assembled",after.at(to));
            assertEquals(before.at(to),after.at(MAINHAND));
            assertEquals(before.at(to),after.bag().get(hot));
            assertEquals("one less",after.bag().get(9));
            assertEquals("empty",after.at(OFFHAND));
            assertEquals("gear",before.at(MAINHAND));
            assertEquals("off",before.at(OFFHAND));
            assertEquals("slot9",before.bag().get(9));
            for(int i=0;i<=36;i++)if(i!=hot && i!=9 && i!=36)assertEquals(before.source(i),after.source(i));
        }
    }
    @Test void additionalArmorCannotReuseSourceIngredientOrDestination(){
        var plan=build(6,ARMOR,List.of(FIRST,SECOND));
        for(int i:List.of(6,9,36))assertFalse(plan.canPair(6,HEAD,new LoadoutFrame.Pick(i,FEET)));
        assertFalse(plan.canPair(6,HEAD,new LoadoutFrame.Pick(12,HEAD)));
        assertFalse(plan.canPair(6,HEAD,new LoadoutFrame.Pick(12,MAINHAND)));
        assertFalse(plan.canPair(6,HEAD,null));
        var spare=new LoadoutFrame.Pick(12,FEET);
        assertTrue(plan.canPair(6,HEAD,spare));
        var before=frame(6);
        var next=before.fitted("output",HEAD,Map.of(9,"empty",36,"empty")).preview(List.of(spare));
        assertEquals("output",next.at(HEAD));
        assertEquals("helm",next.at(MAINHAND));
        assertEquals("slot12",next.at(FEET));
        assertEquals("boots",next.source(12));
        assertEquals("empty",next.at(OFFHAND));
    }
    @Test void accessoryCanOccupyUnusedOffhandWhenFittingHandTool(){
        var plan=build(6,TOOL,List.of(new Input(9,FINISH)));
        var spare=new LoadoutFrame.Pick(36,CHEST);
        assertTrue(plan.canPair(6,MAINHAND,spare));
        var after=frame(6).fitted("output",MAINHAND,Map.of(9,"empty")).preview(List.of(spare));
        assertEquals("chest",after.at(OFFHAND));
        assertEquals("off",after.at(CHEST));
        assertEquals("output",after.at(MAINHAND));
    }
    @Test void toolReplacesTheActualMainHandExactlyOnce(){
        var before=frame(6);
        for(int index=0;index<=36;index++)if(index!=6){
            var next=before.fitted("new",MAINHAND,Map.of(index,"empty"));
            assertEquals("new",next.at(MAINHAND));
            assertEquals(1,Collections.frequency(next.bag(),"new"));
            assertFalse(next.bag().contains("gear"));
            assertEquals("empty",next.source(index));
            assertEquals(before.at(HEAD),next.at(HEAD));
            if(index!=36)assertEquals("off",next.at(OFFHAND));
        }
    }
    @Test void aliasedAndOutOfRangeStockFailClosed(){
        var start=frame(6);
        for(int i:List.of(6,-1,37))assertThrows(IllegalArgumentException.class,()->start.fitted("new",HEAD,Map.of(i,"empty")));
        assertThrows(IllegalArgumentException.class,()->start.fitted("new",OFFHAND,Map.of(1,"empty")));
        assertThrows(IllegalArgumentException.class,()->start.fitted("new",HEAD,Map.of()));
        assertThrows(IllegalArgumentException.class,()->start.fitted("new",HEAD,Map.of(1,"",2,"",3,"")));
    }
    @Test void toolChanceAndLowDurabilityUseRecalculatedValues(){
        var binding=new Part(Slot.binding,astral_fiber,Quality.SSS);
        var a=build(3,TOOL,List.of(new Input(36,binding))).expected();
        var table=new Weaves(List.of(new Rule(Effect.LOW,List.of(new Part(Slot.binding,astral_fiber)),16)));
        var before=new LoadoutReview.Effects(new ArmorSets.Outfit(Map.of()).resolve(),new Worn(Map.of()),TOOL,
            new Job(40,false,false,30,100),Set.of(),FieldSupplies.Gauge.EMPTY);
        var after=new LoadoutReview.Effects(before.suit(),before.armor(),a,new Job(40,false,false,30,120),Set.of(),before.air());
        assertEquals(0,before.work(table));
        assertEquals(20,after.work(table));
        assertTrue(LoadoutReview.diff(before,after,table,LimboGuard.NONE).stream().anyMatch(c->c.text().contains("当前环境主手省耗")));
    }
    @Test void sameProtectionDoesNotStackAcrossDifferentArmorPieces(){
        var table=new Weaves(List.of(new Rule(Effect.HEAT,List.of(new Part(Slot.lining,monster_hide)),12)));
        var previous=ARMOR.swap(new Part(Slot.lining,monster_hide,Quality.MAX));
        var next=build(2,ARMOR,List.of(FIRST,SECOND)).expected();
        assertEquals(16,new Worn(Map.of(1,previous,3,next)).protection(table,Effect.HEAT));
        assertEquals(15,new Worn(Map.of(3,next)).protection(table,Effect.HEAT));
    }
    @Test void readsOnlyExistingGearId(){
        var root=new CompoundTag();
        assertNull(FitReceipt.identity(root));
        assertTrue(root.isEmpty());
        var id=UUID.randomUUID();
        root.putUUID("SGear_UUID",id);
        assertEquals(id,FitReceipt.identity(root));
        root.putString("SGear_UUID",id.toString());
        assertThrows(IllegalArgumentException.class,()->FitReceipt.identity(root));
    }
    private static FitReceipt.Sample sample(UUID id,int damage,Layout parts,CompoundTag affix){
        return new FitReceipt.Sample(id,new GearCheck.Sample("silentgear:helmet",4,122,damage,2,null,affix),
            new SilentParts.View(parts,2f,1.5f),new ListTag());
    }
    @Test void receiptNeverConfusesDifferentIdentitiesWearQualitiesOrAffixes(){
        var id=UUID.randomUUID();
        var expected=sample(id,7,ARMOR,null);
        assertTrue(expected.equivalent(sample(id,7,ARMOR,null)));
        assertFalse(expected.accepts(sample(null,7,ARMOR,null)));
        assertFalse(expected.accepts(sample(UUID.randomUUID(),7,ARMOR,null)));
        assertFalse(expected.equivalent(sample(id,9,ARMOR,null)));
        assertFalse(expected.equivalent(sample(id,7,ARMOR.swap(LINING),null)));
        var affix=new CompoundTag();
        affix.putInt("sockets",1);
        assertFalse(expected.equivalent(sample(id,7,ARMOR,affix)));
    }
    @Test void takeRequiresTheActualBaseAndExactInputsInGridOrder(){
        var id=UUID.randomUUID();
        var base=sample(id,7,ARMOR,null);
        var a=new FitReceipt.Ingredient("silentgear:lining",LINING);
        var b=new FitReceipt.Ingredient("silentgear:coating",FINISH);
        var order=new FitReceipt.Order(base,List.of(a,b));
        assertTrue(order.matches(base,List.of(a,b)));
        assertFalse(order.matches(null,List.of(a,b)));
        assertFalse(order.matches(base,List.of(b,a)));
        assertFalse(order.matches(base,List.of(a)));
        assertFalse(order.matches(base,List.of(new FitReceipt.Ingredient("other:lining",LINING),b)));
        assertFalse(order.matches(sample(id,8,ARMOR,null),List.of(a,b)));
        assertFalse(order.matches(sample(UUID.randomUUID(),7,ARMOR,null),List.of(a,b)));
        assertThrows(IllegalArgumentException.class,()->order.prediction(sample(null,7,ARMOR,null)));
    }
    @Test void aRandomIdAssignedOnlyToTheSimulationIsNeverRequiredOnTheProduct(){
        var order=new FitReceipt.Order(sample(null,7,ARMOR,null),List.of(new FitReceipt.Ingredient("silentgear:lining",LINING)));
        var simulated=sample(UUID.randomUUID(),7,ARMOR.swap(LINING),null);
        var expected=order.prediction(simulated);
        assertNull(expected.id());
        assertTrue(expected.equivalent(sample(UUID.randomUUID(),7,ARMOR.swap(LINING),null)));
        assertFalse(expected.equivalent(sample(UUID.randomUUID(),7,ARMOR,null)));
    }
    @Test void equalMissingCountsCanStillMeanDifferentGradesOrKitSlots(){
        var normal=RepairRoster.Supply.plain("test:fiber");
        var rare=new RepairRoster.Supply(normal.id(),Quality.S,-1);
        var kit=new RepairRoster.Supply("test:kit",Quality.NONE,3);
        var moved=new RepairRoster.Supply("test:kit",Quality.NONE,12);
        var need=new RepairRoster.Need(2,1);
        var single=new RepairRoster.Need(1,1);
        var mutable=new HashMap<>(Map.of(normal,need,kit,single));
        var a=new LoadoutCost.Summary("stock","price",false,mutable);
        mutable.clear();
        var b=new LoadoutCost.Summary("stock","price",false,Map.of(rare,need,moved,single));
        assertNotEquals(a,b);
        var changes=LoadoutReview.materials(a.supplies(),b.supplies());
        assertEquals(4,changes.size());
        assertEquals(rare,changes.get(0).key());
        assertTrue(changes.get(0).worse());
    }
    @Test void changedJournalProgressIsNotAppliedRetroactivelyToTheMarkedSuit(){
        var initial=LoadoutReviewTest.state(LoadoutReviewTest.LINK,Map.of());
        var notes=LoadoutReviewTest.NOTES;
        var changes=LoadoutReview.diff(initial,initial,Weaves.EMPTY,LimboGuard.NONE,notes);
        assertFalse(changes.isEmpty());
        assertTrue(changes.stream().noneMatch(LoadoutReview.Change::lost));
        assertTrue(LoadoutReview.diff(initial,initial,Weaves.EMPTY,notes,LimboGuard.NONE).stream().allMatch(LoadoutReview.Change::lost));
    }
    @Test void perPlayerShortLivedAndReadOnly(){
        var one=UUID.randomUUID();
        var two=UUID.randomUUID();
        var book=new FitReceipt.Book();
        var first=new FitReceipt.Mark(10,HEAD,sample(one,4,ARMOR,null),null,false,null);
        var second=new FitReceipt.Mark(11,CHEST,sample(two,7,ARMOR,null),null,true,null);
        book.put(one,first);
        book.put(two,second);
        assertSame(first,book.get(one,10+FitReceipt.WINDOW-1));
        assertNull(book.get(one,10+FitReceipt.WINDOW));
        assertSame(second,book.get(two,10+FitReceipt.WINDOW));
        book.put(one,first);
        assertNull(book.get(one,9));
        book.put(one,second);
        book.remove(two);
        assertSame(second,book.get(one,11));
        book.clear();
        assertNull(book.get(one,11));
    }
}
