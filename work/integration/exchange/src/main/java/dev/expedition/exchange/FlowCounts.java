package dev.expedition.exchange;

import java.util.LinkedHashMap;
import java.util.Map;

/** Counter state belongs to one observer and one device, including partially blocked ticks. */
final class FlowCounts {
    int parallelTicks,peak,jobs,accelerated,starvedTicks,itemTicks,tankTicks;
    int noOutlet,refused,partial,invalid,peakBlock,pipeRecoveries;
    long advanced,offered,accepted,bottled,removed;
    int outletMismatch;
    long pulled,injected;
    int pulls,emptyPulls,partialPulls,invalidPorts;
    private long portDelta,beforePipe;
    private boolean sending;
    // Count only executed ArrayFluidHandler calls. A downstream fill may synchronously pull again.
    void port(boolean drain,int request,int receipt,int before,int after){
        long moved=drain?(long)before-after:(long)after-before;
        if(request<=0 || moved<0 || moved>request || moved!=receipt){
            invalidPorts++;
            return;
        }
        if(drain){
            if(moved==0)emptyPulls++;
            else{
                pulled+=moved;
                pulls++;
                if(moved<request)partialPulls++;
            }
        }else injected+=moved;
        if(start>=0)portDelta+=(long)after-before;
    }
    void beginPipe(){
        beforePipe=portDelta;
        sending=true;
    }
    private int start=-1,afterBottles=-1,receipt;
    int recycled,input,discrepancies,changedInput;
    final Map<String,Long> recovered=new LinkedHashMap<>();
    long wireTaken,wireReceived,wireOffered;
    int unknown,wireShort;
    private int current,block;
    int noYieldTicks,mainSent,slagSent,itemRejected;
    private boolean low,item,tank,attempted,impossible;
    void noYield(){impossible=true;}
    void dispatch(boolean slag,int amount){
        if(amount<=0)itemRejected++;
        else if(slag)slagSent+=amount;
        else mainSent+=amount;
    }
    void advance(int progress){
        if(progress<=0)return;
        current++;
        jobs++;
        advanced+=progress;
        if(progress>1)accelerated++;
    }
    void lowEnergy(){low=true;}
    void itemFull(){item=true;}
    void tankFull(){tank=true;}
    void openOutlet(int amount){
        if(start!=-1)outletMismatch++;
        start=amount;
        portDelta=beforePipe=0;
        sending=false;
        attempted=false;
        afterBottles=-1;
        receipt=0;
    }
    void outlet(int amount,int received,int available){
        afterBottles=available;
        if(amount==0 && received==0)return;
        attempted=true;
        if(amount<=0 || received<0 || received>amount){invalid++;return;}
        receipt=received;
        offered+=amount;
        accepted+=received;
        if(received==0)refused++;
        else if(received<amount)partial++;
        if(received==0)blocked();
        else if(block>0){block=0;pipeRecoveries++;}
    }
    private void blocked(){peakBlock=Math.max(peakBlock,++block);}
    void afterOutlet(int remaining){
        // The container port runs first. A nonempty remainder without a fill call means no handler.
        if(!attempted && remaining>0){noOutlet++;blocked();}
        if(!attempted && remaining<=0)block=0;
        if(start>=0){
            long left=afterBottles<0?remaining-portDelta:afterBottles-(sending?beforePipe:portDelta);
            long end=remaining-portDelta;
            if(left<=start)bottled+=start-left;
            if(end<=left)removed+=left-end;
            if(left>start || left-end!=receipt)outletMismatch++;
        }
        start=-1;
        attempted=false;
    }
    long otherFluid(int before,long production,int now){
        return before+production-now-bottled-removed-pulled+injected;
    }
    void closeTick(){
        if(current>1)parallelTicks++;
        peak=Math.max(peak,current);
        if(low)starvedTicks++;
        if(item)itemTicks++;
        if(tank)tankTicks++;
        if(impossible)noYieldTicks++;
        current=0;low=item=tank=impossible=false;
    }
    void wire(boolean sink,int order,int measured){
        if(order<0 || measured<0 || measured>order){unknown++;return;}
        if(sink){
            wireOffered+=order;
            wireReceived+=measured;
        }else{
            wireTaken+=measured;
            if(order!=measured)wireShort++;
        }
    }
    boolean reliable(){return unknown==0 && wireShort==0 && wireTaken>=wireOffered;}
    long loss(){return wireTaken-wireOffered;}
    long rejected(){return wireOffered-wireReceived;}
    void recover(String key,int amount){
        if(amount<=0)return;
        if(recovered.size()>=12 && !recovered.containsKey(key))key="其他";
        recovered.merge(key,(long)amount,Long::sum);
    }
}
