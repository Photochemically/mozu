package dev.expedition.exchange;

/** Two feeder arms into a common line followed by two loads. IE visits each source
 * against the remaining room in every sink, including both supply connectors. */
final class TrunkPlan {
    record Result(int ticks,long paidA,long paidB,long takenA,long takenB,long missedA,long missedB,
                  long buffered,long refused,long loss,int parallel,int contested,int heldA,int heldB,
                  double peak,boolean overloaded){
        long supplied(){return paidA+paidB;}
        long delivered(){return takenA+takenB;}
    }
    private static final int[] LEG={4,12,4,12};
    private final int capacity;
    private final int[] queued=new int[2], stored=new int[4], held=new int[2];
    private final long[] input=new long[2], drawn=new long[2];
    private final double[][] delivery=new double[2][4];
    private final double[] onTrunk=new double[2], request=new double[4];
    private long refused,loss;
    private double traffic;
    private int feeders;

    private TrunkPlan(GridPath trunk){
        capacity=trunk.connector();
        for(int i=0;i<2;i++){
            double unit=trunk.lossRatio()/trunk.span();
            onTrunk[i]=Math.max(0,1-LEG[i]*unit-Math.min(trunk.span(),trunk.length())*unit);
            for(int j=0;j<4;j++){
                delivery[i][j]=i==j?1:Math.max(0,1-LEG[i]*unit-(j<2?0:trunk.loss())-LEG[j]*unit);
            }
        }
    }
    private void feed(int i,int amount){
        int accepted=Math.min(amount,capacity-queued[i]);
        refused+=amount-accepted;
        input[i]+=accepted;
        queued[i]+=accepted;
    }
    private void draw(int i,int demand){
        int actual=Math.min(stored[i+2],demand);
        stored[i+2]-=actual;
        drawn[i]+=actual;
    }
    private boolean send(int i){
        int available=queued[i];
        if(available==0)return false;
        double needed=0;
        for(int j=0;j<4;j++){
            double ratio=delivery[i][j];
            request[j]=ratio<=0?0:Math.min(available,(capacity-stored[j])/ratio);
            needed+=request[j];
        }
        if(needed==0){held[i]++;return false;}
        double scale=Math.min(1,available/needed);
        int paid=Math.min(available,(int)Math.ceil(needed));
        queued[i]-=paid;
        loss+=paid;
        double through=0;
        for(int j=0;j<4;j++){
            double raw=request[j]*scale;
            int received=Math.min(capacity-stored[j],(int)(raw*delivery[i][j]+.01));
            stored[j]+=received;
            loss-=received;
            if(j>=2)through+=raw*onTrunk[i];
        }
        if(through>0){traffic+=through;feeders++;}
        return true;
    }
    static Result run(GridPath trunk,int sourceA,int sourceB,int loadA,int loadB,boolean reverse){
        if(trunk.span()<12 || trunk.connector()>trunk.wire() || sourceA<0 || sourceB<0 || loadA<0 || loadB<0)
            throw new IllegalArgumentException("unsupported arms");
        var s=new TrunkPlan(trunk);
        int ticks=0,parallel=0,contested=0;
        double peak=0;
        while(ticks<BranchPlan.TICKS){
            ticks++;
            s.draw(0,loadA);
            s.draw(1,loadB);
            s.feed(0,sourceA);
            s.feed(1,sourceB);
            s.traffic=0;
            s.feeders=0;
            boolean first=s.send(reverse?1:0);
            boolean second=s.send(reverse?0:1);
            if(first && second)parallel++;
            if(s.feeders>1)contested++;
            peak=Math.max(peak,s.traffic);
            // Native overload is checked after transfers. Never extrapolate through a burned wire.
            if(peak>trunk.wire())break;
        }
        long buffered=(long)s.queued[0]+s.queued[1];
        for(int amount:s.stored)buffered+=amount;
        return new Result(ticks,s.input[0],s.input[1],s.drawn[0],s.drawn[1],(long)ticks*loadA-s.drawn[0],
            (long)ticks*loadB-s.drawn[1],buffered,s.refused,s.loss,parallel,contested,s.held[0],s.held[1],
            peak,peak>trunk.wire());
    }
}
