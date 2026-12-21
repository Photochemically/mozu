package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.FluidBill.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.GroundTrailTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class FluidBillTest {
    static FluidBill blend(Lot lava,Lot water){
        return new FluidBill(TRIAL,List.of(new Dose(lava,100),new Dose(water,250)));
    }
    static int charge(RewardReceipts book,int flint,int gravel,int left,int carry,FluidBill bill){
        var plan=new MixPlan(List.of(new MixPlan.Debit(flint,2),new MixPlan.Debit(gravel,1)),
                new YieldPlan(List.of(new YieldPlan.Output(product("minecraft:andesite"),1))),
                List.of(carry),false,null,bill);
        book.add(travelBelt(book.trail.onBelt(flint).ref(),MIX,flint,book.size()+1,2,left,plan.save()));
        return book.size();
    }
    static int attach(RewardReceipts book,int branch,boolean restart){
        var g=book.trail.onBelt(branch);
        book.add(travelBelt(g.ref(),restart?RESUME_BASIN:RELOAD,branch,book.size()+1,book.trail.count(g),0,null));
        return book.size();
    }
    @Test void refillAfterUnloadingCannotSpendEitherPriorRowTwice(){
        var f=new RewardReceiptTest();var r=f.receipts;
        int x=LavaUseTest.material(r,f.gift(1),ITEM);
        var first=blend(Lot.hand(LAVA),Lot.pipe(WATER,630));
        int last=charge(r,x,x+RewardReceipts.MAX,2,0,first);
        var lava=first.doses().get(0).remaining(last).reload().topUp(100);
        var water=first.doses().get(1).remaining(last).reload();
        assertEquals(90,new Dose(lava,100).manual());
        int a=attach(r,x,false),b=attach(r,x+RewardReceipts.MAX,false),c=attach(r,last,false);
        assertThrows(IllegalArgumentException.class,()->charge(r,a,b,0,c,blend(lava,new Lot(WATER,379,0,last,0,true))));
        int made=charge(r,a,b,0,c,blend(lava,water));
        assertFalse(r.trail.unspent(OVER,lava));assertFalse(r.trail.unspent(OVER,water));
        MixPlanTest.collect(r,made,f.player);
        assertEquals(720,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void twoInputsPriorOutputAndBothTanksSurviveRepeatedPausedCheckpoints(){
        var f=new RewardReceiptTest();var r=f.receipts;
        int x=LavaUseTest.material(r,f.gift(1),ITEM);
        var bill=blend(Lot.hand(LAVA),Lot.pipe(WATER,600));
        int ready=charge(r,x,x+RewardReceipts.MAX,2,0,bill);
        var proofs=new ListTag();
        for(int id:List.of(x,x+RewardReceipts.MAX,ready)){
            var g=r.trail.onBelt(id);
            var stamp=new BeltStamp(f.d.id,0,OVER,0,id==x?1:0,id,ready,g.ref(),r.trail.count(g));
            proofs.add(new MachineStamp(id==ready?MachineStamp.Bank.BASIN_OUT:MachineStamp.Bank.BASIN_IN,stamp).save());
        }
        var run=BuildingDiscovery.restore(f.d.checkpoint());
        var rows=MachineStamp.read(proofs,EnumSet.of(MachineStamp.Bank.BASIN_IN,MachineStamp.Bank.BASIN_OUT));
        for(int i=0;i<3;i++){
            for(var row:rows)assertNotNull(row.ticket().parked(run,OVER,0));
            run=BuildingDiscovery.restore(run.checkpoint());
        }
        run.resume();var ids=new ArrayList<Integer>();var book=run.rewards.receipts;
        for(var row:rows){
            var next=row.ticket().consume(run,OVER,0,22,row.bank().resume());
            assertNotNull(next);ids.add(next.number());
        }
        var lots=new ArrayList<Lot>();
        for(var dose:bill.doses()){
            var s=new TankRecovery.Stamp(run.id,0,OVER,0,2+lots.size(),ready,dose.remaining(ready));
            assertTrue(s.valid(run,OVER,0,null));lots.add(s.lot().reload());
        }
        int done=charge(book,ids.get(0),ids.get(1),0,ids.get(2),blend(lots.get(0).topUp(100),lots.get(1)));
        MixPlanTest.collect(book,done,f.player);
        assertEquals(720,book.earned(f.player,0,book.size()));
        assertEquals(book.report(),BuildingDiscovery.restore(run.checkpoint()).rewards.receipts.report());
    }
    @Test void nonIntegralRatiosAndRoundingStayInTank(){
        for(int hand=1;hand<=900;hand++){
            var lot=new Lot(LAVA,1000,hand,1,1000-hand,false);int sum=0;
            for(int i=0;i<10;i++){
                var step=new Dose(lot,100);sum+=step.manual();lot=step.remaining(2+i);
            }
            assertNull(lot);assertEquals(hand,sum);
        }
        assertThrows(IllegalArgumentException.class,()->Lot.pipe(LAVA,1000).topUp(1));
        assertThrows(IllegalArgumentException.class,()->new Lot(WATER,250,100,0,150,false));
        assertThrows(IllegalArgumentException.class,()->new Lot(LAVA,200,100,4,120,false));
    }
    @Test void engineeringSharesRemainInsideThePipeAllowance(){
        for(int n=1;n<=100;n++){
            var lot=new Lot(LAVA,900,900,7,0,true).topUp(n,true);
            if(n<100)lot=lot.topUp(100-n);
            int manual=0,other=0;
            for(int i=1;i<=10;i++){
                assertEquals(lot,Lot.read(lot.save()));var debit=new Dose(lot,100);
                manual+=debit.manual();other+=debit.engineering();
                assertTrue(debit.manual()+debit.engineering()<=100);
                lot=debit.remaining(10+i);
            }
            assertNull(lot);assertEquals(n,other);assertEquals(900,manual);
        }
        assertThrows(IllegalArgumentException.class,()->new Lot(LAVA,1000,900,1,100,true,50,0));
    }
    @Test void previousPipeCannotBeReassignedToAnotherSupplier(){
        var f=new RewardReceiptTest();var r=f.receipts;
        int base=LavaUseTest.material(r,f.gift(1),ITEM);
        var first=blend(Lot.pipe(LAVA,500),Lot.engineering(WATER,600));
        int id=charge(r,base,base+RewardReceipts.MAX,2,0,first);
        var left=first.doses().get(0).remaining(id).topUp(60,true);
        assertFalse(r.trail.unspent(OVER,new Lot(WATER,350,0,id,0,false)));
        assertTrue(r.trail.unspent(OVER,left));
        var refill=blend(left,first.doses().get(1).remaining(id).reload());
        assertEquals(refill,FluidBill.read(refill.save()));
        int made=charge(r,base,base+RewardReceipts.MAX,0,id,refill);
        MixPlanTest.collect(r,made,f.player);
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void wrongLiquidOrRecipeCannotBeInferred(){
        assertThrows(IllegalArgumentException.class,()->blend(Lot.pipe(WATER,400),Lot.hand(WATER)));
        assertThrows(IllegalArgumentException.class,()->new FluidBill(TRIAL,List.of(new Dose(Lot.hand(LAVA),100))));
        assertThrows(IllegalArgumentException.class,()->new FluidBill("other:tea",List.of(new Dose(Lot.hand(WATER),100))));
        assertThrows(IllegalArgumentException.class,()->new Dose(Lot.pipe(LAVA,99),100));
        assertThrows(IllegalArgumentException.class,()->Lot.pipe("minecraft:milk",100));
        var bill=new FluidBill(BasinWater.DOUGH,List.of(new Dose(Lot.pipe(WATER,900).topUp(100),1000)));
        assertEquals(bill,FluidBill.read(bill.save()));
        assertEquals(0,bill.doses().get(0).manual());assertEquals("create:dough",bill.output());
    }
    @Test void savedTankRequiresFreshBlockNativeTankAndUnspentBalance(){
        var f=new FreightRecoveryTest();f.start(1,true);
        var d=f.f.d;var stamp=new TankRecovery.Stamp(d.id,0,OVER,0,2,2,Lot.pipe(LAVA,430));
        assertEquals(stamp,TankRecovery.Stamp.read(stamp.save()));
        var tanks=new ListTag();var n=new CompoundTag();var row=new CompoundTag();var inner=new CompoundTag();
        inner.putString("FluidName",LAVA);inner.putInt("Amount",430);row.put("TankContent",inner);
        tanks.add(row);tanks.add(new CompoundTag());n.put("InputTanks",tanks);
        assertTrue(stamp.matches(n));inner.putInt("Amount",431);assertFalse(stamp.matches(n));
        inner.putInt("Amount",430);inner.put("Tag",new CompoundTag());assertFalse(stamp.matches(n));
        f.crossing(TankRecovery.KEY,stamp.save());
        assertFalse(stamp.valid(d,OVER,4,f.fresh));assertFalse(stamp.valid(d,"minecraft:the_end",0,f.fresh));
        assertFalse(stamp.valid(d,OVER,0,f.old));assertTrue(stamp.valid(d,OVER,0,f.fresh));
        assertFalse(stamp.valid(d,OVER,0,f.fresh));
        var fake=new TankRecovery.Stamp(d.id,0,OVER,0,2,2,new Lot(LAVA,430,0,1,0,false));
        f.crossing(TankRecovery.KEY,fake.save());assertFalse(fake.valid(d,OVER,0,f.fresh));
    }
}
