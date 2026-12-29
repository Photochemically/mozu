package dev.expedition.exchange;

/** Whole runs from cold, empty machines. Keep unprocessed fluid in the originating tank. */
final class PlantCost {
    private PlantCost(){}
    record Step(int nominal,int ticks){
        Step{if(nominal<ticks || ticks<=0)throw new IllegalArgumentException("unsupported power");}
        long draw(int runs){return LineCost.draw(runs,nominal,ticks);}
    }
    record Crop(int volume,Step step){
        Crop{if(volume<=0 || volume>24000)throw new IllegalArgumentException("fluid dose");}
        Feed supply(int need){
            int n=Math.toIntExact(LineCost.ceil(need,volume));
            return new Feed(n,n*volume-need,step.draw(n));
        }
    }
    record Feed(int items,int extra,long energy){}
    record Fuel(Feed oil,Feed alcohol,int cycles,int made,int dose,int ticks,int left,
                long refining,long cost,long gross){
        long balance(){return gross-cost;}
    }
    // IE consumes one integer dose every ten loaded ticks. Do not burn the surplus in this order.
    static Fuel fuel(int buckets,Crop oil,Crop alcohol,Step refining,int burnTime,int output){
        if(buckets<1 || buckets>64 || burnTime<1 || burnTime>10000 || output<=0)
            throw new IllegalArgumentException("generator rate");
        int target=buckets*1000;
        int cycles=(target+15)/16;
        var a=oil.supply(8*cycles);
        var b=alcohol.supply(8*cycles);
        int dose=10000/burnTime, consumed=target/dose*dose, ticks=consumed/dose*10;
        long fee=refining.draw(cycles);
        return new Fuel(a,b,cycles,cycles*16,dose,ticks,cycles*16-consumed,fee,
            fee+a.energy+b.energy,(long)ticks*output);
    }
    record Refill(int cycles,Feed oil,Feed sugar,int extra,long fee){}
    // Price a withdrawal, not a cleanup. Excess stock stays in the same three tanks.
    static Refill refill(PowerCycle.Line line,int buckets,int oil,int alcohol,int diesel){
        var stock=new PowerCycle.Stock(oil,alcohol,diesel,0);
        if(buckets<1 || buckets>64)throw new IllegalArgumentException("order");
        int target=buckets*1000;
        int runs=(Math.max(0,target-stock.diesel())+15)/16;
        var a=topUp(line.oil(),runs*8-stock.oil());
        var b=topUp(line.alcohol(),runs*8-stock.alcohol());
        return new Refill(runs,a,b,stock.diesel()+runs*16-target,a.energy+b.energy+line.refining().draw(runs));
    }
    private static Feed topUp(Crop crop,int need){
        return need<=0?new Feed(0,-need,0):crop.supply(need);
    }
    record Steel(int coal,LineCost.Oven oil,long cooking,long heat,long excess,long press,long pressing){}
    static Steel steel(int plates,int cokeTime,int oil,int burn,int smelting,Step press){
        if(plates<1 || plates>1024 || cokeTime<1 || smelting<1)throw new IllegalArgumentException("steel order");
        long heat=(long)plates*smelting;
        int coal=Math.toIntExact(LineCost.ceil(heat,burn));
        return new Steel(coal,LineCost.oven(LineCost.TANK,0,0,coal,oil),(long)cokeTime*coal,heat,
            (long)burn*coal-heat,press.draw(plates),(long)plates*press.ticks);
    }
    record Mix(int blocks,int singles,LineCost.Oven oil,long excess,long cooking){
        int coal(){return 9*blocks+singles;}
    }
    // Compare whole fuel batches, ordered by coal used, excess heat, then cold oven time.
    static Mix compressed(Steel loose,int looseBurn,int blockBurn,int looseTime,int blockTime,int oil,int blockOil){
        if(looseBurn<=0 || blockBurn<=0 || looseTime<=0 || blockTime<=0 || loose.coal>16384)
            throw new IllegalArgumentException("oven rate");
        Mix best=new Mix(0,loose.coal,loose.oil,loose.excess,loose.cooking);
        for(int n=1;n<=best.coal()/9;n++){
            long heat=(long)n*blockBurn;
            int rest=Math.toIntExact(LineCost.ceil(Math.max(0,loose.heat-heat),looseBurn));
            var option=new Mix(n,rest,LineCost.oven(LineCost.TANK,n,blockOil,rest,oil),
                heat+(long)rest*looseBurn-loose.heat,(long)n*blockTime+(long)rest*looseTime);
            if(option.coal()<best.coal() || option.coal()==best.coal() && (option.excess<best.excess ||
                    option.excess==best.excess && option.cooking<best.cooking))best=option;
        }
        return best;
    }
    record Electric(long power,long serial,long best,long sets,long minimum){}
    static Electric electric(int plates,Step crush,Step furnace,Step press,int life){
        if(plates<1 || plates>1024 || life<1)throw new IllegalArgumentException("electrodes");
        var arc=LineCost.arc(plates,1,furnace.nominal,furnace.ticks);
        return new Electric(crush.draw(plates)+arc.power()+press.draw(plates),arc.serial(),arc.parallel(),
                arc.sets(arc.serial(),life),arc.sets(arc.parallel(),life));
    }
    record Load(long energy,int concurrent,long balance){}
    static Load mine(int minutes,int rate,int output){
        if(minutes<1 || minutes>60 || rate<=0 || output<=0)throw new IllegalArgumentException("excavator rate");
        return new Load(1200L*minutes*rate,output/rate,(long)output-rate);
    }
}
