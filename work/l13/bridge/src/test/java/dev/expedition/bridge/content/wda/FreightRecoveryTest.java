package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.GroundTrailTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class FreightRecoveryTest {
    final RewardReceiptTest f=new RewardReceiptTest();
    final RewardReceipts r=f.receipts;
    final Object old=new Object(),fresh=new Object();
    final UUID id=UUID.randomUUID();
    Ref start(int size,boolean belt){
        var a=f.gift(size);r.add(ground(a,ITEM,id));
        if(belt)r.add(travelBelt(a,BELT,1,0,size,0,null));
        else r.withdraw(r.ground(id),new GroundTrail.Intake(OVER,size,0,size),HOPPER,null,12);
        return a;
    }
    CompoundTag serialized(String key,CompoundTag saved){
        var block=new CompoundTag();var proof=new ListTag();proof.add(saved);block.put(key,proof);
        block.putInt("x",0);block.putInt("y",0);block.putInt("z",0);
        var list=new ListTag();list.add(block);var root=new CompoundTag();root.put("block_entities",list);
        return root;
    }
    void crossing(String key,CompoundTag saved){
        var chunks=f.d.freight.chunks;
        chunks.leave(OVER,0,old);chunks.save(OVER,0,old,serialized(key,saved));chunks.arrive(OVER,0,fresh);
    }
    @Test void cleanChunkMayUseLastAutosaveOnlyAfterUnload(){
        var c=f.d.freight.chunks;var name=BeltStamp.KEY;
        var stamp=new CompoundTag();stamp.putInt("test",1);
        var root=serialized(name,stamp);
        c.save(OVER,0,old,root);c.arrive(OVER,0,fresh);
        assertFalse(c.claim(OVER,0,fresh,name,stamp));
        c.save(OVER,0,old,root);c.save(OVER,0,old,new CompoundTag());
        c.leave(OVER,0,old);c.arrive(OVER,0,fresh);
        assertFalse(c.claim(OVER,0,fresh,name,stamp));
        c.save(OVER,0,old,root);c.leave(OVER,0,old);c.arrive(OVER,0,fresh);
        assertTrue(c.claim(OVER,0,fresh,name,stamp));
        assertFalse(c.claim(OVER,0,fresh,name,stamp));
    }
    @Test void reloadRequiresExactSerializedTicketAndFreshChunk(){
        var a=start(2,true);var proof=new BeltStamp(f.d.id,0,OVER,0,1,1,2,a,2);
        assertNull(proof.consume(f.d,OVER,0,24,REJOIN,fresh,BeltStamp.KEY,proof.save()));
        crossing(BeltStamp.KEY,proof.save());
        assertNull(proof.consume(f.d,OVER,0,24,REJOIN,old,BeltStamp.KEY,proof.save()));
        assertNull(proof.consume(f.d,OVER,0,24,REJOIN,fresh,BeltStamp.KEY,new CompoundTag()));
        var restored=proof.consume(f.d,OVER,0,24,REJOIN,fresh,BeltStamp.KEY,proof.save());
        assertNotNull(restored);assertEquals(3,restored.number());
        assertNull(proof.consume(f.d,OVER,0,24,REJOIN,fresh,BeltStamp.KEY,proof.save()));
        assertEquals(0,r.earned(f.player,0,3));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void hopperBindsOriginalSlotAndNeverItsClone(){
        start(2,false);var stock=new HopperStamp.Stock(OVER,2,2,new DrainPlan(List.of(2),0));
        var stamp=new HopperStamp(f.d.id,0,0,3,stock);
        var item=product(ITEM);item.putByte("Count",(byte)2);var nativeItem=item.copy();nativeItem.putByte("Slot",(byte)3);
        var n=new CompoundTag();var rows=new ListTag();rows.add(nativeItem);n.put("Items",rows);
        assertTrue(stamp.matches(n,item));nativeItem.putByte("Slot",(byte)2);assertFalse(stamp.matches(n,item));
        nativeItem.putByte("Slot",(byte)3);n.putString("LootTable","a:b");assertFalse(stamp.matches(n,item));
        var list=new ListTag();list.add(stamp.save());assertEquals(stamp,HopperStamp.read(list).get(0));
        list.add(new HopperStamp(f.d.id,0,0,4,stock).save());assertThrows(IllegalArgumentException.class,()->HopperStamp.read(list));
        crossing(HopperStamp.KEY,stamp.save());
        assertFalse(stamp.valid(f.d,OVER,1,fresh));assertFalse(stamp.valid(f.d,OVER,0,old));
        assertTrue(stamp.valid(f.d,OVER,0,fresh));assertFalse(stamp.valid(f.d,OVER,0,fresh));
    }
    @Test void partialRelayThenResumeOnlyAccountsForTheRemainingUnits(){
        var a=start(3,false);var plan=new DrainPlan(List.of(2),0);
        r.add(new Event(a,RELAY,0,13,null,null,null,new GroundTrail.Motion(2,3,1,2,OVER),new GroundTrail.Intake(OVER,3,2,1)));
        assertThrows(IllegalArgumentException.class,()->r.trail.inspect(new HopperStamp.Stock(OVER,2,2,plan)));
        var stock=new HopperStamp.Stock(OVER,3,2,plan);
        assertEquals(2,r.trail.inspect(stock).progress().remaining);
        var ticket=new Event(a,RESLOT,0,14,null,null,stock.save());r.add(ticket);
        assertThrows(IllegalArgumentException.class,()->r.add(ticket));
        var run=BuildingDiscovery.restore(f.d.checkpoint());run.resume();var book=run.rewards.receipts;
        assertThrows(IllegalArgumentException.class,()->book.add(ticket));
        book.add(new Event(a,RELAY,0,15,null,null,null,new GroundTrail.Motion(2,5,1,1,OVER),new GroundTrail.Intake(OVER,2,1,1)));
        MixPlanTest.collect(book,5,f.player);
        assertEquals(720,book.earned(f.player,0,book.size()));
    }
    @Test void mixedSlotRequiresAllOriginalUnitsAndCanFinishOnlyOnce(){
        var a=start(2,false);var plan=new DrainPlan(List.of(2),3);
        assertThrows(IllegalArgumentException.class,()->r.trail.inspect(new HopperStamp.Stock(OVER,2,4,plan)));
        var stock=new HopperStamp.Stock(OVER,2,5,plan);var progress=r.trail.inspect(stock).progress();
        assertEquals(plan,progress.resumable());progress.sent(new Object(),4);assertNull(progress.resumable());
        r.add(new Event(a,RESLOT,0,13,null,null,stock.save()));
        assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,RELAY,0,14,null,null,null,
                new GroundTrail.Motion(2,4,1,1,OVER),new GroundTrail.Intake(OVER,2,1,1))));
        assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,DRAIN,0,14,null,null,
                new DrainPlan(List.of(2),0).save(),null,new GroundTrail.Intake(OVER,2,0,2))));
        r.add(new Event(a,DRAIN,0,14,null,null,plan.save(),null,new GroundTrail.Intake(OVER,5,0,5)));
        assertThrows(IllegalArgumentException.class,()->r.trail.inspect(new HopperStamp.Stock(OVER,4,5,plan)));
        assertEquals(0,r.earned(f.player,0,r.size()));
    }
    @Test void interruptedDeliveriesRemainBoundAndCannotBecomeBeltCredit(){
        var a=start(5,false);var plan=new DrainPlan(List.of(2),0);
        var stock=new HopperStamp.Stock(OVER,2,3,plan,List.of(2));
        r.add(new Event(a,RESLOT,0,14,null,null,stock.save()));
        assertThrows(IllegalArgumentException.class,()->r.trail.inspect(new HopperStamp.Stock(OVER,3,4,plan,List.of(1))));
        assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,RELAY,0,15,null,null,null,
                new GroundTrail.Motion(2,4,1,4,OVER),new GroundTrail.Intake(OVER,5,4,1))));
        var next=new HopperStamp.Stock(OVER,3,1,plan,List.of(2,2));
        r.add(new Event(a,RESLOT,0,16,null,null,next.save()));
        for(var targets:List.of(List.<Integer>of(),List.of(1,4),List.of(4,1))){
            assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,DRAIN,0,17,null,null,
                    new DrainPlan(List.of(2),0,targets).save(),null,new GroundTrail.Intake(OVER,5,0,5))));
        }
        r.add(new Event(a,DRAIN,0,17,null,null,new DrainPlan(List.of(2),0,List.of(3,2)).save(),null,new GroundTrail.Intake(OVER,5,0,5)));
        assertFalse(r.trail.pendingLoad(2));assertEquals(0,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void receiverIdentityIsPrivateAndUnique(){
        start(6,false);var plan=new DrainPlan(List.of(2),1);
        var row=new HopperStamp.Stock(OVER,2,4,plan,List.of(2,1));
        var first=new HopperStamp.Receiver(4,id,10);
        var second=new HopperStamp.Receiver(5,UUID.randomUUID(),1);
        var s=new HopperStamp(f.d.id,0,0,2,row,List.of(first,second));var list=new ListTag();list.add(s.save());
        assertEquals(List.of(s),HopperStamp.read(list));
        var json=new com.google.gson.JsonObject();row.report(json);assertFalse(json.toString().contains(id.toString()));
        assertEquals("[2,1]",json.get("delivered").toString());
        for(var bad:List.of(first,new HopperStamp.Receiver(7,id,1),new HopperStamp.Receiver(0,UUID.randomUUID(),1)))
            assertThrows(IllegalArgumentException.class,()->new HopperStamp(f.d.id,0,0,2,row,List.of(first,bad)));
        assertThrows(IllegalArgumentException.class,()->r.trail.inspect(new HopperStamp.Stock(OVER,2,5,plan,List.of(2,1))));
    }
    @Test void pausedSaveDoesNotRenewOrSpendAParkedShipment(){
        var a=start(2,true);var ticket=new BeltStamp(f.d.id,0,OVER,0,1,1,2,a,2);
        assertNull(ticket.parked(f.d,OVER,0));
        var copy=BuildingDiscovery.restore(f.d.checkpoint());
        for(int i=0;i<3;i++){
            assertNotNull(ticket.parked(copy,OVER,0));
            assertNull(ticket.parked(copy,OVER,1));
            assertNull(ticket.parked(copy,"minecraft:the_end",0));
            assertNull(ticket.consume(copy,OVER,0,21));
            assertEquals(2,copy.rewards.receipts.size());
            copy=BuildingDiscovery.restore(copy.checkpoint());
        }
        copy.resume();
        assertNull(ticket.parked(copy,OVER,0));
        assertNotNull(ticket.consume(copy,OVER,0,23));
        copy.pause();
        assertNull(ticket.parked(copy,OVER,0));
        assertNull(new BeltStamp(copy.id,1,OVER,0,1,1,2,a,2).parked(copy,OVER,0));
    }
    @Test void savingBeforeStatusNeverSelectsOrReopensASurvey(){
        var a=start(2,true);f.d.witnessed=true;var db=new DiscoveryJournal();db.start(f.d);
        var disk=db.save(new CompoundTag());var proof=new BeltStamp(f.d.id,0,OVER,0,1,1,2,a,2);
        for(int i=0;i<3;i++){
            var loaded=DiscoveryJournal.load(disk);var paused=loaded.unfinished();
            var lookup=NaturalBuildings.pausedForSave(List.of(paused),f.d.id);
            assertSame(paused,lookup);assertFalse(lookup.observing());assertFalse(loaded.isDirty());
            assertNull(NaturalBuildings.pausedForSave(List.of(paused),"unknown"));
            assertNull(NaturalBuildings.pausedForSave(List.of(paused,paused),f.d.id));
            assertNotNull(proof.parked(lookup,OVER,0));assertEquals(0,lookup.epoch());
            assertEquals(disk,loaded.save(new CompoundTag()));
            if(i==2){
                lookup.resume();assertNull(NaturalBuildings.pausedForSave(List.of(paused),f.d.id));
                assertNotNull(proof.consume(lookup,OVER,0,20));assertNull(proof.consume(lookup,OVER,0,21));
                lookup.end("operator");assertNull(NaturalBuildings.pausedForSave(List.of(paused),f.d.id));
            }
        }
    }
    @Test void firstFillMayFollowMachineReattachmentButNotASpentOrStaleCheckpoint(){
        int base=LavaUseTest.material(r,f.gift(1),ITEM);var g=r.trail.onBelt(base);
        var tank=new TankRecovery.Stamp(f.d.id,0,OVER,0,2,r.size(),FluidBill.Lot.pipe(FluidBill.LAVA,440));
        var saved=BuildingDiscovery.restore(f.d.checkpoint());saved.resume();
        assertTrue(tank.valid(saved,OVER,0,null));
        assertFalse(saved.initialFillAtResume(1));
        var proof=new BeltStamp(f.d.id,0,OVER,0,1,base,r.size(),g.ref(),4);
        var item=proof.consume(saved,OVER,0,20,RESUME_BASIN);assertNotNull(item);
        assertTrue(tank.valid(saved,OVER,0,null));
        var feed=FluidBillTest.attach(saved.rewards.receipts,base+RewardReceipts.MAX,true);
        assertTrue(tank.valid(saved,OVER,0,null));
        FluidBillTest.charge(saved.rewards.receipts,item.number(),feed,2,0,
                FluidBillTest.blend(tank.lot().reload(),FluidBill.Lot.pipe(FluidBill.WATER,500)));
        assertFalse(tank.valid(saved,OVER,0,null));
        saved.pause();saved.resume();assertFalse(tank.valid(saved,OVER,0,null));
    }
    @Test void queueGapFreezesOnlyTheMissingBranch(){
        var a=start(2,true);var gap=new Event(a,QUEUE_GAP,0,20,null,null,null,new GroundTrail.Motion(1,0,2,0,OVER));
        r.add(gap);assertNull(r.trail.onBelt(1));assertThrows(IllegalArgumentException.class,()->r.add(gap));
        assertEquals(0,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
}
