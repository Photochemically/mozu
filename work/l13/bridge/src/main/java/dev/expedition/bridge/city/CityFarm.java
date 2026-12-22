package dev.expedition.bridge.city;

import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPressure.Point;

/** Additional sharing across landing pads. Never grants a spawner any exemption. */
final class CityFarm {
    private CityFarm(){}
    record Limits(boolean separateFloors,int perCage,int district,int dimension){
        static Limits defaults(){return new Limits(true,4,12,28);}
        Limits{
            for(int n:new int[]{perCage,district,dimension})
                if(n<0||n>512)throw new IllegalArgumentException("Bad farm limit");
        }
    }
    record Traffic(int origin,int district,int dimension){
        static final Traffic EMPTY=new Traffic(0,0,0);
        Traffic{
            if(origin<0||district<0||origin>dimension||district>dimension)
                throw new IllegalArgumentException("Bad cage traffic");
        }
        Reason limit(Limits cfg,Point cage){
            if(cage!=null&&cfg.perCage>0&&origin>=cfg.perCage)return Reason.CAGE_ORIGIN;
            if(cfg.district>0&&district>=cfg.district)return Reason.CAGE_DISTRICT;
            if(cfg.dimension>0&&dimension>=cfg.dimension)return Reason.CAGE_TOTAL;
            return Reason.PASS;
        }
    }
    static Verdict gate(Mode mode,Verdict base,Source source,Limits cfg,Point cage,Traffic counts){
        if(source!=Source.CAGE||base.reason()!=Reason.PASS)return base;
        var reason=counts.limit(cfg,cage);
        return reason==Reason.PASS?base:new Verdict(base.band(),reason,mode==Mode.ENFORCE,true);
    }
}
