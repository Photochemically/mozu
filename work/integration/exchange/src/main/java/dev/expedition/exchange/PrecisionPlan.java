package dev.expedition.exchange;

import java.util.*;

/** Fresh blanks only. A completed sequence makes exactly one draw, not one per deployer. */
final class PrecisionPlan {
    private PrecisionPlan(){}
    static final int MAX_TARGET=256, MAX_BLANKS=2048;
    static final double CONFIDENCE=0.90;
    static final int LOOPS=5, TOOLS=3;
    record Roll(String item,int count,double weight){
        Roll{
            if(item.isBlank() || count<=0 || count>64 || !(weight>0) || !Double.isFinite(weight))
                throw new IllegalArgumentException("Invalid assembly result");
        }
    }
    record Odds(double success,double total,List<Roll> pool){
        double share(Roll row){return row.weight()/total;}
    }
    static Odds odds(List<Roll> rows){
        if(rows.isEmpty() || rows.size()>64)throw new IllegalArgumentException("Unsupported assembly pool");
        double total=0,good=0;
        for(var row:rows){
            total+=row.weight();
            if(row.item().equals(ForgePlan.MECHANISM)){
                if(row.count()!=1)throw new IllegalArgumentException("Multi-result target");
                good+=row.weight();
            }
        }
        if(!Double.isFinite(total) || good<=0)throw new IllegalArgumentException("No single mechanism outcome");
        return new Odds(good/total,total,List.copyOf(rows));
    }

    // Expected long-run external feed per target if these two direct returns are actually recirculated.
    // Never subtract this statistical saving from a finite order's starting stock.
    record Flow(double attempts,double plates,double small){}
    static Flow flow(Odds odds,java.util.function.Predicate<String> acceptsPlate){
        double plates=0,small=0;
        for(var row:odds.pool()){
            double pieces=odds.share(row)*row.count();
            if(row.item().equals(WheelOrder.SMALL))small+=pieces;
            else if(!row.item().equals(ForgePlan.MECHANISM) && acceptsPlate.test(row.item()))plates+=pieces;
        }
        return new Flow(1/odds.success(),Math.max(0,1-plates)/odds.success(),
            Math.max(0,LOOPS-small)/odds.success());
    }
    record Run(int goal,int blanks,double probability,double expected){
        int wheels(){return blanks*LOOPS;}
        int deployments(){return wheels()*TOOLS;}
    }
    // Sum P(the kth good draw occurs at draw n). Log terms avoid underflow for small weights.
    static Run estimate(int goal,double p){
        if(goal<1 || goal>MAX_TARGET || !(p>0 && p<=1))throw new IllegalArgumentException("Invalid assembly goal");
        var hit=accumulate(goal,p,MAX_BLANKS,true);
        return hit.probability()+1e-12>=CONFIDENCE?hit:null;
    }
    static double chance(int goal,double p,int blanks){
        if(goal<1 || goal>MAX_TARGET || !(p>0 && p<=1) || blanks<0 || blanks>MAX_BLANKS)
            throw new IllegalArgumentException("Invalid assembly capacity");
        if(blanks<goal)return 0;
        return accumulate(goal,p,blanks,false).probability();
    }
    private static Run accumulate(int goal,double p,int limit,boolean firstHit){
        if(p==1)return new Run(goal,firstHit?goal:limit,1,goal);
        double term=goal*Math.log(p),failure=Math.log1p(-p),sum=0;
        for(int n=goal;n<=limit;n++){
            sum+=Math.exp(term);
            if((firstHit && sum+1e-12>=CONFIDENCE) || n==limit)
                return new Run(goal,n,Math.min(1,sum),goal/p);
            term+=Math.log((double)n/(n-goal+1))+failure;
        }
        throw new IllegalArgumentException("No draws");
    }

    record Stock(int plates,int small,int large,int nuggets,int shafts,int alloy,int wood,int emeralds){
        Stock{
            for(int n:new int[]{plates,small,large,nuggets,shafts,alloy,wood,emeralds})
                if(n<0 || n>36*64)throw new IllegalArgumentException("Invalid main inventory");
        }
    }
    record Bill(int lots,int emeralds,int alloy,int wood,int shaftsMade,int spareShafts,int spareSmall,
                int upgrades,int smallCraft,int largeCraft,int missAlloy,int missWood,int missEmeralds){
        boolean funded(){return missAlloy+missWood+missEmeralds==0;}
    }
    record Route(Bill bill,int canStart,double chance){}
    record Budget(int platesMissing,int nuggetsMissing,List<Route> routes){}

    static Bill bill(Stock s,int blanks,int lots,int price){
        if(blanks<0 || blanks>MAX_BLANKS || lots<0 || lots>WheelOrder.LOT.uses() ||
            price<WheelOrder.FLOOR || price>64)throw new IllegalArgumentException("Invalid wheel lot");
        int small=s.small()+lots*WheelOrder.LOT.result().count(),need=blanks*LOOPS;
        int makeSmall=Math.max(0,need-small),missingLarge=Math.max(0,need-s.large());
        int extra=Math.max(0,small-need);
        int upgrade=Math.min(extra,missingLarge);
        int makeLarge=missingLarge-upgrade;
        int shafts=makeSmall+makeLarge;
        int made=((Math.max(0,shafts-s.shafts())+7)/8)*8;
        int alloy=made/4+lots*WheelOrder.LOT.input().count();
        int wood=makeSmall+2*makeLarge+upgrade;
        int cost=lots*price;
        return new Bill(lots,cost,alloy,wood,made,s.shafts()+made-shafts,extra-upgrade,upgrade,
            makeSmall,makeLarge,Math.max(0,alloy-s.alloy()),Math.max(0,wood-s.wood()),Math.max(0,cost-s.emeralds()));
    }
    record Payment(int alloy,int emeralds,int missAlloy,int missEmeralds){}
    static Payment finish(Stock stock,Bill wheels,boolean commission,int fee){
        int alloy=wheels.alloy()+(commission?0:1);
        int emeralds=wheels.emeralds()+(commission?fee:0);
        return new Payment(alloy,emeralds,Math.max(0,alloy-stock.alloy()),Math.max(0,emeralds-stock.emeralds()));
    }
    static Budget budget(Stock s,Run run,double p,int limit,int price){
        if(limit<0 || limit>WheelOrder.LOT.uses())throw new IllegalArgumentException("Invalid stock limit");
        var rows=new ArrayList<Route>();
        for(int lots=0;lots<=limit;lots++){
            var plan=bill(s,run.blanks(),lots,price);
            int lo=0,hi=Math.min(run.blanks(),Math.min(s.plates(),s.nuggets()/LOOPS));
            while(lo<hi){
                int mid=(lo+hi+1)/2;
                if(bill(s,mid,lots,price).funded())lo=mid;
                else hi=mid-1;
            }
            rows.add(new Route(plan,lo,chance(run.goal(),p,lo)));
            if(plan.smallCraft()==0 && plan.largeCraft()==0)break;
        }
        return new Budget(Math.max(0,run.blanks()-s.plates()),Math.max(0,run.wheels()-s.nuggets()),List.copyOf(rows));
    }
}
