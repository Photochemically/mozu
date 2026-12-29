package dev.expedition.exchange;

import static dev.expedition.exchange.PlantCost.*;

/**
 * Discrete, one slot per process, no speedup. At each boundary the generator sees
 * the previous tick's stock. The refinery gets first call on power, then crops, then loads.
 * Battery starts with exactly the startup allowance. No outside power after tick zero.
 */
final class PowerCycle {
    static final int TANK=24000,ACCUMULATOR=100000;
    record Line(Crop oil,Crop alcohol,Step refining,int burnTime,int power){
        Line{
            if(power<=0 || burnTime<1 || burnTime>10000)throw new IllegalArgumentException("generator rate");
        }
        int dose(){return 10000/burnTime;}
        long startCost(){
            int runs=(dose()+15)/16;
            return oil.supply(8*runs).energy()+alcohol.supply(8*runs).energy()+refining.draw(runs);
        }
        // Steady state only, not including integer start/end residues, network losses or timeouts.
        long exportLimit(){
            double rate=Math.min(ceiling(),dose()/10.0);
            double generated=rate*10*power/dose();
            double internal=rate*(oil.step().draw(1)/(2.0*oil.volume())+
                alcohol.step().draw(1)/(2.0*alcohol.volume())+refining.draw(1)/16.0);
            return (long)Math.floor(generated-internal);
        }
        double ceiling(){
            double oilRate=(double)oil.volume()/oil.step().ticks();
            double sugarRate=(double)alcohol.volume()/alcohol.step().ticks();
            return Math.min(16.0/refining.ticks(),2*Math.min(oilRate,sugarRate));
        }
    }
    // consumeTick is decremented BEFORE testing for a debit. Old saves can contain negatives.
    static boolean allowed(int amount,int clock,int burn){
        return amount>0 && clock>Integer.MIN_VALUE && clock<=10 && burn>=1 && burn<=10000
            && (clock>1 || amount>=10000/burn);
    }
    record Stock(int oil,int alcohol,int diesel,int clock){
        Stock{
            if(oil<0 || oil>16000 || alcohol<0 || alcohol>16000 || diesel<0 || diesel>TANK || clock<0 || clock>10)
                throw new IllegalArgumentException("tank stock");
        }
    }
    static final Stock EMPTY=new Stock(0,0,0,0);
    final Line line;
    final boolean buffer;
    final long reserve;
    int oil,alcohol,diesel,clock,oilProgress,sugarProgress,refineProgress;
    int primingTicks;
    int oilBatches,sugarBatches,batches,firstSupply,engineTicks,paused,elapsed,starved,full,shortage;
    long stored,work,delivered,spill,burned,unmet;
    PowerCycle(Line line,boolean buffer,int initial,Stock stock){
        this(line,buffer,initial,stock,false);
    }
    PowerCycle(Line line,boolean buffer,int initial,Stock stock,boolean protect){
        reserve=protect?Math.min(ACCUMULATOR,line.startCost()):0;
        if(protect && !buffer)throw new IllegalArgumentException("reserve requires a buffer");
        if(initial<0 || initial>ACCUMULATOR)throw new IllegalArgumentException("initial FE");
        this.line=line;
        this.buffer=buffer;
        stored=initial;
        oil=stock.oil;alcohol=stock.alcohol;diesel=stock.diesel;clock=stock.clock;
    }
    Stock stock(){return new Stock(oil,alcohol,diesel,clock);}
    private static int cost(Step s){return s.nominal()/s.ticks();}
    private boolean pay(int price){
        if(price==0 || stored<price)return false;
        stored-=price;
        work+=price;
        return true;
    }
    int feedItems(boolean first){
        return first ? oilBatches+(oilProgress==0?0:1) : sugarBatches+(sugarProgress==0?0:1);
    }
    void run(int ticks,int load,boolean stop){
        if(ticks<0 || ticks>6000-elapsed || load<0 || load>100000)throw new IllegalArgumentException("window");
        for(int i=0;i<ticks;i++){
            elapsed++;
            if(stop){paused++;continue;}
            // Build one dose before letting upstream slots or export consume the starting reserve.
            boolean priming=firstSupply==0 && !allowed(diesel,clock,line.burnTime);
            if(priming)primingTicks++;
            int need=priming?((line.dose()-diesel+15)/16)*8:16000;
            int oilFE=oil<need && oil+line.oil.volume()<=16000?cost(line.oil.step()):0;
            int sugarFE=alcohol<need && alcohol+line.alcohol.volume()<=16000?cost(line.alcohol.step()):0;
            int refineFE=oil>=8 && alcohol>=8 && diesel+16<=TANK?cost(line.refining):0;
            int demand=priming?0:load;
            long initial=stored;
            long requested=(long)oilFE+sugarFE+refineFE;
            long wants=requested+demand;
            boolean available=allowed(diesel,clock,line.burnTime);
            // With a capacitor wait for a full pulse of headroom unless the load needs it now.
            long room=buffer?ACCUMULATOR-stored:wants;
            if(!available)starved++;
            if(diesel+16>TANK)full++;
            if(available && room>0 && (!buffer || room>=line.power || stored<wants)){
                long accepted=Math.min(room,line.power);
                if(firstSupply==0)firstSupply=elapsed;
                engineTicks++;
                if(--clock<=0){
                    clock=10;
                    diesel-=line.dose();
                    burned+=line.dose();
                }
                stored+=accepted;
                spill+=line.power-accepted;
            }
            long before=work;
            if(pay(refineFE) && ++refineProgress==line.refining.ticks()){
                refineProgress=0;
                oil-=8;alcohol-=8;
                diesel+=16;
                batches++;
            }
            if(pay(oilFE) && ++oilProgress==line.oil.step().ticks()){
                oilProgress=0;oil+=line.oil.volume();oilBatches++;
            }
            if(pay(sugarFE) && ++sugarProgress==line.alcohol.step().ticks()){
                sugarProgress=0;alcohol+=line.alcohol.volume();sugarBatches++;
            }
            if(work-before<requested)shortage++;
            long out=Math.min(demand,Math.max(0,stored-reserve));
            delivered+=out;
            unmet+=demand-out;
            stored-=out;
            if(!buffer && stored>initial){spill+=stored-initial;stored=initial;}
        }
    }
}
