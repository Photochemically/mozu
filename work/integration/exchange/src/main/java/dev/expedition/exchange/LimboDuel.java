package dev.expedition.exchange;

import static dev.expedition.exchange.LimboEncounter.*;

/** The first three seconds of alternate page tells only. No attacks during a pose check. */
final class LimboDuel {
    enum Response { NONE, WARN, PARRY, BLOCK, DODGE, SEAL, HIT }
    static final int WINDOW=12;
    static final double DODGE_DISTANCE=1.25;
    private Pose anchor;
    private int page;
    private float yaw;
    private boolean armed;
    private boolean parried,perfect;
    private int age;
    static boolean attacks(Cue cue){
        return cue!=null && !cue.holding() && cue.round()>=2 && cue.round()<=ROUNDS
            && cue.round()%2==0 && cue.remaining()<=TELL && cue.remaining()>TELL-WINDOW;
    }
    float yaw(){return yaw;}
    int age(){return age;}
    Pose anchor(){return anchor;}
    boolean live(){return anchor!=null && age<WINDOW;}
    /** Latch a fresh main-hand swing, even if haste makes it shorter than one sample. */
    void observeSwing(boolean mainHand,float currentYaw,float pitch,boolean grounded){
        if(!live())return;
        if(!mainHand){armed=true;return;}
        if(!parried && armed && grounded && Math.abs(pitch)<=35 && Math.cos(Math.toRadians(currentYaw-yaw))>=0.7){
            parried=true;
            perfect=page==6 && LimboFinale.accent(age);
        }
        armed=false;
    }
    static float turn(int page,boolean reverse){
        if(page!=4 && page!=6)return 0f;
        float angle=page==4?-65f:65f;
        return reverse?-angle:angle;
    }
    String bearing(float facing){
        double delta=Math.toRadians(yaw-facing);
        if(Math.cos(delta)>=0.7)return "正前";
        return Math.sin(delta)>0?"向右转":"向左转";
    }
    boolean guarded(float currentYaw,boolean blocking){
        return blocking && Math.cos(Math.toRadians(currentYaw-yaw))>=0.5;
    }
    boolean perfect(){return perfect;}
    boolean ready(){return parried;}
    Response step(Cue cue,Pose p,float currentYaw,boolean swinging,boolean blocking){
        return step(cue,p,currentYaw,swinging,blocking,0);
    }
    Response step(Cue cue,Pose p,float currentYaw,boolean swinging,boolean blocking,float offset){
        if(!attacks(cue)){anchor=null;return Response.NONE;}
        if(cue.remaining()==TELL){
            anchor=p;page=cue.round();yaw=currentYaw+offset;age=0;
            armed=!swinging;parried=false;perfect=false;
        }
        if(!live() || page!=cue.round())return Response.NONE;
        if(++age<WINDOW)return Response.WARN;
        if(parried)return Response.PARRY;
        if(guarded(currentYaw,blocking))return Response.BLOCK;
        double dx=p.x()-anchor.x(),dz=p.z()-anchor.z();
        return p.grounded() && dx*dx+dz*dz>=DODGE_DISTANCE*DODGE_DISTANCE?Response.DODGE:Response.HIT;
    }
}
