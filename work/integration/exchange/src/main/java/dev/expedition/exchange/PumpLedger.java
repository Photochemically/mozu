package dev.expedition.exchange;

/** A pump can forward liquid between two adjacent handlers without filling its internal tank. */
final class PumpLedger {
    long worldCost,pressureCost,serviceCost,world,forwarded,taken,fromTank,entered,extracted;
    int shortPower,refused,partial,mismatch,paidIdle,flowTicks,fullStops,peakPause,pause;
    private boolean moved,charged,started;
    void energy(int kind,int requested,int actual){
        if(actual<0 || actual>requested){mismatch++;return;}
        if(actual<requested)shortPower++;
        if(kind==0)worldCost+=actual;
        else if(kind==1)pressureCost+=actual;
        else serviceCost+=actual;
        if(actual>0)charged=true;
    }
    void transfer(boolean bypass,int offered,int accepted){
        if(accepted<0 || accepted>offered){mismatch++;return;}
        if(offered==0)return;
        if(accepted==0)refused++;
        else if(accepted<offered)partial++;
        if(bypass)forwarded+=accepted;
        else fromTank+=accepted;
        if(accepted>0)moved=true;
    }
    void intake(int requested,int drained){
        if(requested!=drained || drained<0)mismatch++;
        if(drained>0)taken+=drained;
    }
    void tick(){
        if(!moved && charged)paidIdle++;
        if(moved){
            flowTicks++;
            started=true;
            pause=0;
        }else if(started){
            if(pause==0)fullStops++;
            peakPause=Math.max(peakPause,++pause);
        }
        charged=moved=false;
    }
    long spent(){return worldCost+pressureCost+serviceCost;}
    long sent(){return fromTank+forwarded;}
    long residual(int before,int after){return before+world+entered-extracted-fromTank-after;}
    boolean balanced(int before,int after){
        return mismatch==0 && residual(before,after)==0 && forwarded==taken;
    }
}
