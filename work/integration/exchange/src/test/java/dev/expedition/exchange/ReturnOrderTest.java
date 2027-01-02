package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.ReturnOrder.*;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.RefillPlan.*;

class ReturnOrderTest {
    final UUID player=UUID.randomUUID();
    final CompoundTag data=new CompoundTag();
    final Stock need=new Stock(6,2,3);
    final Offers offers=new Offers();
    final JourneyBook trip;
    final JourneySlip slip;
    ReturnOrderTest(){
        var frame=new TravelFrame.Reader().frame();
        var live=JourneyBook.start(player,Mode.DIVE,true,HaulPlanTest.snap(Map.of()));
        data.put(LIVE,live.write());
        assertTrue(TravelRecord.begin(data,live,Focus.SITES,frame));
        assertTrue(close(data,player,live.key(),live.start()));
        assertTrue(TravelRecord.finish(data,live,frame));
        trip=JourneyBook.get(data,player,true);
        slip=new JourneySlip(trip.key(),true,need);
    }
    ReturnOrder track(Stock now){
        var id=offers.preview(player,slip,Focus.SITES,40,1).id();
        return offers.take(player,id,41).confirm(data,player,now);
    }
    @Test void personalConfirmationIsSingleUseAndCannotAccumulateDuplicateSightings(){
        var first=offers.preview(player,slip,Focus.SITES,30,1);
        var next=offers.preview(player,slip,Focus.SITES,31,1);
        assertFalse(data.contains(KEY));
        assertThrows(IllegalArgumentException.class,()->offers.take(player,first.id(),32));
        assertThrows(IllegalArgumentException.class,()->offers.take(UUID.randomUUID(),next.id(),32));
        var picked=offers.take(player,next.id(),33);
        assertThrows(IllegalArgumentException.class,()->offers.take(player,next.id(),34));
        var held=picked.confirm(data,player,new Stock(4,3,0));
        assertEquals(new Stock(4,2,0),held.left());
        var snapshot=data.copy();
        assertThrows(IllegalArgumentException.class,()->picked.confirm(data,player,need));
        assertThrows(IllegalArgumentException.class,()->track(need));
        assertEquals(snapshot,data);
    }
    @Test void noConfirmationAfterExpiryLogoutOrNewJourney(){
        var a=offers.preview(player,slip,Focus.SITES,0,1);
        assertThrows(IllegalArgumentException.class,()->offers.take(player,a.id(),60_000));
        var b=offers.preview(player,slip,Focus.SITES,0,1);
        offers.forget(player);
        assertThrows(IllegalArgumentException.class,()->offers.take(player,b.id(),1));
        assertThrows(IllegalArgumentException.class,()->track(NONE));
        data.put(LIVE,trip.write());
        assertThrows(IllegalArgumentException.class,()->b.confirm(data,player,need));
        assertFalse(data.contains(KEY));
    }
    @Test void splitShipmentsStaySeparateAndWrongAddressesOrRawIngredientsNeverBecomeClaims(){
        var a=new TaskStock.Part(7,1,0);
        var b=new TaskStock.Part(7,1,1);
        var duplicate=new TaskStock.Part(7,2,1);
        var goods=TaskStock.count(StationPlan.Job.TRIP,List.of(
            new TaskStock.Parcel(0,"远征补给",a,Map.of("minecraft:lantern",2,FieldRation.DIVE.item,1)),
            new TaskStock.Parcel(27,"远征补给",b,Map.of("minecraft:torch",5,FieldFind.DIVE.item,3,"minecraft:prismarine_shard",32)),
            new TaskStock.Parcel(2,"厨房",null,Map.of(FieldRation.DIVE.item,1)),
            new TaskStock.Parcel(3,"远征补给",duplicate,Map.of("minecraft:lantern",4)),
            new TaskStock.Parcel(4,"远征补给",duplicate,Map.of()),
            new TaskStock.Parcel(5,"远征补给",null,Map.of(FieldRation.MINE.item,4,FieldFind.RUIN.item,1))));
        assertEquals(2,goods.conflicts());
        assertEquals(new Stock(2,1,3),finished(Mode.DIVE,goods.sealed(),need));
        assertEquals(new Stock(6,2,0),finished(Mode.MINE,goods.sealed(),need));
        assertEquals(new Stock(1,0,1),finished(Mode.DIVE,goods.sealed(),need.missing(new Stock(5,2,2))));
        assertEquals(new Stock(6,0,0),finished(Mode.DIVE,Map.of("minecraft:glowstone",54*9*64),need));
    }
    @Test void quickAndDeliveryAreDisjointAtEveryQuantityAndOnlyTheUncoveredBalanceIsPlanned(){
        for(int n=0;n<13;n++)for(int sent=1;sent<=12;sent++)for(int seen=0;seen<=n;seen++){
            var quick=new Stock(n,n,n);
            var waiting=new Stock(sent,sent,sent);
            var draw=new Stock(seen,seen,seen);
            var o=new ReturnOrder(player,trip.key(),Mode.DIVE,true,Focus.SITES,player,waiting,waiting);
            var separate=quick.missing(o.claim(quick));
            assertEquals(separate,o.extra(quick));
            assertEquals(quick.missing(separate),o.claim(quick));
            int remaining=Math.max(0,n-Math.max(seen,sent));
            assertEquals(new Stock(remaining,remaining,remaining),quick.missing(draw).missing(postpone(quick,draw,waiting)));
        }
    }
    @Test void stockAndReceiptsSurviveTwoPartialCommitsAndNeverRewriteTheLastJourney(){
        var original=data.copy();
        var first=track(need);
        assertEquals(NONE,limit(data,player,slip,null,need));
        var part=new Stock(3,1,2);
        assertEquals(part,limit(data,player,slip,first.revision(),part));
        var change=ReturnOrder.Change.prepare(data,player,first.revision(),part);
        var saved=data.copy();
        assertTrue(change.publish(saved,Outcome.APPLIED));
        assertFalse(change.publish(saved,Outcome.APPLIED));
        var second=requireCurrent(saved,player,change.next().revision());
        assertEquals(part,second.received());
        assertEquals(new Stock(3,1,1),second.left());
        assertEquals(new Stock(0,1,0),limit(saved,player,slip,null,new Stock(3,2,1)));
        assertThrows(IllegalArgumentException.class,()->requireCurrent(saved,player,first.revision()));
        assertFalse(cancel(saved,player,first.revision()));
        var last=ReturnOrder.Change.prepare(saved,player,second.revision(),second.left());
        assertTrue(last.publish(saved,Outcome.APPLIED));
        assertEquals(original,saved);
    }
    @Test void realPlannerPartialFitConsumesOnlyVerifiedMovedStacks(){
        var current=track(need);
        var cells=new ArrayList<>(List.of(new Cell("minecraft:lantern",Kind.WET,5,64),
            new Cell(FieldRation.DIVE.item,Kind.MEAL,2,16),new Cell("minecraft:lantern",Kind.WET,62,64),Cell.BLOCKED));
        var plan=RefillPlan.build(cells,2,current.claim(need),true);
        assertEquals(new Stock(2,0,0),plan.moved);
        assertEquals(new Stock(3,2,0),plan.noSpace);
        var change=ReturnOrder.Change.prepare(data,player,current.revision(),plan.moved);
        var actual=plan.apply(new Slots(){
            public Cell read(int i){return cells.get(i);}
            public void write(int i,Cell c){cells.set(i,c);}
        });
        assertTrue(change.publish(data,actual));
        assertEquals(3,cells.get(0).count());
        assertEquals(64,cells.get(2).count());
        assertEquals(new Stock(4,2,3),load(data,player).left());
    }
    @Test void interruptedOrRejectedTransfersCannotAdvanceTheOrder(){
        var first=track(need);
        var before=data.copy();
        var change=ReturnOrder.Change.prepare(data,player,first.revision(),need);
        for(var outcome:List.of(Outcome.STALE,Outcome.REVIEW,Outcome.REVERTED))
            assertFalse(change.publish(data,outcome));
        assertThrows(IllegalArgumentException.class,()->first.receive(NONE));
        assertThrows(IllegalArgumentException.class,()->first.receive(new Stock(1,3,0)));
        assertEquals(before,data);
        assertTrue(cancel(data,player,first.revision()));
        assertFalse(change.publish(data,Outcome.APPLIED));
        assertEquals(need,limit(data,player,slip,null,need));
    }
    @Test void cancellationCannotConsumeAReplacementOrAnotherPlayersShipment(){
        var first=track(need);
        var intent=new ResupplyIntent(player,null,Mode.DIVE,true,Focus.SITES,false,need,slip,first.revision());
        intent.check(data,player);
        assertThrows(IllegalArgumentException.class,()->intent.check(data,UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->cancel(data,UUID.randomUUID(),first.revision()));
        assertTrue(cancel(data,player,first.revision()));
        var second=track(need);
        assertFalse(cancel(data,player,first.revision()));
        assertThrows(IllegalArgumentException.class,()->intent.check(data,player));
        assertEquals(second,load(data,player));
        leave(data,player);
        assertFalse(data.contains(KEY));
    }
    @Test void malformedOptionalDataNeitherErasesHistoryNorGrantsTransferRights(){
        var saved=data.copy();
        var order=track(need);
        for(String field:List.of("Left","Issued","Long","Revision","Mode","Focus","Owner","Trip")){
            var broken=data.copy();
            broken.getCompound(KEY).remove(field);
            assertThrows(IllegalArgumentException.class,()->requireCurrent(broken,player,order.revision()));
            var old=broken.copy();
            leave(broken,player);
            assertEquals(old,broken);
        }
        for(int[] amounts:List.of(new int[]{-1,2,3},new int[]{0,0,0},new int[]{7,1,0},new int[]{0,2},new int[]{999999,0,0})){
            var broken=data.copy();
            broken.getCompound(KEY).putIntArray("Left",amounts);
            assertThrows(IllegalArgumentException.class,()->load(broken,player));
        }
        data.getCompound(TravelRecord.RETURNED).putString("Aim","all");
        assertThrows(IllegalArgumentException.class,()->requireCurrent(data,player,order.revision()));
        assertEquals(saved.get(LAST),data.get(LAST));
    }
    @Test void matchedTripSuppressesProductionBeforeAllocatingSharedRawStock(){
        var waiting=track(new Stock(4,2,3));
        var match=new TransitDesk.Match(trip,Focus.SITES,need,waiting);
        var journey=new StationTrip(Mode.DIVE,true);
        for(int seen:new int[]{0,1,4,5,6}){
            var inventory=new HashMap<String,Integer>();
            if(seen>0)inventory.put("minecraft:lantern",seen);
            inventory.put("minecraft:prismarine_shard",4);
            var plan=new StationPlan(inventory);
            journey.apply(plan,need,NONE,ProvisionOrderTest.active(Mode.DIVE),true,match);
            var row=plan.rows.get(0);
            assertEquals(4,plan.left("minecraft:prismarine_shard"));
            assertEquals(seen,row.picked.lights());
            assertEquals(Math.min(2,6-seen),row.missing.getOrDefault("minecraft:lantern",0));
            assertTrue(row.work.isEmpty());
            assertFalse(row.alternative.containsKey("minecraft:prismarine_shard"));
        }
    }
    @Test void refreshSubtractsTheExistingPromiseAndChecksTheRevisionAgainOnClick(){
        var old=track(new Stock(2,1,0));
        assertEquals(NONE,increase(old.left(),NONE,old.left(),need));
        var diff=increase(new Stock(5,1,3),new Stock(2,0,0),old.left(),need);
        assertEquals(new Stock(2,0,3),diff);
        var add=offers.preview(player,new JourneySlip(trip.key(),true,diff),Focus.SITES,5,2,old.revision());
        var next=offers.take(player,add.id(),6).confirm(data,player,new Stock(3,0,1));
        assertEquals(new Stock(3,1,1),next.left());
        assertEquals(NONE,next.received());
        assertEquals(NONE,increase(next.left(),NONE,next.left(),need));
        assertThrows(IllegalArgumentException.class,()->add.confirm(data,player,need));
        assertFalse(cancel(data,player,old.revision()));
        var amendment=offers.preview(player,slip,Focus.SITES,6,2,next.revision());
        var paid=ReturnOrder.Change.prepare(data,player,next.revision(),new Stock(2,0,1));
        assertTrue(paid.publish(data,Outcome.APPLIED));
        assertThrows(IllegalArgumentException.class,()->amendment.confirm(data,player,need));
        var current=load(data,player);
        var extra=offers.preview(player,new JourneySlip(trip.key(),true,new Stock(1,1,0)),Focus.SITES,7,2,current.revision());
        var updated=extra.confirm(data,player,need);
        assertEquals(current.received(),updated.received());
        assertEquals(new Stock(2,2,0),updated.left());
        assertThrows(IllegalArgumentException.class,()->extra.confirm(data,player,need));
    }
    @Test void pooledBatchKeepsTheKitchenAndTransitIndependentAndDoesNotReserveRawForPromisedLights(){
        var waiting=track(new Stock(4,2,3));
        var journey=new StationTrip(Mode.DIVE,true);
        var match=new TransitDesk.Match(trip,Focus.SITES,need,waiting);
        var tasks=new BatchPlan(List.of(DepotTask.travel(journey),new DepotTask(DepotTask.Purpose.BED)));
        String lantern="minecraft:lantern";
        var boxed=Map.of(StationPlan.Job.TRIP,Map.of(lantern,2),StationPlan.Job.KITCHEN,Map.of(lantern,5));
        var batch=tasks.run(Map.of(lantern,1),boxed,(task,plan)->{
            if(task.trip().mode()!=null)journey.apply(plan,need,NONE,ProvisionOrderTest.active(Mode.DIVE),true,match);
            else plan.row(StationPlan.Job.SHOP);
        });
        var line=batch.lines().get(0);
        assertEquals(2,line.boxed().get(lantern));
        assertEquals(1,line.loose().get(lantern));
        assertEquals(2,batch.needs(false).get(lantern));
        assertTrue(line.row().work.isEmpty());
    }
    @Test void cancellingOnlyOneKindDoesNotCountAsReceivingItOrRevokeOtherGoods(){
        var order=track(need);
        var moved=new Stock(1,1,1);
        var change=ReturnOrder.Change.prepare(data,player,order.revision(),moved);
        assertTrue(change.publish(data,Outcome.APPLIED));
        var partial=load(data,player);
        assertTrue(cancel(data,player,partial.revision(),Line.MEALS));
        var kept=load(data,player);
        assertEquals(moved,kept.received());
        assertEquals(new Stock(5,0,2),kept.left());
        assertEquals(new Stock(0,1,0),limit(data,player,slip,null,need.missing(moved)));
        assertFalse(cancel(data,player,partial.revision(),Line.LIGHTS));
        assertFalse(cancel(data,player,kept.revision(),Line.MEALS));
        assertTrue(cancel(data,player,kept.revision(),Line.POWDERS));
        assertTrue(cancel(data,player,load(data,player).revision(),Line.LIGHTS));
        assertFalse(data.contains(KEY));
    }
    @Test void visibleLoosePackedUnseenAndDeferredColumnsNeverShareOneUnit(){
        var order=track(need);
        var current=new Stock(5,1,1);
        var view=order.view(current,new Stock(2,1,0),new Stock(1,2,3));
        assertEquals(new Stock(2,1,0),view.loose());
        assertEquals(new Stock(1,0,1),view.sealed());
        assertEquals(new Stock(2,0,0),view.unseen());
        assertEquals(new Stock(1,1,2),view.deferred());
        assertEquals(order,load(data,player));
    }
    @Test void commandsAcceptTheExactChatTokensAndTripLengths(){
        var tree=new CommandDispatcher<CommandSourceStack>();
        tree.register(DepartureDesk.commands());
        for(String input:List.of("track "+player,"release "+player,"split "+player,"release "+player+"_MEALS","receive "+player+"_"+slip.code())){
            var parsed=tree.parse("trip "+input,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead());
            assertNotNull(parsed.getContext().getCommand());
        }
    }
}
