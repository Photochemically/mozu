package dev.expedition.bridge.domain;

/** Same-floor approach retains the original range. Only an open short sightline can bridge levels. */
public enum GarrisonWake {
    WAIT, NEAR, VISIBLE, HIT;

    public static GarrisonWake probe(double squaredDistance,double deltaY){
        if(!(squaredDistance>=0 && squaredDistance<=28*28))return WAIT;
        double rise=Math.abs(deltaY);
        if(rise<=1.25)return NEAR;
        return rise<=10 && squaredDistance<=16*16?VISIBLE:WAIT;
    }

    public boolean allows(boolean samePocket,boolean visible){
        return samePocket && (this==NEAR || this==VISIBLE && visible);
    }
}
