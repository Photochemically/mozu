package dev.expedition.bridge.client;

import dev.expedition.bridge.domain.NaturalEntryPlan.Type;

/** Client game time, never wall time. The sheet has sixteen columns, three states and a sprite strip. */
final class RiftMotion {
    private double changed=Double.NaN;
    private double from;
    private boolean open;

    double aperture(boolean target,double now){
        if(Double.isNaN(changed)||now<changed){
            open=target;
            changed=now;
            from=open?1:0;
        }
        double t=Math.min(1,(now-changed)/8);
        double value=from+((open?1:0)-from)*t*t*(3-2*t);
        if(open!=target){
            from=value;
            changed=now;
            open=target;
        }
        return value;
    }
    static int frame(double time,boolean failed,double distanceSquared){
        if(failed || distanceSquared>32*32)return 0;
        return ((int)Math.floor(time/3))&15;
    }
    static int count(boolean failed,int detail,double distanceSquared,boolean active){
        if(failed||detail==0||distanceSquared>20*20)return 0;
        int count=active?10:5;
        if(detail==1)count/=2;
        if(distanceSquared>12*12)count/=2;
        return count;
    }
    record Mote(float x,float y,float z,float size){}
    static Mote mote(Type door,int i,double time,double fill){
        double t=time/(door==Type.CHERRY?68:44)+i*0.61803399;
        t-=Math.floor(t);
        double phase=(t+i*.27)*Math.PI*2;
        double x=.5+(i%2==0?-1:1)*(.50+.105*Math.sin(phase));
        double y=.02+t*1.96;
        double size=.092*Math.sin(Math.PI*t);
        switch(door){
            case CHERRY -> { y=2-y; x+=.11*Math.cos(phase*2); }
            case OAK -> { y=.96+.77*Math.cos(phase); x+=.1*Math.cos(phase*2); }
            case DARK_OAK -> size*=.7+.3*Math.sin(phase*3);
            case WARPED,ECHO -> { x+=.06*Math.sin(phase*2); size*=1.25; }
            case CRIMSON,EMBER -> { y=2*t*t; size*=.84; }
            case GOLD -> x=.5+.54*Math.cos(phase);
            case UNSTABLE -> { x+=.1*Math.rint(Math.cos(phase*4)); size*=Math.max(0,Math.sin(phase*2)); }
        }
        // Negative means no build in progress. Actual progress pulls the orbit inwards.
        if(fill>=0){
            double scale=1-.83*Math.min(1,fill);
            x=.5+(x-.5)*scale;
            y=1+(y-1)*scale;
        }
        return new Mote((float)x,(float)y,(float)(.23+.044*Math.sin(phase)),(float)size);
    }
}
