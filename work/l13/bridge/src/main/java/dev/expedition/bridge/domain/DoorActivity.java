package dev.expedition.bridge.domain;

/** Three proximity bands. Different return thresholds prevent flicker at the edge of a band. */
public final class DoorActivity {
    private DoorActivity(){}
    public static int next(int stage,boolean open,double distanceSquared) {
        if(open)return Math.min(3,stage+1);
        double enter=switch(stage) {case 0 -> 10; case 1 -> 6; default -> 3;};
        double leave=switch(stage) {case 1 -> 11; case 2 -> 7; default -> 4;};
        if(stage<3 && distanceSquared<=enter*enter)return stage+1;
        if(stage>0 && distanceSquared>leave*leave)return stage-1;
        return stage;
    }
}
