package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.GroundTrailTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class MixPlanTest {
    @Test void onlyCanonicalSingleDoughCanCarryTheExchange(){
        var input=List.of(unit(1));var prior=List.of(0);
        var dough=new YieldPlan(List.of(out("create:dough",1)));
        var plan=new MixPlan(input,dough,prior,true);
        assertTrue(MixPlan.read(plan.save()).water());
        assertFalse(MixPlan.read(new MixPlan(input,dough,prior).save()).water());
        var bad=plan.save();bad.putString("Water","minecraft:water");
        assertThrows(IllegalArgumentException.class,()->MixPlan.read(bad));
        assertThrows(IllegalArgumentException.class,()->new MixPlan(input,new YieldPlan(List.of(out("create:dough",2))),prior,true));
        assertThrows(IllegalArgumentException.class,()->new MixPlan(input,new YieldPlan(List.of(out("minecraft:bread",1))),prior,true));
        assertThrows(IllegalArgumentException.class,()->new MixPlan(List.of(new MixPlan.Debit(1,2)),dough,prior,true));
    }
    @Test void bucketProofCannotAuthorizeADifferentInput(){
        var source=enter(f.gift(1),ITEM,1);
        var plan=new MixPlan(List.of(unit(1)),new YieldPlan(List.of(out("create:dough",1))),List.of(0),true);
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(source,MIX,1,3,1,0,plan.save())));
        assertEquals(1,r.trail.count(r.trail.onBelt(1)));
    }
    final RewardReceiptTest f=new RewardReceiptTest();
    final RewardReceipts r=f.receipts;
    Ref enter(Ref source,String id,int n){
        r.add(ground(source,id,UUID.randomUUID()));
        r.add(travelBelt(source,BASIN,r.size(),0,n,0,null));
        return source;
    }
    static YieldPlan.Output out(String name,int units){return new YieldPlan.Output(product(name),units);}
    static MixPlan mix(List<MixPlan.Debit> inputs,List<Integer> prior,YieldPlan.Output... outputs){
        return new MixPlan(inputs,new YieldPlan(List.of(outputs)),prior);
    }
    static MixPlan.Debit unit(int id){return new MixPlan.Debit(id,1);}
    static final String PRODUCT="minecraft:light_blue_dye";
    static void collect(RewardReceipts book,int id,UUID player){
        var g=book.trail.onBelt(id);int n=book.trail.count(g);
        book.withdraw(g,new GroundTrail.Intake(OVER,n,0,n),COLLECT,player,43);
    }
    @Test void exemptionsStayWithTheirInputThroughSplitHopperAndReload(){
        var ref=enter(line(f.d,BOOK,"patchouli:guide_book",1,100),"patchouli:guide_book",1);
        enter(f.gift(2),ITEM,2);
        var plan=mix(List.of(unit(1),unit(3)),List.of(0,0),out(PRODUCT,2),out("minecraft:stick",1));
        r.add(travelBelt(ref,MIX,1,5,1,0,plan.save()));
        assertEquals(1,r.trail.count(r.trail.onBelt(3)));
        var saved=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        assertEquals(r.report(),saved.report());
        saved.withdraw(saved.trail.onBelt(5),new GroundTrail.Intake(OVER,2,1,1),PULL,null,21);
        collect(saved,5,f.player);collect(saved,4101,f.other);
        assertEquals(240,saved.earned(f.player,0,8));assertEquals(240,saved.earned(f.other,0,8));
        collect(saved,3,f.player);
        assertEquals(960,saved.earned(f.player,0,9));
    }
    @Test void mergedStockIsOnlyAddedToItsOwnOutputAndAlreadyPulledShareIsNotReused(){
        var ref=enter(f.gift(3),ITEM,3);
        var first=mix(List.of(unit(1)),List.of(0),out(PRODUCT,2));
        r.add(travelBelt(ref,MIX,1,3,1,2,first.save()));
        r.withdraw(r.trail.onBelt(3),new GroundTrail.Intake(OVER,2,1,1),PULL,null,21);
        var second=mix(List.of(unit(1)),List.of(3,0),out(PRODUCT,1),out("minecraft:stick",2));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,STACK_GRIND,1,5,1,1,second.save())));
        r.add(travelBelt(ref,MIX,1,5,1,1,second.save()));
        assertNull(r.trail.onBelt(3));assertEquals(2,r.trail.count(r.trail.onBelt(5)));
        var saved=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        collect(saved,5,f.player);collect(saved,4101,f.other);collect(saved,1,f.other);
        assertEquals(600,saved.earned(f.player,0,8));assertEquals(1200,saved.earned(f.other,0,8));
    }
    @Test void invalidSecondInputOrCarryDoesNotPostFirstInput(){
        var ref=enter(f.gift(1),ITEM,1);enter(f.gift(1),ITEM,1);
        for(var bad:List.of(mix(List.of(unit(1),unit(4)),List.of(0),out(PRODUCT,1)),
                mix(List.of(unit(1),new MixPlan.Debit(3,2)),List.of(0),out(PRODUCT,1)),
                mix(List.of(unit(1)),List.of(3),out(PRODUCT,1)),mix(List.of(unit(1)),List.of(3),out(ITEM,64)))){
            assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,MIX,1,5,1,0,bad.save())));
            assertEquals(4,r.size());assertEquals(1,r.trail.count(r.trail.onBelt(1)));assertNotNull(r.trail.onBelt(3));
        }
    }
    @Test void cannotReuseSameBranchOrInjectUnknownFields(){
        assertThrows(IllegalArgumentException.class,()->mix(List.of(unit(1),unit(1)),List.of(0),out(PRODUCT,1)));
        assertThrows(IllegalArgumentException.class,()->mix(List.of(unit(1)),List.of(1),out(PRODUCT,1)));
        var tag=mix(List.of(unit(1)),List.of(0),out(PRODUCT,1)).save();tag.putInt("Extra",3);
        assertThrows(IllegalArgumentException.class,()->MixPlan.read(tag));
    }
    @Test void partitionsConserveEveryOriginAndEveryShipmentRegardlessOfInsertionOrder(){
        var a=new Ref(1,0);var b=new Ref(1,1);var c=new Ref(10,0);var d=new Ref(2,0);
        for(var values:List.of(Map.of(a,18L,b,18L,c,18L,d,18L),
                Map.of(a,7L,b,0L,c,111L,d,1L),Map.of(a,0L,d,0L),Map.of(a,10000000000L,b,9999999999L))){
            long total=values.values().stream().mapToLong(Long::longValue).sum();
            var reverse=new LinkedHashMap<Ref,Long>();
            values.forEach((k,v)->reverse.put(k,v));var keys=new ArrayList<>(reverse.keySet());
            Collections.reverse(keys);reverse.clear();keys.forEach(k->reverse.put(k,values.get(k)));
            for(int n:new int[]{1,3,4,17,64}){
                var sums=new HashMap<Ref,Long>();
                for(int i=0;i<n;i++){
                    var part=RewardReceipts.divide(values,n,i,1);
                    assertEquals(YieldPlan.share(total,n,i,1),part.values().stream().mapToLong(Long::longValue).sum());
                    part.forEach((ref,v)->{assertTrue(v>=0);sums.merge(ref,v,Long::sum);});
                    assertEquals(RewardReceipts.divide(reverse,n,0,i+1),sums);
                }
                assertEquals(values,sums);
            }
        }
    }
    @Test void sideBufferPersistsOnlyTheUnpaidRemainder(){
        var ref=enter(f.gift(2),ITEM,2);
        var plan=mix(List.of(unit(1)),List.of(0),out(PRODUCT,3));
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.trail.onBelt(1),
                new GroundTrail.Intake(OVER,2,1,1),SPOUT,null,20));
        r.add(travelBelt(ref,MIX,1,3,1,1,plan.save()));
        r.withdraw(r.trail.onBelt(3),new GroundTrail.Intake(OVER,3,1,2),SPOUT,null,21);
        var next=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        assertEquals(1,next.trail.count(next.trail.onBelt(3)));
        next.withdraw(next.trail.onBelt(3),new GroundTrail.Intake(OVER,1,0,1),SPOUT,null,23);
        assertNull(next.trail.onBelt(3));assertEquals(0,next.earned(f.player,0,next.size()));
        assertEquals(1,next.remaining(ref));
    }
    @Test void ordinaryMillOutputCanMergeWithTheNextCycleButNotABasin(){
        var ref=f.gift(2);
        r.add(ground(ref,ITEM,UUID.randomUUID()));
        r.add(travelBelt(ref,MILL,1,0,2,0,null));
        var first=new YieldPlan(List.of(out(PRODUCT,2)));
        r.add(travelBelt(ref,GRIND,1,3,1,1,first.save()));
        var second=mix(List.of(unit(1)),List.of(3),out(PRODUCT,1));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,MIX,1,4,1,0,second.save())));
        r.add(travelBelt(ref,STACK_GRIND,1,4,1,0,second.save()));
        collect(r,4,f.player);
        assertEquals(1440,r.earned(f.player,0,5));
    }
    @Test void secondBasinMayUsePartOfTransferredProductWithoutResettingExemption(){
        var source=enter(line(f.d,BOOK,"patchouli:guide_book",1,100),"patchouli:guide_book",1);
        enter(f.gift(1),ITEM,1);
        var first=mix(List.of(unit(1),unit(3)),List.of(0),out(PRODUCT,2));
        r.add(travelBelt(source,MIX,1,5,1,0,first.save()));
        var branch=r.trail.onBelt(5).ref();
        r.add(travelBelt(branch,FEED,5,6,2,0,null));
        assertNull(r.trail.onBelt(5));
        enter(f.gift(1),ITEM,1);
        var second=mix(List.of(unit(6),unit(7)),List.of(0),out("minecraft:cyan_dye",2));
        r.add(travelBelt(branch,MIX,6,9,1,1,second.save()));
        assertEquals(0,r.earned(f.player,0,r.size()));
        var next=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        collect(next,9,f.player);collect(next,6,f.other);
        assertEquals(1080,next.earned(f.player,0,11));
        assertEquals(360,next.earned(f.other,0,11));
    }
    @Test void oneRealHopperUnitOnlyAndNoPlayerCredit(){
        var ref=enter(f.gift(3),ITEM,3);
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,3,1,2),PULL,null,40));
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,3,2,1),PULL,f.player,40));
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,3,2,1),PULL,null,40);
        assertEquals(2,r.remaining(ref));assertEquals(0,r.earned(f.player,0,3));
    }
}
