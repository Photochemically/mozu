package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.GroundTrailTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class LavaUseTest {
    static final String ANDESITE="create:compacting/andesite_from_flint";
    static int material(RewardReceipts r,Ref source,String item){
        r.add(ground(source,item,UUID.randomUUID()));int id=r.size();
        r.add(travelBelt(source,SAW,id,0,1,0,null));
        var cut=new YieldPlan(List.of(new YieldPlan.Output(product("minecraft:flint"),4),
                new YieldPlan.Output(product("minecraft:gravel"),2)));
        r.add(travelBelt(source,YIELD,id,id+2,1,0,cut.save()));
        for(int branch:List.of(id+2,id+2+MAX)){
            var g=r.trail.onBelt(branch);var uuid=UUID.randomUUID();int count=r.trail.count(g);
            eject(r,g.ref(),branch,count,uuid);r.add(travelBelt(g.ref(),BASIN,branch,0,count,0,null));
        }
        return id+2;
    }
    static int press(RewardReceipts r,int flint,int remaining,int prior,LavaUse lava){
        var out=new YieldPlan(List.of(new YieldPlan.Output(product("minecraft:andesite"),1)));
        var plan=new MixPlan(List.of(new MixPlan.Debit(flint,2),new MixPlan.Debit(flint+MAX,1)),out,List.of(prior),false,lava);
        r.add(travelBelt(r.trail.onBelt(flint).ref(),MIX,flint,r.size()+1,2,remaining,plan.save()));
        return r.size();
    }
    @Test void tenUsesConsumeOneBucketAndNeverIncreasePersonalIncome(){
        var f=new RewardReceiptTest();var r=f.receipts;
        int last=0;
        for(int i=0;i<5;i++){
            var flint=material(r,f.gift(1),ITEM);
            int made=press(r,flint,2,0,new LavaUse(ANDESITE,1000-200*i,last));
            last=press(r,flint,0,made,new LavaUse(ANDESITE,900-200*i,made));
            MixPlanTest.collect(r,last,f.player);
        }
        assertEquals(3600,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
        assertThrows(IllegalArgumentException.class,()->new LavaUse(ANDESITE,0,1));
    }
    @Test void incorrectPreviousOrWrongStoneCannotTakeInput(){
        var f=new RewardReceiptTest();var r=f.receipts;
        int flint=material(r,f.gift(1),ITEM);int first=press(r,flint,2,0,new LavaUse(ANDESITE,1000,0));
        for(var invalid:List.of(new LavaUse(ANDESITE,900,first-1),new LavaUse(ANDESITE,800,first),
                new LavaUse("create:compacting/diorite_from_flint",900,first)))
            assertThrows(IllegalArgumentException.class,()->press(r,flint,0,first,invalid));
        assertEquals(2,r.trail.count(r.trail.onBelt(flint)));
        int made=press(r,flint,0,first,new LavaUse(ANDESITE,900,first));
        int other=material(r,f.gift(1),ITEM);
        assertThrows(IllegalArgumentException.class,()->press(r,other,2,0,new LavaUse(ANDESITE,900,first)));
        assertEquals(2,r.trail.count(r.trail.onBelt(made)));
    }
    @Test void reagentIdsAndMillibucketsAreExact(){
        for(var s:LavaUse.Stone.values()){
            var row=new LavaUse(s.recipe,1000,0);
            var split=List.of(new MixPlan.Debit(1,1),new MixPlan.Debit(2,1),new MixPlan.Debit(3,1));
            row.checkInputs(List.of("minecraft:flint",s.base,"minecraft:flint"),split);
            assertThrows(IllegalArgumentException.class,()->row.checkInputs(List.of(s.base,s.base,"minecraft:flint"),split));
        }
        assertThrows(IllegalArgumentException.class,()->new LavaUse(ANDESITE,850,1));
        assertThrows(IllegalArgumentException.class,()->new LavaUse(ANDESITE,900,0));
        assertThrows(IllegalArgumentException.class,()->new LavaUse(ANDESITE,1000,1));
        assertThrows(IllegalArgumentException.class,()->new LavaUse("other:mod",1000,0));
    }
}
