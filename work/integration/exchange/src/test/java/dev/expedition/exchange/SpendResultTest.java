package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.SpendResult.*;
import static dev.expedition.exchange.SpendPlan.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import static dev.expedition.exchange.GearOutcome.Piece;
import static dev.expedition.exchange.WorkReceipt.*;
import static dev.expedition.exchange.SpendPlanTest.*;

class SpendResultTest {
    static final String HELM="minecraft:iron_helmet";
    static final Recipe CAP=new Recipe(new Target(HELM,1,Map.of(BAR,5),Map.of(),Signal.CRAFT),HEAD);
    static final Recipe PAIL=new Recipe(new Target(BUCKET,1,Map.of(BAR,3),Map.of(),Signal.CRAFT),null);
    static Pocket bag(Map<String,Integer> counts){return new Pocket(counts,counts);}
    static Piece helmet(int left,UUID id){return new Piece(HELM,150,left,0,id,null,null,null,null);}

    @Test void commandsArePrivateAndPagesAreBounded(){
        var tree=new CommandDispatcher<CommandSourceStack>();
        tree.register(SpendDesk.commands());
        for(String tail:List.of("mark","renew","clear","check","check 2","balance","balance 100","hand","care","work")){
            var parse=tree.parse("spend "+tail,(CommandSourceStack)null);
            assertFalse(parse.getReader().canRead(),tail);
            assertNotNull(parse.getContext().getCommand(),tail);
        }
        for(String tail:List.of("mark @a","renew 1","clear @p","check 0","check -1","check 101","balance 999","balance other"))
            assertTrue(tree.parse("spend "+tail,(CommandSourceStack)null).getReader().canRead(),tail);
    }
    @Test void delayedTakeAndIndependentIngredientMoveAreNotProduction(){
        var initial=bag(Map.of(BAR,8));
        assertNull(gain(CAP,initial,initial,1));
        assertNull(gain(CAP,initial,bag(Map.of(BAR,3)),1));
        assertEquals(0,gain(CAP,initial,bag(Map.of(BAR,3,HELM,1)),0).batches());
        assertEquals(0,gain(CAP,initial,bag(Map.of(BAR,4,HELM,1)),1).batches());
        var before=new Pocket(Map.of(BAR,8),Map.of(BAR,10));
        assertEquals(0,gain(CAP,before,bag(Map.of(BAR,3,HELM,1)),1).batches());
    }
    @Test void exactCraftAndWholeBatchCountsAreRequired(){
        var initial=bag(Map.of(BAR,10));
        for(int n=1;n<=2;n++){
            var finish=bag(Map.of(HELM,n,BAR,10-n*5));
            for(int take=0;take<=3;take++){
                var result=gain(CAP,initial,finish,take);
                assertEquals(n,result.count());
                assertEquals(take==n?n:0,result.batches());
            }
        }
    }
    @Test void oneIngotCannotExplainTwoPlans(){
        var start=bag(Map.of(BAR,8));
        var finish=bag(Map.of(HELM,1,BUCKET,1));
        assertEquals(0,gain(PAIL,start,finish,1).batches());
        assertEquals(0,gain(CAP,start,finish,1).batches());
    }
    @Test void machineOutputAndRefillNeverClaimCrafting(){
        var bill=Map.of(FABRIC_ID,2,MasterGoods.STAR,1);
        var fibre=new Recipe(new Target(MasterGoods.FIBER,2,bill,Map.of(),Signal.OTHER),null);
        var production=gain(fibre,bag(bill),bag(Map.of(MasterGoods.FIBER,2)),2);
        assertEquals(2,production.count());
        assertEquals(0,production.batches());
        var shortCap=new Recipe(new Target(HELM,1,Map.of(BAR,5),Map.of(BAR,1),Signal.CRAFT),HEAD);
        assertEquals(0,gain(shortCap,bag(Map.of(BAR,5)),bag(Map.of(HELM,1)),1).batches());
    }
    @Test void wearingChangingHandsAndRepairToFullNeverCreateAnotherHelmet(){
        var same=bag(Map.of(HELM,1));
        assertNull(gain(CAP,same,same,1));
        var damaged=new Pocket(Map.of(),Map.of(HELM,1));
        assertNull(gain(CAP,damaged,same,1));
        assertNull(gain(PAIL,bag(Map.of(WATER,1)),bag(Map.of(BUCKET,1)),1));
        assertEquals(1,gain(PAIL,bag(Map.of(WATER,1)),bag(Map.of(BUCKET,2)),1).count());
    }
    @Test void repairCanMoveSlotsAndReportsRealGainWithOrWithoutAnvilEvidence(){
        var before=helmet(19,null);
        var after=helmet(86,null);
        var row=new Worn(HEAD,before,Set.of(BAR));
        assertTrue(row.accepts(before,after));
        assertFalse(row.accepts(before,before));
        assertFalse(row.accepts(helmet(18,null),after));
        var now=List.of(Piece.EMPTY,after,Piece.EMPTY);
        var result=compare(List.of(row),now,Map.of(HEAD,after)).improved().get(0);
        assertEquals(67,result.restored());
        assertTrue(result.took());
        assertFalse(result.low());
        assertFalse(compare(List.of(row),now,Map.of(HEAD,helmet(150,null))).improved().get(0).took());
        assertTrue(compare(List.of(row),List.of(helmet(30,null)),Map.of()).improved().get(0).low());
        assertTrue(compare(List.of(row),List.of(before),Map.of()).improved().isEmpty());
    }
    @Test void duplicateRenamedRebuiltOrMissingPieceLeavesNoPositiveClaim(){
        var row=new Worn(HEAD,helmet(20,null),Set.of());
        assertNull(row.unique(List.of(helmet(20,null),helmet(40,null))));
        var renamed=new Piece(HELM,150,110,0,null,null,null,null,StringTag.valueOf("new"));
        var rebuilt=new Piece(HELM,250,110,0,null,null,null,null,null);
        for(var now:List.of(List.of(Piece.EMPTY),List.of(renamed),List.of(rebuilt),List.of(helmet(40,UUID.randomUUID())),
                List.of(helmet(100,null),helmet(140,null)))){
            var report=compare(List.of(row),now,Map.of());
            assertEquals(1,report.unclear());
            assertTrue(report.improved().isEmpty());
        }
    }
    @Test void numberedGearMatchesOnlyItsOwnIdentity(){
        var id=UUID.randomUUID();
        var row=new Worn(HEAD,helmet(19,id),Set.of(BAR));
        var expected=helmet(99,id);
        assertEquals(expected,row.unique(List.of(helmet(75,UUID.randomUUID()),expected)));
        assertNull(row.unique(List.of(helmet(75,null))));
    }
    @Test void sharedInputAppearsOnlyOnceAndFreeStockExcludesReservationsAndOffhand(){
        var left=new Ledger(Map.of(BAR,3),Map.of(BAR,1),List.of(new Lock(BAR,Hold.CARE,2)),Base.DONE,0);
        var rows=balances(bag(Map.of(BAR,9)),bag(Map.of(BAR,4,DARK,1)),left,Set.of(BAR,DARK,THREAD),Set.of(BAR));
        assertEquals(2,rows.size());
        var first=rows.get(0);
        assertEquals(BAR,first.item());
        assertEquals(1,first.free());
        assertEquals(2,first.held());
        assertEquals(4,first.carried());
        assertEquals(-5,first.net());
        assertEquals(1,rows.get(1).net());
    }
    @Test void movingFeedToOffhandDoesNotLookLikeConsumption(){
        var left=ledger(Map.of(),Base.DONE);
        var here=bag(Map.of(BAR,3));
        assertTrue(balances(here,here,left,Set.of(BAR),Set.of()).isEmpty());
        var still=balances(here,here,left,Set.of(BAR),Set.of(BAR)).get(0);
        assertEquals(0,still.net());
        assertEquals(0,still.free());
    }
    @Test void registrationDiffRequiresComparableActiveTracks(){
        var missing=new HashSet<>(List.of("tube","component"));
        var start=progress(Map.of(INDUSTRY,missing,BASE,Set.of("materials"),TRIP,Set.of("ration")));
        missing.clear();
        var now=progress(Map.of(INDUSTRY,Set.of("component"),BASE,Set.of(),ARCANA,Set.of()));
        assertEquals(List.of("materials","tube"),recorded(start,now));
        assertTrue(recorded(now,start).isEmpty());
        assertTrue(recorded(start,start).isEmpty());
        assertTrue(recorded(start,Map.of()).isEmpty());
        for(var way:MidPlan.Way.values())for(var key:way.criteria)assertFalse(criterion(key).isEmpty());
    }
    @Test void oneRelevantNextRequirementAndNoNewJobForAlreadyRegisteredProduct(){
        assertTrue(follow(TUBE_ID,Map.of(INDUSTRY,Set.of("component"))).contains("组件"));
        assertTrue(follow(CASING,Map.of(TRIP,Set.of("ration","cloth"))).contains("布料"));
        assertTrue(follow(CASING,Map.of(TRIP,Set.of("ration"))).contains("行粮"));
        assertTrue(follow(PEARL_ID,Map.of(ARCANA,Set.of("table"))).contains("回收台"));
        assertTrue(follow(PEARL_ID,Map.of(ARCANA,Set.of("pearl","table"))).contains("登记"));
        assertTrue(follow(TUBE_ID,Map.of(INDUSTRY,Set.of())).contains("已记"));
        assertEquals("",follow(TUBE_ID,Map.of()));
        assertEquals("",follow(BUCKET,Map.of()));
    }
    @Test void singleRecommendationDropsPlacedStoredAndAlreadyTakenOutputsButNotTheCatalogue(){
        var cap=choice(Lane.GEAR,1,CAP.target().inputs());
        var pail=choice(Lane.WORK,2,PAIL.target().inputs());
        var brass=choice(Lane.WORK,3,Map.of(BRASS,1));
        var casing=new Recipe(new Target(CASING,1,brass.cost(),Map.of(),Signal.OTHER),null);
        var other=choice(Lane.STUDY,4,Map.of(DARK,1));
        var all=List.of(cap,pail,brass,other);
        var offers=Map.of(cap,CAP,pail,PAIL,brass,casing);
        assertEquals(List.of(other),shortlist(all,offers,Set.of(HELM),Set.of(BUCKET),List.of("casing")));
        assertEquals(all,shortlist(all,offers,Set.of(),Set.of(),List.of()));
        assertEquals(4,all.size());
    }
    @Test void noRecommendationToRepairAgainOrSpendHeldIngredients(){
        var care=choice(Lane.CARE,1,Map.of(BAR,1));
        var helm=choice(Lane.GEAR,2,CAP.target().inputs());
        var quote=choice(Lane.TRADE,1,Map.of(BAR,1));
        var ranked=List.of(care,quote,helm);
        assertEquals(care,forward(ledger(Map.of(BAR,5),Base.DONE),ranked,false,Set.of()).orElseThrow());
        assertEquals(helm,forward(ledger(Map.of(BAR,5),Base.DONE),ranked,true,Set.of()).orElseThrow());
        assertTrue(forward(ledger(Map.of(BAR,5,DARK,1,FABRIC_ID,4),Base.PENDING),ranked,true,Set.of()).isEmpty());
        var held=new Ledger(Map.of(BAR,4),Map.of(),List.of(new Lock(BAR,Hold.CARE,4)),Base.DONE,0);
        assertTrue(forward(held,ranked,true,Set.of(BAR)).isEmpty());
    }
    @Test void lastIngotSpentCanStillGiveAnExactReplenishmentTarget(){
        var empty=ledger(Map.of(),Base.DONE);
        var gear=choice(Lane.GEAR,2,CAP.target().inputs());
        assertTrue(forward(empty,List.of(gear),false,Set.of()).isEmpty());
        assertEquals(5,forward(empty,List.of(gear),false,Set.of(BAR)).orElseThrow().shortage(empty));
    }
    @Test void marksExpireWithGameTimeAndCannotLeakToAnotherPlayer(){
        var book=new GearOutcome.Window<String>();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        book.put(a,100,"a");book.put(b,200,"b");
        assertEquals("a",book.get(a,12099));
        assertNull(book.get(a,12100));
        assertEquals("b",book.get(b,12100));
        assertNull(book.get(b,199));
        book.put(a,0,"a");book.forget(a);assertNull(book.get(a,1));
        book.put(a,0,"a");book.clear();assertNull(book.get(a,1));
    }
}
