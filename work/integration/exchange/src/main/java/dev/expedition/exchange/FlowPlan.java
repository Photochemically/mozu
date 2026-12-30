package dev.expedition.exchange;

import static dev.expedition.exchange.PlantCost.*;

/** A cold start with independent pipes, both refinery input tanks, three output buffers and a generator. */
final class FlowPlan {
    static final int DURATION=3600,INITIAL=16000,BATTERY=100000,TANK=24000;
    final PowerCycle.Line line;
    final GridPath path;
    final int load,pipe;
    final Bank oil,alcohol;
    int ticks,first,refineryTicks,batches,engineTicks,clock,blocked,waiting,starved,shortage,limited;
    int diesel,fuel,peak,unpowered;
    final long initial;
    long stored,draw,spill,delivered,lost,unmet,burned;
    private boolean lack;
    private final long startup,perPair;

    static final class Bank {
        final Crop crop;
        final int[] progress;
        int out,in,items,stuck,peak;
        long pumped;
        Bank(Crop crop,int lanes){
            this.crop=crop;
            progress=new int[lanes];
        }
        int pending(){
            int count=0;
            for(int t:progress)if(t>0)count++;
            return count;
        }
        long work(){
            long spent=crop.step().draw(items);
            for(int t:progress)spent+=(long)t*price(crop.step());
            return spent;
        }
        void move(int rate){
            int shift=Math.min(out,Math.min(TANK-in,rate));
            pumped+=shift;
            out-=shift;
            in+=shift;
        }
    }
    FlowPlan(PowerCycle.Line line,int lanes,int pipe,GridPath path,int load){
        if(lanes<1 || lanes>8 || pipe<1 || pipe>1000 || load<0 || load>100000)
            throw new IllegalArgumentException("flow limits");
        this.line=line;
        this.pipe=pipe;
        this.path=path;
        this.load=load;
        oil=new Bank(line.oil(),lanes);
        alcohol=new Bank(line.alcohol(),lanes);
        startup=line.startCost();
        // A quote must include the cost of a second crop batch for low-yield inputs.
        initial=Math.min(BATTERY,Math.max(INITIAL,startup));
        stored=initial;
        // Hold half an upstream cycle in reserve for each extra pair, on top of the cold start.
        perPair=(line.oil().step().draw(1)+line.alcohol().step().draw(1)+1)/2;
    }
    private static int price(Step step){return step.nominal()/step.ticks();}
    private boolean pay(Step step){
        int fe=price(step);
        if(stored<fe){lack=true;return false;}
        stored-=fe;
        draw+=fe;
        return true;
    }
    private int feed(Bank bank,int lanes,int need){
        int running=0;
        for(int i=0;i<bank.progress.length;i++){
            if(bank.progress[i]==0 && (i>=lanes || bank.in+bank.out>=need))continue;
            if(bank.out+bank.crop.volume()>TANK){bank.stuck++;break;}
            if(!pay(bank.crop.step()))break;
            running++;
            if(++bank.progress[i]==bank.crop.step().ticks()){
                bank.progress[i]=0;
                bank.items++;
                bank.out+=bank.crop.volume();
            }
        }
        bank.peak=Math.max(bank.peak,running);
        return running;
    }
    private void generate(){
        if(!PowerCycle.allowed(fuel,clock,line.burnTime())){
            starved++;
            return;
        }
        long room=BATTERY-stored;
        if(room<line.power() && stored>=Math.min(BATTERY-1,load+startup))return;
        if(room<=0)return;
        if(first==0)first=ticks;
        engineTicks++;
        if(--clock<=0){
            clock=10;
            burned+=line.dose();
            fuel-=line.dose();
        }
        long accepted=Math.min(line.power(),room);
        stored+=accepted;
        spill+=line.power()-accepted;
    }
    void run(int duration,boolean closed){
        if(duration<0 || duration>DURATION-ticks)throw new IllegalArgumentException("duration");
        for(int t=0;t<duration;t++){
            ticks++;
            lack=false;
            // Only the diesel outlet is shut. Let production continue while there is room.
            if(!closed){
                int moved=Math.min(diesel,Math.min(pipe,TANK-fuel));
                if(diesel>0 && moved==0)blocked++;
                diesel-=moved;
                fuel+=moved;
            }else if(diesel>0)blocked++;
            oil.move(pipe);alcohol.move(pipe);
            generate();
            if(oil.in>=8 && alcohol.in>=8){
                if(diesel+16>TANK)waiting++;
                else if(pay(line.refining()) && ++refineryTicks==line.refining().ticks()){
                    oil.in-=8;alcohol.in-=8;diesel+=16;
                    refineryTicks=0;
                    batches++;
                }
            }
            // One pair starts cold. Open more slots only above the reserve. Work in progress may finish.
            int lanes=first==0?1:1+(int)Math.min(oil.progress.length-1,Math.max(0,stored-startup)/perPair);
            int need=first==0?8*((Math.max(0,line.dose()-diesel-fuel)+15)/16):2*TANK;
            int jobs=feed(oil,lanes,need)+feed(alcohol,lanes,need);
            peak=Math.max(peak,jobs);
            if(lack)unpowered++;
            if(first!=0){
                int available=(int)Math.max(0,stored-startup);
                var export=path.send(available,load);
                stored-=export.taken();
                lost+=export.lost();
                delivered+=export.received();
                unmet+=load-export.received();
                if(export.received()<load){
                    shortage++;
                    if(available>=path.capacity() || path.loss()>=1)limited++;
                }
            }
        }
    }
    // Split-line planning runs with zero single-line demand. The receiving network
    // debits only accepted energy and tracks losses, buffer changes and deliveries itself.
    long gridInput;
    int surplus(){return first==0?0:(int)Math.max(0,stored-startup);}
    void exportToGrid(int accepted){
        if(load!=0 || accepted<0 || accepted>surplus())throw new IllegalArgumentException("grid input");
        stored-=accepted;
        gridInput+=accepted;
    }
    static FlowPlan window(PowerCycle.Line line,int lanes,int pipe,GridPath path,int load,int closedSeconds){
        if(closedSeconds<0 || closedSeconds>120)throw new IllegalArgumentException("valve interval");
        var r=new FlowPlan(line,lanes,pipe,path,load);
        r.run(600,false);
        r.run(20*closedSeconds,true);
        r.run(DURATION-r.ticks,false);
        return r;
    }
}
