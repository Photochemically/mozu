package dev.expedition.exchange;

import com.mojang.brigadier.CommandDispatcher;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Discovery.Site.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.HaulPlan.*;
import static dev.expedition.exchange.HaulPlanTest.*;

class PackingPlanTest {
    final UUID owner=UUID.randomUUID();
    final Discovery data;
    final Set<Site> all=EnumSet.allOf(Site.class);
    final Journal blank=new Journal(owner,Set.of(),Set.of());
    PackingPlanTest()throws Exception{data=Discovery.read(DiscoveryTest.data());}
    GoalBook book(Journal before,Set<Site> leads,Set<String> bag){
        var root=new CompoundTag();
        root.put(LEDGER,before.write());
        var original=root.copy();
        var book=GoalBook.read(data,root,owner,all,leads,bag);
        assertEquals(original,root);
        return book;
    }
    PackingPlan plan(Mode mode,Focus focus,GoalBook book){
        return PackingPlan.project(mode,true,focus,book,null,null,false);
    }
    @Test void commandTreeIncludesBothLengthsAndRejectsUnknownOrUnavailableBranches(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        for(var m:Mode.values())for(boolean longer:List.of(false,true)){
            String base=TripCrew.key(m,longer)+" pack ";
            for(var f:Focus.values()){
                var parsed=d.parse(base+f.key()+" split 1",(CommandSourceStack)null);
                assertEquals(f.available(m,true,true,true),!parsed.getReader().canRead());
                if(!parsed.getReader().canRead())assertNotNull(parsed.getContext().getCommand());
            }
        }
        for(var s:List.of("trip pack","trip dive pack","trip ruin long pack pottery","trip path pack wild split"))
            assertNotNull(d.parse(s,(CommandSourceStack)null).getContext().getCommand());
        for(var s:List.of("trip mine pack pottery","trip path pack relics","trip dive pack wild split 0",
                "trip pack fake","trip dive pack wild split 129"))
            assertTrue(d.parse(s,(CommandSourceStack)null).getReader().canRead());
    }
    @Test void noBrushForChestsOrForPagesAlreadyCoveredByTheBag(){
        var old=book(blank,Set.of(),Set.of());
        assertTrue(plan(Mode.RUIN,Focus.SITES,old).brush());
        assertFalse(plan(Mode.MINE,Focus.SITES,old).brush());
        assertFalse(plan(Mode.PATH,Focus.SITES,old).brush());
        var items=new HashSet<String>();
        for(var s:List.of(COLD,WARM))items.addAll(data.pages().get(s).items());
        var now=book(blank,Set.of(COLD,WARM),items);
        var p=plan(Mode.DIVE,Focus.SITES,now);
        assertEquals(3,p.field());
        assertEquals(2,p.atHome());
        assertFalse(p.brush());
        var pottery=plan(Mode.DIVE,Focus.POTTERY,now);
        assertFalse(pottery.brush());
        assertEquals(2,pottery.atHome());
        assertEquals(0,pottery.field());
        assertFalse(pottery.powder());
        assertFalse(pottery.glass(true));
    }
    @Test void potteryStillNeedsTheBrushWhenOneOfSeveralImpressionsIsCarried(){
        var s=data.pages().get(WELL).items().stream().filter(Discovery::sherd).findFirst().orElseThrow();
        var now=book(blank,Set.of(WELL),Set.of(s));
        var p=plan(Mode.RUIN,Focus.POTTERY,now);
        assertTrue(p.brush());
        assertEquals(1,p.atHome());
        assertEquals(3,p.field());
        assertTrue(p.glass(true));
        assertFalse(p.glass(false));
        assertFalse(p.toString().contains(s));
    }
    @Test void eitherPatternOfEachPairClearsBrushButNotTheAnchor(){
        var r=Relic.TIDE_ROD;
        for(int i=0;i<2;i++){
            var bag=Set.of(r.pairs.get(0).get(i),r.pairs.get(1).get(1-i));
            var shared=plan(Mode.DIVE,Focus.RELICS,book(blank,all,bag));
            assertEquals(2,shared.field());
            assertTrue(shared.brush()); // A third cold-water impression for HUSH is still missing.
            var hush=new Journal(owner,Set.of(COLD),Set.of(Relic.HUSH.pairs.get(1).get(i)));
            var p=plan(Mode.DIVE,Focus.RELICS,book(hush,all,bag));
            assertEquals(1,p.field());
            assertEquals(2,p.atHome());
            assertFalse(p.brush());
        }
        assertFalse(plan(Mode.MINE,Focus.RELICS,book(blank,all,Set.of())).brush());
        assertTrue(plan(Mode.RUIN,Focus.RELICS,book(blank,Set.of(),Set.of())).brush());
    }
    @Test void unverifiableArchaeologyDoesNotPretendThereAreValidLeads(){
        var now=GoalBook.read(data,new CompoundTag(),owner,Set.of(WRECK),all,Set.of());
        var p=plan(Mode.DIVE,Focus.POTTERY,now);
        assertTrue(p.uncertain());
        assertFalse(p.brush());
        assertEquals(0,p.field()+p.atHome());
    }
    @Test void privateObservationUsesOneBookEvenForASecondLibraryPurpose(){
        var p=PackingPlan.project(Mode.MINE,false,Focus.WILD,null,new GoalRoster.Study(3,List.of(),0),null,false);
        assertTrue(p.glass(false));
        assertFalse(p.powder());
        assertEquals(3,p.observations());
        for(var offhand:List.of("","minecraft:book"))for(boolean quill:List.of(false,true)){
            var pl=planner(Mode.MINE,Map.of("minecraft:book",2));
            p.tools(pl,quill,offhand);
            assertEquals(Set.of(),SampleCover.select(Map.of("minecraft:book",List.of(LIBRARY),
                PAPER,List.of(LIBRARY)),id->pl.sampleCost(id,offhand)));
            assertEquals(quill || !offhand.isEmpty()?2:1,pl.finish().raw("minecraft:book"));
        }
    }
    @Test void handheldLightCanServeTwoPurposesButDryTorchesNeverCoverDiveLighting(){
        var p=PackingPlan.project(Mode.DIVE,false,Focus.LIMBO,null,null,
            GoalLimbo.read(new CompoundTag(),false,false,false),false);
        assertTrue(p.handLight());
        var target=p.target(new JourneyBook.Stock(2,1,3));
        assertEquals(new JourneyBook.Stock(2,1,0),target);
        var wet=planner(Mode.DIVE,Map.of("minecraft:lantern",3,LAMP,2));
        wet.packed(target,true,true,true);
        assertEquals(1,wet.free("minecraft:lantern"));
        assertEquals(2,wet.free(LAMP));
        var dry=planner(Mode.DIVE,Map.of("minecraft:sea_lantern",3,LAMP,2));
        dry.packed(target,true,true,true);
        assertEquals(1,dry.free(LAMP));
        assertEquals(1,dry.free("minecraft:sea_lantern"));
    }
    @Test void recommendationsCarryThePreviousFocusWhenItStillHasLocalWork(){
        var route=new OutlookPlan.Route(Mode.DIVE,1,2,4,3,0,2,5,0,Focus.WILD,false,"",List.of());
        assertEquals(Focus.WILD,route.packingFocus());
        var finish=new OutlookPlan.Route(Mode.DIVE,1,2,4,3,1,2,5,0,Focus.WILD,false,"",List.of());
        assertEquals(Focus.RELICS,finish.packingFocus());
        var unknown=new OutlookPlan.Route(Mode.PATH,0,0,0,0,0,0,1,0,Focus.ALL,false,"",List.of());
        assertEquals(Focus.WILD,unknown.packingFocus());
    }
    @Test void readyOffhandAndBottlesComeBeforeHoldingOrdinaryCargo(){
        var r=FieldRation.DIVE;
        var f=FieldFind.DIVE;
        var pl=planner(Mode.DIVE,Map.of("minecraft:lantern",4,LAMP,10,r.item,3,f.item,4));
        var need=pl.remainingTarget(new JourneyBook.Stock(4,2,3),new JourneyBook.Stock(5,5,6));
        assertEquals(new JourneyBook.Stock(3,0,1),need);
        pl.packed(need,true,true);
        assertEquals(3,pl.free(r.item));
        assertEquals(3,pl.free(f.item));
        assertEquals(1,pl.free("minecraft:lantern"));
    }
    @Test void brushGetsCopperBeforeTheOptionalLensAndMissingBillsTakeNothing(){
        String copper="minecraft:copper_ingot",gem="minecraft:amethyst_shard",stick="minecraft:stick";
        for(int n=1;n<=4;n++){
            var pl=planner(Mode.RUIN,Map.of(copper,n,"minecraft:feather",1,gem,1,stick,1));
            assertEquals(PackingTool.State.READY,PackingTool.BRUSH.budget(pl,true).state());
            var glass=PackingTool.SPYGLASS.budget(pl,true);
            if(n<3){
                assertEquals(PackingTool.State.SHORT,glass.state());
                assertEquals(List.of(new Catalog.Bundle(copper,3-n)),glass.missing());
                assertEquals(1,pl.free(gem));
                assertEquals(n-1,pl.free(copper));
            }else{
                assertEquals(PackingTool.State.READY,glass.state());
                assertEquals(0,pl.free(gem));
                assertEquals(n-3,pl.free(copper));
            }
        }
    }
    @Test void lightingHasPriorityAndAnUnconfirmedToolRecipeHoldsNothing(){
        var bag=Map.of("minecraft:copper_ingot",1,"minecraft:feather",1,"minecraft:stick",1,COAL,1);
        var pl=planner(Mode.RUIN,bag);
        assertEquals(PackingTool.State.UNCHECKED,PackingTool.BRUSH.budget(pl,false).state());
        assertEquals(bag,pl.ordinary());
        assertEquals(1,pl.lamps(0,4,Set.of(Departure.Lamp.TORCH)).batches());
        assertEquals(List.of(unit("minecraft:stick")),PackingTool.BRUSH.budget(pl,true).missing());
        assertEquals(1,pl.free("minecraft:copper_ingot"));
    }
    @Test void paperForTwoStampsCannotPayForANewBookOrAnotherTrade(){
        for(int n:List.of(3,4,5)){
            var pl=planner(Mode.MINE,Map.of(PAPER,n,"minecraft:leather",1));
            pl.sample(PAPER);
            var bill=PackingTool.BOOK.budget(pl,true);
            assertEquals(n<4?PackingTool.State.SHORT:PackingTool.State.READY,bill.state());
            assertEquals(n<4?2:n-4,pl.finish().raw(PAPER));
        }
    }
    @Test void oreAndDoorPowdersAreNotReservedToFindSiteChests(){
        var unknown=book(blank,Set.of(),Set.of());
        for(var m:List.of(Mode.MINE,Mode.PATH)){
            assertFalse(plan(m,Focus.SITES,unknown).powder());
            assertTrue(plan(m,Focus.ALL,unknown).powder());
        }
    }
    @Test void aProtectedSoulTorchAlsoFillsTheHandLightSlot(){
        String soul="minecraft:soul_torch";
        var p=planner(Mode.DIVE,Map.of(soul,1,LAMP,2));
        p.sample(soul);
        p.packed(new JourneyBook.Stock(1,0,0),true,true,true);
        assertEquals(2,p.free(LAMP));
        assertEquals(1,p.finish().holds().size());
    }
    @Test void doNotDeductShardsForALampThatNeedsTheOnlyCrystalSample(){
        var pl=planner(Mode.MINE,Map.of(SHARD,4,CRYSTAL,5));
        var routes=Set.of(Departure.Lamp.SEA_LANTERN);
        assertEquals(4,pl.estimateLights(Mode.DIVE,0,1,routes).reserved());
        pl.sample(CRYSTAL);
        assertEquals(0,pl.estimateLights(Mode.DIVE,0,1,routes).reserved());
        assertEquals(4,pl.finish().raw(SHARD));
        assertEquals(4,pl.finish().raw(CRYSTAL));
    }
    @Test void newDestinationDrivesActualRecipesAndNotTheOldReceipt(){
        var map=Map.of(SHARD,7,CRYSTAL,5);
        var trip=trip(Mode.RUIN,Map.of(),map);
        var counts=Map.of(unit(SHARD),7,unit(CRYSTAL),5);
        var pl=new Planner(trip,Mode.DIVE,counts,map);
        assertEquals(1,pl.lamps(0,1,Set.of(Departure.Lamp.SEA_LANTERN)).sea());
        assertEquals(2,pl.powders(2,List.of(new FieldFind.Supply(FieldFind.DIVE.sources.get(0),7,true,0))));
        assertEquals(1,pl.finish().raw(SHARD));
        assertThrows(IllegalArgumentException.class,()->pl.meals(FieldRation.RUIN,1,true,true));
        var fresh=new Planner(null,Mode.DIVE,counts,map);
        assertEquals(1,fresh.lamps(0,1,Set.of(Departure.Lamp.SEA_LANTERN)).sea());
        assertTrue(fresh.finish().returned().isEmpty());
    }
}
