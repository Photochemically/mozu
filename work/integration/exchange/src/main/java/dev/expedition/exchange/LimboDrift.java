package dev.expedition.exchange;

import static dev.expedition.exchange.LimboTide.*;

/** One rotating diagonal per tide. The four survey arms, corners and core keep their identities. */
final class LimboDrift {
    static final int SETTLE=HIGH+600, FADE=PERIOD-300, WARN=200;
    enum Phase {
        FORMING("凝聚"), OPEN("追猎"), SILT("余潮"), QUIET("休止");
        final String label;
        Phase(String label){this.label=label;}
    }
    record Eye(Region region,long tide,int x,int z,Phase phase,int left){
        boolean contains(int bx,int bz){
            return Math.floorDiv(bx,32)==Math.floorDiv(x,32) && Math.floorDiv(bz,32)==Math.floorDiv(z,32);
        }
        boolean warns(){return phase==Phase.FORMING && left<=WARN;}
        String location(){return "X "+x+" Z "+z;}
        int seconds(){return (left+19)/20;}
    }
    static Eye eye(long seed,Region r,long now){
        long cycle=Math.floorDiv(now,PERIOD);
        int tick=Math.floorMod(now,PERIOD);
        int base=Math.floorMod(seed>>>20,4)+Math.floorDiv(r.x(),160)-Math.floorDiv(r.z(),160);
        int slot=Math.floorMod(base+Math.floorMod(cycle,4),4);
        Phase phase=tick<HIGH?Phase.FORMING:tick<SETTLE?Phase.OPEN:tick<FADE?Phase.SILT:Phase.QUIET;
        int end=switch(phase){case FORMING->HIGH;case OPEN->SETTLE;case SILT->FADE;case QUIET->PERIOD;};
        return new Eye(r,cycle,r.x()+(slot==0 || slot==3?-32:32),r.z()+(slot<2?-32:32),phase,end-tick);
    }
    /** A newly armed hunt must have time for its full warning and response. */
    static boolean canStart(Zone zone,long now){
        return zone.dangerous() && (!zone.eye() || Math.floorMod(now,PERIOD)<=SETTLE-5*(Hunt.WARNING+Hunt.REPLY));
    }
    static Zone at(long seed,int x,int z,long now){
        var base=zone(seed,x,z,now);
        if(base.distance()!=2)return base;
        var eye=eye(seed,base.region(),now);
        if(eye.phase()!=Phase.OPEN || !eye.contains(x,z))return base;
        // ticksToChange remains the global tide clock used by shoreline observations.
        return new Zone(base.region(),2,false,base.ticksToChange(),true);
    }
    /** On the warning boundary, do not direct the player into a currently flooded arm. */
    static LimboShore.Exit exit(Eye e,int x,int z){
        if(!e.contains(x,z))return null;
        int dx=e.x()+(e.x()<e.region().x()?-17:16)-x;
        int dz=e.z()+(e.z()<e.region().z()?-17:16)-z;
        return Math.abs(dx)<=Math.abs(dz)?new LimboShore.Exit(dx,0):new LimboShore.Exit(0,dz);
    }
    enum Result { ACTIVE, FINISHED, INTERRUPTED, TIMEOUT }
    static final class Gathering {
        static final int NEED=12,LIMIT=40;
        final Eye site;
        private final LimboSurvey.Input start;
        private Result state=Result.ACTIVE;
        private int samples,age;
        Gathering(Eye e,LimboSurvey.Input origin){
            if(e.phase()!=Phase.SILT || !e.contains(floor(origin.x()),floor(origin.z())) || !origin.standing())
                throw new IllegalArgumentException("invalid gathering site");
            site=e;start=origin;
        }
        int progress(){return samples;}
        int seconds(){return (LIMIT-age+3)/4;}
        Result sample(long now,LimboSurvey.Input p){
            if(state!=Result.ACTIVE)return state;
            double dx=p.x()-start.x(),dy=p.y()-start.y(),dz=p.z()-start.z();
            // Last-tick starts can finish in the quiet gap, never through the next tide.
            if(Math.floorDiv(now,PERIOD)!=site.tide() || Math.floorMod(now,PERIOD)<SETTLE
                || !site.contains(floor(p.x()),floor(p.z())) || !(dx*dx+dy*dy+dz*dz<=4))
                return state=Result.INTERRUPTED;
            samples=p.standing() && p.crouch() && p.empty()?samples+1:0;
            if(samples>=NEED)return state=Result.FINISHED;
            if(++age>=LIMIT)return state=Result.TIMEOUT;
            return state;
        }
        private static int floor(double d){return (int)Math.floor(d);}
    }
    private LimboDrift(){}
}
