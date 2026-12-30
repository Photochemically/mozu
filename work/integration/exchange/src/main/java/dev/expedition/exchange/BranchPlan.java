package dev.expedition.exchange;

/** One source, two independent radial lines, three finite receiving buffers. All values in FE. */
final class BranchPlan {
    static final int TICKS=1200;
    record Result(long supplied,long queued,long returned,long first,long second,long missedA,long missedB,
                  long bufferedA,long bufferedB,long loss,long refused,long unavailable,int shortTicks,int recovery){
        long stored(){return queued+returned+bufferedA+bufferedB;}
        long delivered(){return first+second;}
    }
    private static final class Arm {
        final int capacity,demand;
        final double efficiency;
        long delivered,missed;
        int stored;
        double request;
        Arm(int capacity,int demand,double loss){
            this.capacity=capacity;
            this.demand=demand;
            efficiency=1-loss;
        }
        boolean draw(boolean connected){
            if(!connected)return true;
            int amount=Math.min(demand,stored);
            stored-=amount;
            delivered+=amount;
            missed+=demand-amount;
            return amount==demand;
        }
        double ask(int input){
            return request=efficiency<=0?0:Math.min(input,(capacity-stored)/efficiency);
        }
        int accept(double scale){
            int amount=Math.min(capacity-stored,(int)(request*scale*efficiency+.01));
            stored+=amount;
            return amount;
        }
    }
    static Result run(GridPath a,GridPath b,int supply,int demandA,int demandB,int stopTicks){
        return run(a,b,supply,demandA,demandB,stopTicks,null);
    }
    static Result run(GridPath a,GridPath b,int supply,int demandA,int demandB,int stopTicks,FlowPlan factory){
        if(factory!=null && (factory.ticks!=0 || factory.load!=0))throw new IllegalArgumentException("fresh factory only");
        if(a.capacity()!=b.capacity() || supply<0 || demandA<0 || demandB<0 ||
            stopTicks<0 || stopTicks>TICKS/2)throw new IllegalArgumentException("grid");
        int capacity=a.capacity();
        var home=new Arm(capacity,0,0);
        var first=new Arm(capacity,demandA,a.loss());
        var second=new Arm(capacity,demandB,b.loss());
        long supplied=0,loss=0,refused=0,unavailable=0;
        int shortTicks=0,recovery=-1,queued=0;
        for(int t=0;t<TICKS;t++){
            // Loads run before the wire handler. Stopping the second load leaves its connector attached.
            boolean running=t<TICKS/4 || t>=TICKS/4+stopTicks;
            boolean metA=first.draw(true),metB=second.draw(running);
            if(!metA || !metB)shortTicks++;
            if(stopTicks>0 && demandB>0 && t>=TICKS/4+stopTicks && recovery<0 && metB)
                recovery=t-TICKS/4-stopTicks;
            int offeredByPlant=supply;
            if(factory!=null){
                factory.run(1,false);
                offeredByPlant=Math.min(supply,factory.surplus());
                unavailable+=supply-offeredByPlant;
            }
            int accepted=Math.min(offeredByPlant,capacity-queued);
            if(factory!=null)factory.exportToGrid(accepted);
            supplied+=accepted;
            refused+=offeredByPlant-accepted;
            int offered=queued+accepted;
            double needed=home.ask(offered)+first.ask(offered)+second.ask(offered);
            double scale=needed==0?0:Math.min(1,offered/needed);
            int taken=needed>offered?offered:(int)Math.ceil(needed);
            int received=home.accept(scale)+first.accept(scale)+second.accept(scale);
            queued=offered-taken;
            loss+=taken-received;
        }
        return new Result(supplied,queued,home.stored,first.delivered,second.delivered,first.missed,second.missed,
                first.stored,second.stored,loss,refused,unavailable,shortTicks,recovery);
    }
}
