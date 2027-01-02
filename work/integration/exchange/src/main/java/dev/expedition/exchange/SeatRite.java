package dev.expedition.exchange;

import static dev.expedition.exchange.Vacancy.Seat;

/** A single stationary scene at 4 Hz. The player never has to step toward the void. */
final class SeatRite {
    enum Move {
        LIFT("站直仰望，直到车灯熄灭"), LOWER("站直低头，看脚边的票"),
        BOW("蹲下低头，等钟停"), RISE("松开潜行，站直平视"),
        READ("蹲着平视，读那行小字"), FOLD("保持潜行，再低头合上书"),
        ROOT("盯住紫颂根，站直别动"), BACK("背对紫颂根，蹲下听回声");
        final String line;
        Move(String line){this.line=line;}
        boolean accepts(double dot,float pitch,boolean crouch,boolean root){
            if(!Double.isFinite(dot) || !Float.isFinite(pitch) || Math.abs(pitch)>90)return false;
            if(this==ROOT)return root && !crouch;
            if(this==BACK)return dot<=-.7 && crouch;
            if(dot<.6)return false;
            return switch(this){
                case LIFT -> !crouch && pitch<=-32;
                case LOWER -> !crouch && pitch>=35;
                case BOW,FOLD -> crouch && pitch>=35;
                case RISE -> !crouch && Math.abs(pitch)<=23;
                case READ -> crouch && Math.abs(pitch)<=23;
                default -> false;
            };
        }
    }
    enum Result { WAIT, TURN, FOUND, EXPIRED }
    private final Move first,last;
    private final int required;
    private int age,held;
    private boolean turned;
    private Result state=Result.WAIT;
    SeatRite(Seat seat,int marks){
        required=seat!=null && marks>0 && (marks<=7 || marks==15) && seat.witness.found(marks)?2:4;
        if(seat==null){first=Move.ROOT;last=Move.BACK;}
        else switch(seat){
            case PLATFORM -> {first=Move.LIFT;last=Move.LOWER;}
            case BELL -> {first=Move.BOW;last=Move.RISE;}
            default -> {first=Move.READ;last=Move.FOLD;}
        }
    }
    int held(){return held;}
    boolean turned(){return turned;}
    Move move(){return turned?last:first;}
    String hint(){return move().line+" · "+held+"/"+required;}
    Result advance(double dot,float pitch,boolean crouch,boolean root){
        if(state==Result.FOUND || state==Result.EXPIRED)return state;
        if(++age>60)return state=Result.EXPIRED;
        held=move().accepts(dot,pitch,crouch,root)?held+1:0;
        if(held<required)return state=Result.WAIT;
        held=0;
        if(turned)return state=Result.FOUND;
        turned=true;
        return state=Result.TURN;
    }
    /** Facing away for the final eight ticks. No help against the first or ordinary melee attack. */
    static final class Turn {
        private int held;
        void tick(boolean red,boolean equipped,boolean planted,double dot){
            held=red && equipped && planted && Double.isFinite(dot) && dot<=-.7?Math.min(8,held+1):0;
        }
        boolean answers(boolean red,boolean eligible,boolean hit){return red && eligible && hit && held==8;}
    }
    static double aim(float yaw,double dx,double dz){
        double length=Math.hypot(dx,dz);
        if(length<.01)return 0;
        double angle=Math.toRadians(yaw);
        return (dz*Math.cos(angle)-dx*Math.sin(angle))/length;
    }
}
