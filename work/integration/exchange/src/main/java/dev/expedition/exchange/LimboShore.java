package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.LimboSurvey.Kind.*;
import static dev.expedition.exchange.LimboTide.*;

/** Retreating water exposes just the four cells it occupied. The core is never a survey site. */
final class LimboShore {
    private LimboShore(){}
    static final int OPEN=1200, LIMIT=48, HOLD=4;
    static final String KEY="expedition_exchange:limbo_echoes";
    enum Pair {
        BELL(1,"灯下听铃",MOTH,HART,"潜行举灯","起身，主手留空"),
        SHADOW(2,"鹿后有人",HART,GUEST,"面向鹿角潜行","背对鹿角","转回平视"),
        RETURN(4,"回头照客",GUEST,MOTH,"背对来客","转回平视，举灯");
        final int bit;
        final String title;
        final LimboSurvey.Kind first,second;
        private final String[] hints;
        Pair(int bit,String title,LimboSurvey.Kind first,LimboSurvey.Kind second,String... hints){
            this.bit=bit;this.title=title;this.first=first;this.second=second;this.hints=hints;
        }
        boolean needsLight(){return this!=SHADOW;}
        boolean found(int n){return n>=0 && n<=7 && (n&bit)!=0;}
        boolean accepts(int phase,LimboSurvey.Input p,float yaw){
            if(!p.standing())return false;
            double facing=Math.cos(Math.toRadians(p.yaw()-yaw));
            boolean front=facing>=0.7 && Math.abs(p.pitch())<=40;
            return switch(this){
                case BELL -> phase==0?p.crouch() && p.light():!p.crouch() && p.empty();
                case SHADOW -> phase==0?front && p.crouch():phase==1?facing<=-0.7:front;
                case RETURN -> phase==0?facing<=-0.7:front && p.light();
            };
        }
    }
    static int read(CompoundTag tag){
        if(tag==null)return -1;
        if(!tag.contains(KEY))return 0;
        int n=tag.getInt(KEY);
        return tag.contains(KEY,Tag.TAG_INT) && n>=0 && n<=7?n:-1;
    }
    static boolean collect(CompoundTag tag,Pair pair){
        int old=read(tag);
        if(old<0 || pair.found(old))return false;
        tag.putInt(KEY,old|pair.bit);
        return true;
    }
    // A complete trio within one tide region. The southern site follows the local hunter.
    static Pair pair(Region r,int x,int z){
        int dx=Math.floorDiv(x,32)-Math.floorDiv(r.x(),32);
        int dz=Math.floorDiv(z,32)-Math.floorDiv(r.z(),32);
        if(Math.abs(dx)+Math.abs(dz)!=1)return null;
        if(dz<0)return Pair.BELL;
        if(dx>0)return Pair.SHADOW;
        if(dx<0)return Pair.RETURN;
        return r.kind()==Kind.KNOCK?Pair.BELL:Pair.SHADOW;
    }
    static int opening(Zone z){
        if(z.surge())return -z.ticksToChange();
        return z.ticksToChange()-(PERIOD-HIGH-OPEN);
    }
    static int waitTicks(Zone z){
        if(z.surge())return z.ticksToChange();
        return opening(z)>0?0:z.ticksToChange()+HIGH;
    }
    static Pair available(Zone z,int x,int blockZ){
        return z.distance()==1 && opening(z)>0 ? pair(z.region(),x,blockZ):null;
    }
    static boolean warning(Zone z){return z.distance()==1 && !z.surge() && z.ticksToChange()<=200;}
    record Exit(int dx,int dz){
        int distance(){return Math.abs(dx)+Math.abs(dz);}
        // Minecraft yaw is measured from south towards west. Always use the short turn.
        float fleeingYaw(float origin,int age){
            double start=Math.toRadians(origin);
            double delta=Math.atan2(-dx,dz)-start;
            return origin+(float)Math.toDegrees(Math.atan2(Math.sin(delta),Math.cos(delta)))*Math.min(1,age/10f);
        }
        String hint(){
            return (dx<0?"西":dx>0?"东":dz<0?"北":"南")+"约 "+distance()+" 格";
        }
    }
    /** Horizontal distance to the edge of the cross, never a claim that the path is walkable. */
    static Exit exit(Zone z,int x,int blockZ){
        if(!z.dangerous() && !warning(z))return null;
        if(z.eye()){
            int dx=16-Math.floorMod(x,32),dz=16-Math.floorMod(blockZ,32);
            dx+=dx>0?-17:16;
            dz+=dz>0?-17:16;
            return Math.abs(dx)<=Math.abs(dz)?new Exit(dx,0):new Exit(0,dz);
        }
        Region r=z.region();
        int radius=z.surge() || warning(z)?1:0;
        int halfX=16+32*(radius-Math.abs(Math.floorDiv(blockZ,32)-Math.floorDiv(r.z(),32)));
        int halfZ=16+32*(radius-Math.abs(Math.floorDiv(x,32)-Math.floorDiv(r.x(),32)));
        int dx=r.x()+(x<r.x()?-halfX-1:halfX)-x;
        int dz=r.z()+(blockZ<r.z()?-halfZ-1:halfZ)-blockZ;
        return Math.abs(dx)<=Math.abs(dz)?new Exit(dx,0):new Exit(0,dz);
    }
    enum Result { WAIT, FINISHED, CANCELLED, EXPIRED }
    static final class Watch {
        final Pair pair;
        final LimboSurvey.Input origin;
        private final Region region;
        private int phase,progress,age;
        private Result result=Result.WAIT;
        Watch(Pair pair,Region region,LimboSurvey.Input origin){
            this.pair=pair;this.origin=origin;this.region=region;
        }
        int phase(){return phase;}
        int age(){return age;}
        String hint(){return pair.hints[phase]+" "+progress+"/"+HOLD+" · "+((LIMIT-age+3)/4)+" 秒";}
        Result step(Zone z,LimboSurvey.Input p,boolean book){
            if(result!=Result.WAIT)return result;
            // A start on the last tick still has twelve seconds. Never suppress the next flood.
            double x=p.x()-origin.x(),y=p.y()-origin.y(),dz=p.z()-origin.z();
            if(!book || z.surge() || z.distance()!=1 || !region.equals(z.region())
                    || !(x*x+y*y+dz*dz<=36))return result=Result.CANCELLED;
            age++;
            progress=pair.accepts(phase,p,origin.yaw())?progress+1:0;
            if(progress==HOLD){
                progress=0;
                if(++phase==pair.hints.length)return result=Result.FINISHED;
            }
            if(age==LIMIT)return result=Result.EXPIRED;
            return result;
        }
    }
}
