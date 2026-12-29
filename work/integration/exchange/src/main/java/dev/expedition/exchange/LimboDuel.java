package dev.expedition.exchange;

import static dev.expedition.exchange.LimboEncounter.*;

/** The first three seconds of alternate page tells only. No attacks during a pose check. */
final class LimboDuel {
    enum Response { NONE, WARN, PARRY, BLOCK, DODGE, SEAL, HIT }
    enum Guard { NONE, RAISING, TURN, READY, INTERRUPTED }
    private boolean usedShield;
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
    static boolean recovering(Cue cue){
        return cue!=null && !cue.holding() && cue.round()>=2 && cue.round()<=ROUNDS
            && cue.round()%2==0 && cue.remaining()>0 && cue.remaining()<=TELL-WINDOW;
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
        return blocking && Math.abs(Math.IEEEremainder((double)currentYaw-yaw,360))<=60;
    }
    // Remember an attempt solely to explain a miss. Never bank defence between samples.
    void trackShield(boolean using){
        if(live() && using)usedShield=true;
    }
    Guard guard(float facing,boolean using,boolean blocking){
        if(blocking)return guarded(facing,true)?Guard.READY:Guard.TURN;
        if(using)return Guard.RAISING;
        return usedShield?Guard.INTERRUPTED:Guard.NONE;
    }
    String advice(Guard guard,float facing){
        return switch(guard){
            case READY -> "正面举盾 · 保持至落笔";
            case RAISING -> "正在举盾 · 按住别松手";
            case TURN -> bearing(facing)+" · 举盾对准红眼";
            case INTERRUPTED -> "举盾中断 · 重新按住或移两格";
            case NONE -> bearing(facing)+" · 平视挥手 / 持续举盾 / 移两格";
        };
    }
    static String miss(Guard guard){
        return switch(guard){
            case RAISING -> "举盾太晚";
            case TURN -> "盾未对准红眼";
            case INTERRUPTED -> "举盾中断";
            default -> "落笔命中";
        };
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
            armed=!swinging;parried=false;perfect=false;usedShield=false;
        }
        if(!live() || page!=cue.round())return Response.NONE;
        trackShield(blocking);
        if(++age<WINDOW)return Response.WARN;
        if(parried)return Response.PARRY;
        if(guarded(currentYaw,blocking))return Response.BLOCK;
        double dx=p.x()-anchor.x(),dz=p.z()-anchor.z();
        return p.grounded() && dx*dx+dz*dz>=DODGE_DISTANCE*DODGE_DISTANCE?Response.DODGE:Response.HIT;
    }
}
