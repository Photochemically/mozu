package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.PrecisionPlan.*;

class PrecisionPlanTest {
    static final double P=.8;
    @Test void eachBlankHasOneOutcomeRegardlessOfTheFifteenSteps(){
        var r=estimate(1,P);
        assertEquals(2,r.blanks());
        assertEquals(.96,r.probability(),1e-12);
        assertEquals(1.25,r.expected());
        assertEquals(30,r.deployments());
        assertEquals(10,r.wheels());
        assertEquals(.64,chance(2,P,2),1e-12);
        assertEquals(.896,chance(2,P,3),1e-12);
        assertEquals(4,estimate(2,P).blanks());
        assertEquals(5,estimate(3,P).blanks());
        assertEquals(.94208,chance(3,P,5),1e-12);
    }
    @Test void continuousDirectReturnsNeverReduceStartupStock(){
        var odds=odds(List.of(new Roll(ForgePlan.MECHANISM,1,120),new Roll("plate",1,8),
            new Roll(WheelOrder.SMALL,1,5),new Roll("misc",1,17)));
        var live=flow(odds,"plate"::equals);
        assertEquals(1.25,live.attempts(),1e-12);
        assertEquals(142d/120,live.plates(),1e-12);
        assertEquals(745d/120,live.small(),1e-12);
        assertEquals(1.25,flow(odds,s->false).plates(),1e-12);
        assertEquals(2,estimate(1,odds.success()).blanks());
        assertEquals(10,estimate(1,odds.success()).wheels());
    }
    @Test void minimumConfidenceBudgetMatchesPascalTrials(){
        for(double p:new double[]{.25,.5,.8,.9,.999,1}){
            double[] dist=new double[MAX_TARGET+1];
            dist[0]=1;
            int next=1;
            for(int n=1;n<=MAX_BLANKS && next<=MAX_TARGET;n++){
                for(int k=MAX_TARGET;k>0;k--)dist[k]+=p*(dist[k-1]-dist[k]);
                dist[0]*=1-p;
                double reached=1;
                for(int k=1;k<=next && k<=MAX_TARGET;k++){
                    reached-=dist[k-1];
                    if(k==next && reached+1e-12>=CONFIDENCE){
                        var r=estimate(next,p);
                        assertEquals(n,r.blanks());
                        assertEquals(reached,r.probability(),1e-9);
                        assertEquals(reached,chance(next,p,n),1e-9);
                        next++;
                    }
                }
            }
            assertEquals(MAX_TARGET+1,next);
        }
    }
    @Test void respectWeightsAndRejectNonExclusiveOrUnboundedPlans(){
        var first=new Roll(ForgePlan.MECHANISM,1,120);
        var extra=new Roll("minecraft:clock",1,30);
        var roll=odds(List.of(extra,first));
        assertEquals(.8,roll.success());
        assertEquals(.2,roll.share(extra));
        assertEquals(1,odds(List.of(first,first)).success());
        assertNull(estimate(1,.00001));
        assertThrows(IllegalArgumentException.class,()->odds(List.of(extra)));
        assertThrows(IllegalArgumentException.class,()->odds(List.of(new Roll(first.item(),2,5))));
        for(double p:new double[]{0,-1,1.1,Double.NaN,Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class,()->estimate(1,p));
        for(int n:new int[]{-1,0,257})assertThrows(IllegalArgumentException.class,()->estimate(n,.8));
    }
    @Test void twoLotsUseFivePlanksPerBlankWithoutAnyFreeMetal(){
        var pack=new Stock(2,0,0,10,0,6,10,6);
        var results=budget(pack,estimate(1,P),P,2,3);
        var buy=results.routes().get(2);
        assertEquals(10,buy.bill().upgrades());
        assertEquals(2,buy.canStart());
        assertEquals(.96,buy.chance(),1e-10);
        assertEquals(0,buy.bill().shaftsMade());
        assertEquals(0,results.routes().get(0).canStart());
        var craft=results.routes().get(0).bill();
        assertEquals(6,craft.alloy());
        assertEquals(30,craft.wood());
        assertEquals(4,craft.spareShafts());
        assertEquals(20,craft.missWood());
        assertEquals(1,results.routes().get(1).canStart());
        assertEquals(1,budget(pack,estimate(1,P),P,0,3).routes().size());
    }
    @Test void noExtraListingsIfTheBlanksOrShopMaterialsAreMissing(){
        var all=new Stock(1,15,5,9,0,0,5,0);
        var budget=budget(all,estimate(1,P),P,2,3);
        assertEquals(1,budget.platesMissing());
        assertEquals(1,budget.nuggetsMissing());
        assertEquals(1,budget.routes().size());
        assertEquals(1,budget.routes().get(0).canStart());
        assertEquals(5,budget.routes().get(0).bill().upgrades());
        var bare=new Stock(3,0,0,15,10,3,30,2);
        assertEquals(0,budget(bare,estimate(1,P),P,2,3).routes().get(1).canStart());
        assertEquals(2,budget(bare,estimate(1,P),P,2,2).routes().get(1).canStart());
    }
    @Test void armAndCogwheelsShareOnePaymentAndTheExistingReserve(){
        var bag=new Stock(2,0,0,10,0,6,10,6);
        var both=bill(bag,2,2,3);
        assertTrue(both.funded());
        assertEquals(new Payment(7,6,1,0),finish(bag,both,false,5));
        assertEquals(new Payment(6,11,0,5),finish(bag,both,true,5));
        var only=new ForgePlan.Route(Map.of(ForgePlan.MECHANISM,1),0);
        var plan=ForgePlan.plan(List.of(),Map.of(ForgePlan.MECHANISM,2),List.of(only.arm()),List.of(),true,true);
        assertEquals(1,plan.mechanisms());
        assertEquals(1,only.shared().get(ForgePlan.MECHANISM));
    }
    @Test void everyUnitOfShaftAlloyAndPlanksIsAccountedFor(){
        for(int small=0;small<=22;small++)for(int large=0;large<=12;large++)for(int shaft=0;shaft<=18;shaft++){
            var bag=new Stock(3,small,large,20,shaft,4,12,3);
            var budget=budget(bag,estimate(2,P),P,2,3);
            for(var path:budget.routes()){
                Bill b=path.bill();
                assertEquals(small+b.lots()*10+b.smallCraft(),20+b.upgrades()+b.spareSmall());
                assertEquals(20,large+b.largeCraft()+b.upgrades());
                assertEquals(shaft+b.shaftsMade(),b.spareShafts()+b.smallCraft()+b.largeCraft());
                assertEquals(0,b.shaftsMade()%8);
                assertEquals(b.lots()*3+b.shaftsMade()/4,b.alloy());
                assertEquals(b.wood(),b.smallCraft()+2*b.largeCraft()+b.upgrades());
                int possible=0;
                for(int i=1;i<=3;i++)if(bill(bag,i,b.lots(),3).funded())possible=i;
                assertEquals(possible,path.canStart());
            }
        }
    }
}
