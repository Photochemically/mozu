package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.WorkFloor.Power.*;

class MidWorkshopTest {
    static final At A=new At(1,0,1),B=A.down(2);
    static Node node(String id){return new Node(id,TURNING,0,"north");}
    static Stock stock(Map<String,Integer> bag,Map<At,Node> blocks,String... carried){
        var seen=new HashSet<>(List.of(carried));
        var floor=new WorkFloor(blocks,seen);
        seen.addAll(floor.installed());
        var meals=new ArrayList<Meal>();
        for(var food:FieldRation.values())for(var route:FieldRation.Route.values())meals.add(new Meal(food,route));
        return new Stock(bag,bag.getOrDefault(FABRIC_ID,0),seen,EnumSet.allOf(MidRecipe.class),
                meals,EnumSet.allOf(FieldRation.class),MidWorkshop.sites(floor,seen.contains(PRINT)));
    }
    static Quote plan(Stock s,Way way,String... pending){
        return best(options(way,Set.of(pending),s,true,null));
    }
    private Map<At,Node> grid(){
        var cells=new HashMap<At,Node>();
        for(int x=-1;x<=1;x++)for(int y=0;y<=1;y++)cells.put(new At(x,y,0),node(CRAFTER));
        return cells;
    }
    @Test void differentArrayShapesAndDisruptedDrive(){
        var cells=grid();
        var floor=new WorkFloor(cells,Set.of());
        assertEquals(Level.VERIFY,floor.site(Tool.PARTS).level());
        assertEquals(Level.ADJUST,floor.site(Tool.GRID).level());
        assertFalse(floor.equipment().contains(CRAFTER));
        var stock=stock(Map.of(IRON,3,COPPER,1),cells);
        var q=plan(stock,INDUSTRY,"component");
        assertTrue(q.prepared());
        assertEquals(CRAFTER,q.jobs().get(0).station());
        for(var bad:List.of(new Node(CRAFTER,TURNING,0,"south"),new Node(CRAFTER,STOPPED,0,"north"),
                            new Node(CRAFTER,UNKNOWN,0,"north"),node(BENCH))){
            cells.put(new At(-1,1,0),bad);
            assertEquals(Level.ADJUST,new WorkFloor(cells,Set.of()).site(Tool.PARTS).level());
        }
    }
    @Test void completeLocalTableWinsOverStoppedOrCarriedMachine(){
        var s=stock(Map.of(STEEL,4,COPPER,1),Map.of(A,node(BENCH),B,node(CRAFTER)));
        var q=plan(s,INDUSTRY,"component");
        assertEquals(BENCH,q.jobs().get(0).station());
        assertTrue(q.prepared());
        assertEquals(Level.PLACE,plan(stock(s.items(),Map.of(),BENCH),INDUSTRY,"component").setup());
        assertFalse(plan(stock(s.items(),Map.of(),BENCH),INDUSTRY,"component").prepared());
    }
    @Test void buildOnlyOneTypedBlueprintAndSaveCopperForAssembly(){
        var inputs=new HashMap<>(Map.of(IRON,2,COPPER,2,IRON_BAR,1,ALUMINUM,1,BLUE_DYE,3,"minecraft:paper",3));
        var desks=Map.of(A,node(WORKBENCH),B,node(BENCH));
        var s=stock(inputs,desks);
        var q=plan(s,INDUSTRY,"component");
        assertTrue(q.prepared());
        assertEquals(List.of(PRINT,IRON_ID),q.jobs().stream().map(Job::product).toList());
        assertEquals(inputs,q.total());
        assertEquals(PRINT,MidWorkshop.first(s,q,true).job().product());
        inputs.put(COPPER,1);
        var partial=stock(inputs,desks);
        var build=options(INDUSTRY,Set.of("component"),partial,true,null).stream()
            .filter(it->it.jobs().size()==2&&it.jobs().get(1).product().equals(IRON_ID)).findFirst().orElseThrow();
        assertEquals(Map.of(COPPER,1),build.missing());
        var havePrint=stock(inputs,desks,PRINT);
        assertEquals(Map.of(IRON,2,COPPER,1),plan(havePrint,INDUSTRY,"component").total());
    }
    @Test void noUnverifiedBlueprintAndNoPhantomMaterial(){
        var s=stock(Map.of(IRON,2,COPPER,1),Map.of(A,node(WORKBENCH)));
        var limited=new Stock(s.items(),0,s.devices(),Set.of(MidRecipe.BLUE_IRON),List.of(),Set.of(),s.sites());
        var q=plan(limited,INDUSTRY,"component");
        assertTrue(q.equipment().contains(PRINT));
        assertTrue(q.blocked());
        assertFalse(q.prepared());
        assertEquals(List.of(IRON_ID),q.jobs().stream().map(Job::product).toList());
    }
    @Test void partialPressThenBlastVisitsUseRealBatchesOnly(){
        var s=stock(Map.of(THREAD,10,MidRecipe.PILE_PRESS.cells.get(0),9),
                Map.of(A,node(RAM),B,node(BASIN),new At(2,0,1),node(FURNACE)));
        var q=plan(s,BASE,"materials");
        assertEquals(List.of(FABRIC_ID,HEAP,DARK),q.jobs().stream().map(Job::product).toList());
        var visits=MidWorkshop.visits(q.jobs());
        assertEquals(2,visits.size());
        assertEquals(2,visits.get(0).size());
        assertEquals(Map.of(THREAD,6),q.missing());
        assertEquals(2,MidWorkshop.first(s,q,false).runs());
        assertEquals(0,MidWorkshop.batches(s,q.jobs().get(2),q,false));
        assertFalse(q.total().containsKey(HEAP));
        var staged=stock(Map.of(HEAP,1,FABRIC_ID,4),Map.of(A,node(FURNACE)));
        assertEquals(Map.of(HEAP,1),plan(staged,BASE,"materials").total());
    }
    @Test void disconnectedPressDoesNotBeatLoomAndReadyHandMealWinsWithoutHeat(){
        var s=stock(Map.of(THREAD,16,DARK,1),Map.of(A,node(RAM),new At(3,0,0),node(BASIN),B,node(LOOM)));
        assertEquals(LOOM,plan(s,BASE,"materials").jobs().get(0).station());
        var r=FieldRation.DIVE;
        var food=stock(Map.of(r.food,2,r.basin,1,r.hand,1,FieldRation.WRAP,1),Map.of(A,node(MIXER),B,node(BASIN)));
        var options=options(TRIP,Set.of("ration"),food,true,r);
        assertEquals(HAND,best(options).jobs().get(0).station());
        assertTrue(options.stream().anyMatch(it->it.blocked()&&it.jobs().get(0).station().equals(MIX_LINE)));
    }
    @Test void useFinishedGoodsWithoutReplacingOrAwardingCredits(){
        var r=FieldRation.RUIN;
        var s=stock(Map.of(STEEL_ID,1,TUBE_ID,1,SALVAGE,1,PEARL_ID,1,r.item,1,CASING,1,CLOTH_ID,1),Map.of());
        for(var way:List.of(INDUSTRY,TRIP,ARCANA)){
            var q=best(options(way,way.criteria,s,true,null));
            assertTrue(q.prepared());
            assertFalse(q.done());
            assertTrue(q.jobs().isEmpty());
            assertEquals(way.criteria.size(),MidWorkshop.held(s,q,way.criteria).size());
        }
        var installed=stock(Map.of(),Map.of(A,node(CUTTER)));
        assertFalse(plan(installed,ARCANA,"table").prepared());
        assertTrue(installed.sees(CUTTER));
        assertFalse(installed.has(CUTTER));
    }
    @Test void pearlWaitsForRegistrationAndAnActualFabric(){
        var s=stock(Map.of(FABRIC_ID,4,"minecraft:ender_pearl",1),Map.of(A,node(LOOM)));
        var q=plan(s,ARCANA,"pearl");
        assertNull(MidWorkshop.first(s,q,false));
        assertEquals(PEARL_ID,MidWorkshop.first(s,q,true).job().product());
        var early=stock(Map.of(THREAD,16,"minecraft:ender_pearl",1),Map.of(A,node(LOOM)));
        assertNull(MidWorkshop.first(early,plan(early,ARCANA,"pearl"),false));
    }
    @Test void exactHempForMealCannotAlsoMakeCloth(){
        var f=FieldRation.DIVE;
        var s=stock(Map.of(HEMP,7,FieldRation.WRAP,1,"#forge:rods/wooden",1,f.food,1,f.hand,1),Map.of(A,node(BENCH)));
        var q=best(options(TRIP,Set.of("ration","cloth"),s,true,f));
        assertEquals(Map.of(HEMP,1),q.missing());
        assertEquals(f.item,MidWorkshop.first(s,q,true).job().product());
        assertEquals(0,MidWorkshop.batches(s,q.jobs().get(0),q,true));
    }
}
