package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.LoadoutReview.*;
import static dev.expedition.exchange.Weaves.*;
import static dev.expedition.exchange.ArmorSets.Family.*;

class LoadoutReviewTest {
    private static LoadoutFrame<String> setup(int selected){
        var bag=new ArrayList<String>();
        for(int i=0;i<36;i++)bag.add("item"+i);
        return new LoadoutFrame<>(bag,selected,Map.of(HEAD,"helm",CHEST,"vest",LEGS,"pants",FEET,"boots",OFFHAND,"shield"));
    }
    private static List<String> inventory(LoadoutFrame<String> view){
        var ids=new ArrayList<>(view.bag());
        ids.addAll(view.worn().values());
        Collections.sort(ids);
        return ids;
    }
    @Test void actualClickableCommandBranchesParseAndOutOfBoundsArgumentsFail(){
        var d=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        d.register(LoadoutDesk.commands());
        for(var suffix:List.of(""," page 7"," 37 with 1"," 1"," 1 37"," 1 37 mix"," 4 9 details"," 3 mix details"," 1 2 mix details")){
            var parsed=d.parse("swap"+suffix,(net.minecraft.commands.CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),suffix);
            assertNotNull(parsed.getContext().getCommand(),suffix);
        }
        for(var suffix:List.of(" 0"," 1 38"," -1"," 2 with 8"," page 0"," 1 details mix"," 2 3 4")){
            var parsed=d.parse("swap"+suffix,(net.minecraft.commands.CommandSourceStack)null);
            assertTrue(parsed.getReader().canRead(),suffix);
        }
    }
    @Test void resourceIsStrictAndIsolated()throws Exception{
        var data=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"loadout_review.json")))
            .getAsJsonObject().getAsJsonObject("resources").getAsJsonObject("kubejs/data/expedition/expedition_exchange/loadout.json");
        assertTrue(LoadoutReview.read(data));
        assertFalse(Catalog.load(s->null,s->false,(name,e)->fail(name)).loadout());
        var good=Catalog.load(s->s.equals("loadout")?data:null,s->false,(name,e)->fail(name));
        assertTrue(good.loadout());
        assertFalse(good.roster());
        for(var key:List.of("schema","slots","page","unknown")){
            var bad=data.deepCopy();
            bad.addProperty(key,99);
            var loaded=Catalog.load(s->s.equals("loadout")?bad:null,s->false,(name,e)->assertEquals("loadout",name));
            assertFalse(loaded.loadout());
            assertEquals(List.of("loadout"),loaded.invalid());
        }
    }
    @Test void preservesAllPhysicalItemsAcrossEverySelectedHotbarAndSingleSwap(){
        for(int active=0;active<9;active++){
            var original=setup(active);
            var expected=inventory(original);
            for(int i=0;i<=36;i++)for(var slot:RepairWatch.SLOTS){
                if((i==36 && !slot.isArmor()) || (i==active && slot==MAINHAND))continue;
                var move=new Pick(i,slot);
                var result=original.preview(List.of(move));
                assertEquals(expected,inventory(result));
                assertEquals(original.source(i),result.at(slot));
                assertEquals(original.at(slot),result.source(i));
                assertEquals(result.bag().get(active),result.at(MAINHAND));
                assertEquals(original,result.preview(List.of(move)));
            }
            assertEquals(setup(active),original);
        }
    }
    @Test void selectedArmourAndOffhandMayMoveTogetherWithoutDuplicatingEither(){
        var original=setup(5);
        var moves=List.of(new Pick(5,HEAD),new Pick(36,CHEST));
        var after=original.preview(moves);
        assertEquals("item5",after.at(HEAD));
        assertEquals("shield",after.at(CHEST));
        assertEquals("helm",after.at(MAINHAND));
        assertEquals("vest",after.at(OFFHAND));
        assertEquals(original,after.preview(moves));
        assertEquals(after,original.preview(List.of(moves.get(1),moves.get(0))));
        assertEquals(inventory(original),inventory(after));
        assertThrows(UnsupportedOperationException.class,()->after.bag().clear());
        assertThrows(UnsupportedOperationException.class,()->after.worn().clear());
    }
    @Test void conflictAndInvalidPageSourcesAreRejected(){
        var frame=setup(0);
        var head=new Pick(1,HEAD);
        assertThrows(IllegalArgumentException.class,()->new Pick(-1,HEAD));
        assertThrows(IllegalArgumentException.class,()->new Pick(37,HEAD));
        assertThrows(IllegalArgumentException.class,()->new Pick(36,OFFHAND));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of(new Pick(0,MAINHAND))));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of(head,new Pick(2,HEAD))));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of(head,new Pick(1,FEET))));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of(head,new Pick(2,MAINHAND))));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of(head,new Pick(2,FEET),new Pick(3,LEGS))));
        assertThrows(IllegalArgumentException.class,()->frame.preview(List.of()));
    }
    @Test void displayPositionsFollowInventoryAndNeverUseArmourAsABagSlot(){
        assertEquals("快捷栏9",new Pick(8,FEET).position());
        assertEquals("背包1行1列",new Pick(9,LEGS).position());
        assertEquals("背包3行9列",new Pick(35,HEAD).position());
        assertEquals("副手",new Pick(36,CHEST).position());
        assertEquals(37,new Pick(36,HEAD).number());
    }
    @Test void filtersBindingBrokenUnknownAndWrongSlotBeforeShowingAChoice(){
        assertTrue(LoadoutScan.eligible(3,3,HEAD,true,false,false,true));
        assertFalse(LoadoutScan.eligible(3,3,MAINHAND,true,false,false,true));
        assertFalse(LoadoutScan.eligible(36,3,MAINHAND,true,false,false,true));
        assertFalse(LoadoutScan.eligible(3,1,null,true,false,false,true));
        for(int i=0;i<16;i++)assertEquals(i==9,LoadoutScan.eligible(3,1,HEAD,(i&1)>0,(i&2)>0,(i&4)>0,(i&8)>0));
    }
    static final ArmorSets.Result EMPTY=new ArmorSets.Outfit(Map.of()).resolve();
    static final ArmorSets.Result LINK=new ArmorSets.Result(Map.of(STEEL,2,THREAD,2),Set.of(STEEL,THREAD));
    static final LimboGuard NOTES=new LimboGuard(7,3,15);
    static final FieldSupplies.Gauge AIR=FieldSupplies.Gauge.EMPTY;
    static final Weaves TABLE=new Weaves(List.of(
        new Rule(Effect.DEBRIS,List.of(new Part(Slot.lining,Material.dark_plate)),10),
        new Rule(Effect.WORK,List.of(new Part(Slot.main,Material.dark_metal)),5),
        new Rule(Effect.LOW,List.of(new Part(Slot.rod,Material.mutant_bone),new Part(Slot.main,Material.dark_metal)),15)
    ));
    static Effects state(ArmorSets.Result suit,Map<Integer,Layout> armor){
        return new Effects(suit,new Worn(armor),null,null,Set.of(),AIR);
    }
    static Layout lining(Quality grade){
        return new Layout(false,Map.of(Slot.lining,Material.dark_plate),Map.of(Slot.lining,grade));
    }
    @Test void lossAppearsBeforeAnyGainEvenWhenChangingFromLateFamilyToEarly(){
        var a=state(new ArmorSets.Result(Map.of(ETHERIUM,4),Set.of()),Map.of());
        var b=state(LINK,Map.of());
        var changes=diff(a,b,TABLE,NOTES);
        assertTrue(changes.get(0).lost());
        assertTrue(changes.get(0).text().contains("以太"));
        assertTrue(changes.stream().anyMatch(c->c.text().contains("击退抗性 +15%")));
        assertTrue(changes.stream().anyMatch(c->c.text().contains("联动")));
        assertTrue(diff(a,a,TABLE,NOTES).isEmpty());
    }
    @Test void sameFamilyCanLoseLinkAtHalfWearWithoutLosingPair(){
        var rules=new ArmorSets(Map.of("cap",new ArmorSets.Part(FARADAY,ArmorSets.Slot.HEAD)));
        var now=new ArmorSets.Outfit(Map.of(
            ArmorSets.Slot.HEAD,rules.piece("cap",ArmorSets.Slot.HEAD,1,50,100,null),
            ArmorSets.Slot.CHEST,new ArmorSets.Piece(new ArmorSets.Part(FARADAY,ArmorSets.Slot.CHEST),true),
            ArmorSets.Slot.LEGS,new ArmorSets.Piece(new ArmorSets.Part(THREAD,ArmorSets.Slot.LEGS),true),
            ArmorSets.Slot.FEET,new ArmorSets.Piece(new ArmorSets.Part(THREAD,ArmorSets.Slot.FEET),false)));
        var next=now.replace(ArmorSets.Slot.HEAD,rules.piece("cap",ArmorSets.Slot.HEAD,1,51,100,null));
        var changes=diff(state(now.resolve(),Map.of()),state(next.resolve(),Map.of()),TABLE,NOTES);
        assertEquals(2,changes.size());
        assertTrue(changes.stream().allMatch(Change::lost));
        assertTrue(changes.get(0).text().contains("0.75 格 → 方块交互距离 +0.5 格"));
    }
    @Test void gradeAndLimboCompareStrongestInsteadOfStackingAcrossPieces(){
        var a=state(LINK,Map.of(0,lining(Quality.C),1,lining(Quality.SSS)));
        var b=state(LINK,Map.of(0,lining(Quality.C)));
        assertEquals(14,a.guard(TABLE,NOTES,Effect.DEBRIS));
        assertEquals(12,b.guard(TABLE,NOTES,Effect.DEBRIS));
        var changes=diff(a,b,TABLE,NOTES);
        assertEquals(1,changes.size());
        assertTrue(changes.get(0).text().contains("14% → 12%"));
        assertTrue(changes.get(0).lost());
        var c=state(LINK,Map.of());
        assertFalse(diff(b,c,TABLE,NOTES).get(0).lost());
        assertEquals(11,b.guard(TABLE,LimboGuard.NONE,Effect.DEBRIS));
    }
    @Test void toolUsesCurrentEnvironmentAndItsOwnWearNeverTwoItemsTogether(){
        var main=new Layout(true,Map.of(Slot.main,Material.dark_metal));
        var rod=new Layout(true,Map.of(Slot.rod,Material.mutant_bone));
        var combined=main.swap(new Part(Slot.rod,Material.mutant_bone,Quality.A));
        var a=new Effects(EMPTY,new Worn(Map.of()),combined,new Job(30,false,false,26,100),Set.of(),AIR);
        var b=new Effects(EMPTY,a.armor(),combined,new Job(30,false,false,25,100),Set.of(),AIR);
        assertEquals(5,a.work(TABLE));
        assertEquals(17,b.work(TABLE));
        assertEquals(1,diff(a,b,TABLE,NOTES).size());
        assertEquals(5,TABLE.chance(main,b.job()));
        assertEquals(0,TABLE.chance(rod,b.job()));
        assertEquals(0,state(EMPTY,Map.of()).work(TABLE));
    }
    @Test void headAndFunctionalGogglesAreSeparateAndAirIsNotGuessedFromAHelmet(){
        var worn=new FieldKits.Worn();
        var rules=new FieldKits(Set.of(FieldKits.Mode.MINE,FieldKits.Mode.DIVE));
        worn.equip("head","create:goggles",true);
        worn.equip("charm",FieldKits.Mode.MINE.item,true);
        worn.equip("spellstone",FieldKits.Mode.DIVE.item,true);
        var noHelmet=rules.equipped(worn);
        worn.equip("helmet","create:copper_diving_helmet",true);
        var withHelmet=rules.equipped(worn);
        assertEquals(Set.of(FieldKits.Mode.MINE),noHelmet);
        assertEquals(2,withHelmet.size());
        var a=new Effects(EMPTY,new Worn(Map.of()),null,null,withHelmet,AIR.add(120,240));
        var b=new Effects(EMPTY,a.armor(),null,null,noHelmet,a.air());
        var lost=diff(a,b,TABLE,NOTES);
        assertEquals(1,lost.size());
        assertTrue(lost.get(0).text().contains("打捞"));
        var c=new Effects(EMPTY,a.armor(),null,null,noHelmet,AIR);
        assertTrue(diff(b,c,TABLE,NOTES).get(0).lost());
    }
    @Test void repairsCompareHalfWearOnBothPiecesIncludingOddMaximaAndMissingRule(){
        var suit=new ArmorSets.Result(Map.of(FARADAY,2,THREAD,2),Set.of(THREAD));
        var current=state(suit,Map.of());
        var mat=RepairRoster.Supply.plain("fixture:wire");
        var jobs=List.of("头部","胸部").stream().map(slot->new RepairRoster.Job(slot,101,70,List.of(
            new RepairRoster.Route(RepairRoster.vanilla(mat,101,70,0,64))))).toList();
        var slots=Set.of("头部","胸部");
        var insufficient=RepairRoster.solve(jobs,Map.of(mat,3));
        assertTrue(maintenance(current,TABLE,slots,insufficient).get(0).contains("胸部差 20 点耐久"));
        var split=RepairRoster.solve(jobs,Map.of(mat,4));
        assertEquals(56,split.rows().get(1).after());
        assertEquals(31,split.rows().get(1).advised());
        assertTrue(split.rows().get(1).splitNote().contains("拆批可到 56"));
        assertTrue(maintenance(current,TABLE,slots,split).get(0).contains("胸部差 20 点耐久"));
        var enough=RepairRoster.solve(jobs,Map.of(mat,6));
        assertEquals("",enough.rows().get(1).splitNote());
        assertTrue(maintenance(current,TABLE,slots,enough).get(0).contains("可恢复两对联动"));
        var noEnchant=state(new ArmorSets.Result(suit.counts(),Set.of()),Map.of());
        assertTrue(maintenance(noEnchant,TABLE,slots,enough).get(0).contains("仍需"));
        var absent=RepairRoster.solve(List.of(jobs.get(0)),Map.of(mat,3));
        assertTrue(maintenance(current,TABLE,slots,absent).isEmpty());
        assertTrue(maintenance(state(LINK,Map.of()),TABLE,slots,enough).isEmpty());
    }
    @Test void actualAssignedToolRepairCrossesQuarterWearButShortStockDoesNot(){
        var tool=new Layout(true,Map.of(Slot.main,Material.dark_metal,Slot.rod,Material.mutant_bone));
        var state=new Effects(EMPTY,new Worn(Map.of()),tool,new Job(-1,false,false,25,100),Set.of(),AIR);
        var mat=RepairRoster.Supply.plain("fixture:part");
        var jobs=List.of(new RepairRoster.Job("主手",100,75,List.of(
            new RepairRoster.Route(RepairRoster.vanilla(mat,100,75,0,64)))));
        assertTrue(maintenance(state,TABLE,Set.of(),RepairRoster.solve(jobs,Map.of())).isEmpty());
        var one=RepairRoster.solve(jobs,Map.of(mat,1));
        assertEquals(50,one.rows().get(0).after());
        assertEquals(25,one.rows().get(0).advised());
        assertTrue(maintenance(state,TABLE,Set.of(),one).isEmpty());
        var full=RepairRoster.solve(jobs,Map.of(mat,3));
        assertTrue(maintenance(state,TABLE,Set.of(),full).get(0).contains("15% → 5%"));
        var industrial=new RepairRoster.Job("主手",100,75,List.of(new RepairRoster.Route(
            RepairRoster.ordinary(new Maintenance.Rule(mat.id(),25,25,2,2),100,75,0))));
        var partial=RepairRoster.solve(List.of(industrial),Map.of(mat,1));
        assertTrue(maintenance(state,TABLE,Set.of(),partial).get(0).contains("15% → 5%"));
    }
    @Test void wearShowsCountsAlongsidePercentAndExactThresholds(){
        assertTrue(wear(new RepairWatch.Wear("x",100,80)).contains("偏低 20/100（20%）"));
        assertTrue(wear(new RepairWatch.Wear("x",100,95)).contains("危急"));
        assertFalse(wear(new RepairWatch.Wear("x",101,80)).contains("偏低"));
        assertTrue(wear(new RepairWatch.Wear("x",1000,999)).contains("<1%"));
        assertTrue(wear(new RepairWatch.Wear("x",1000,1000)).contains("耗尽 0/1000（0%）"));
    }
}
