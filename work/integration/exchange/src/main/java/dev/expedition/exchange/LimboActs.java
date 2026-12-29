package dev.expedition.exchange;

import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboDuel.Response;

/** Per seat. No progression check is needed to keep using parry, shield or dodge. */
final class LimboActs {
    enum Act {
        FIRST("初校"), FOLD("折页"), SEAL("终审");
        final String title;
        Act(String title){this.title=title;}
    }
    static Act phase(int page){
        if(page<1 || page>ROUNDS)throw new IllegalArgumentException("invalid page");
        return page<=2?Act.FIRST:page<=4?Act.FOLD:Act.SEAL;
    }
    static final int READ=3,HOLD_SEAL=6;
    final boolean stars;
    private boolean unlocked,sealed;
    private int reading,holding;
    LimboActs(int flags){
        unlocked=LimboArchive.bound(flags);
        int rare=LimboArchive.RARE;
        stars=LimboArchive.valid(flags) && (flags&rare)==rare;
    }
    boolean unlocked(){return unlocked;}
    boolean sealed(){return sealed;}
    float mirror(float trueYaw,boolean reverse){return trueYaw-2*LimboDuel.turn(4,reverse);}
    String prompt(int page,boolean reverse){
        return switch(page){
            case 3 -> "折页 · 下页红眼在"+(reverse?"右":"左")+"。"+(unlocked?"已装订，不必追镜影。":"可先潜行平视另一侧镜影一秒解印，再防红眼。");
            case 5 -> unlocked?"终审 · 第六页可原地潜行守印两秒，守住后起身准备作答。":"终审 · 下页红眼在"+(reverse?"左":"右")+"，仍可反击、举盾或闪避。";
            default -> "";
        };
    }
    String meter(int page){
        if(page==4)return unlocked?"已解印 · ":reading>0?"读影 "+reading+"/"+READ+" · ":"";
        if(page==6 && unlocked)return sealed?"已守印 · ":"潜行守印 "+holding+"/"+HOLD_SEAL+" · ";
        return "";
    }
    // Sample only the tell, never the answer. Banks no charge across attacks or sessions.
    Response sample(Cue cue,Pose pose,float facing,boolean reverse,LimboDuel edge,Response original){
        if(!LimboDuel.attacks(cue) || edge.anchor()==null || original==Response.NONE)return original;
        boolean crouched=pose.grounded() && pose.sneaking();
        if(cue.round()==4 && !unlocked){
            double delta=Math.toRadians(facing-mirror(edge.yaw(),reverse));
            boolean looking=crouched && Math.abs(pose.pitch())<=30 && Math.cos(delta)>=Math.cos(Math.toRadians(25));
            reading=looking?reading+1:0;
            if(reading>=READ)unlocked=true;
        }
        if(cue.round()==6 && unlocked){
            if(!sealed){
                holding=crouched && pose.close(edge.anchor(),0.25)?holding+1:0;
                if(holding>=HOLD_SEAL)sealed=true;
            }
            if(sealed && original==Response.HIT)return Response.SEAL;
        }
        return original;
    }
}
