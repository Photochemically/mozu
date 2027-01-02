package dev.expedition.exchange;

import net.minecraft.core.BlockPos;
import static dev.expedition.exchange.LimboEncounter.*;

/** Sampled every five ticks. Arrival never counts as a deliberate answer or a request to leave. */
final class EchoWalk {
    static final int HOLD=8;
    private int crossed,held;
    private boolean released;
    int crossed(){return crossed;}
    int held(){return held;}
    boolean walk(boolean middle,boolean end,boolean grounded,boolean crouching){
        if(grounded && middle && crossed==0)crossed=1;
        if(grounded && end && crossed==1)crossed=2;
        return hold(crossed==2 && grounded && end,crouching);
    }
    boolean hold(boolean ready,boolean crouching){
        if(!ready){released=false;held=0;}
        else if(!crouching){released=true;held=0;}
        else if(released && held<HOLD && ++held==HOLD){released=false;return true;}
        return false;
    }
    static boolean near(BlockPos centre,double x,double y,double z,int radius){
        double dx=x-centre.getX()-.5,dz=z-centre.getZ()-.5;
        return dx*dx+dz*dz<=radius*radius && Math.abs(y-centre.getY())<=2;
    }
    // A declined invitation stays quiet until the player leaves this patch or puts the relic away.
    static final class Invitation {
        private BlockPos passed;
        void expire(BlockPos start){passed=start.immutable();}
        boolean allowed(double x,double y,double z){
            if(passed!=null && near(passed,x,y,z,7))return false;
            passed=null;
            return true;
        }
    }
    static final class Rehearsal {
        private Pose last;
        private int page,frames;
        Rule rule(){return switch(page){case 0 -> Rule.WATCH;case 1 -> Rule.HIDE;default -> Rule.STILL;};}
        int page(){return page;}
        int frames(){return frames;}
        boolean step(Pose p){
            if(page>=3)return false;
            if(!rule().accepts(p) || rule()==Rule.STILL && last!=null
                    && !last.close(p,.16)){frames=0;last=null;return false;}
            if(last==null)last=p;
            if(++frames<4)return false;
            last=null;frames=0;
            return ++page==3;
        }
    }
}
