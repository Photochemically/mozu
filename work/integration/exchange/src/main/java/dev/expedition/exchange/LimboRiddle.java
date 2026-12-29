package dev.expedition.exchange;

import static dev.expedition.exchange.LimboArchive.*;
import static dev.expedition.exchange.LimboSurvey.Input;

/** One private performance at a fixed location. A selected rare performance can finish after last admission. */
final class LimboRiddle {
    enum Result { PLAYING, COMPLETE, EXPIRED, LEFT }
    static final int LIMIT=96, DWELL=4, BEAT=5;
    static final String[] LANE={"左","中","右"};
    private static final int[][] ORDERS={{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}};
    final Stop stop;
    final Input origin;
    private final int[] order;
    private int age,step,held,beat;
    private Result result=Result.PLAYING;
    LimboRiddle(Stop stop,Input origin,long seed,long now){
        if(!stop.here(block(origin.x()),block(origin.z())) || !origin.standing())
            throw new IllegalArgumentException("not at an open site");
        this.stop=stop;this.origin=origin;
        long h=seed+31L*stop.point().x()+17L*stop.point().z()+stop.site().bit+Math.floorDiv(now,LimboTide.PERIOD);
        order=ORDERS[Math.floorMod(h,ORDERS.length)];
    }
    static int block(double n){return (int)Math.floor(n);}
    int age(){return age;}
    int remaining(){return Math.max(0,(LIMIT-age+3)/4);}
    int progress(){return step;}
    int held(){return held;}
    int rounds(){return stop.site()==Site.TRAIN?2:3;}
    private int calls(){
        return switch(stop.site()){case BELFRY->3;case TRAIN->2;default->0;};
    }
    boolean listening(){return beat<calls()*BEAT;}
    boolean chime(){return listening() && beat%BEAT==0;}
    int target(){return order[step%3];}
    boolean kneel(){return stop.site()==Site.BORROWER && target()==1;}
    int lit(){
        if(listening()){
            int call=beat/BEAT;
            return order[stop.site()==Site.TRAIN?(step+call+1)%3:call];
        }
        return switch(stop.site()){
            case PLATFORM,STACKS -> target();
            case BORROWER -> 2-target();
            default -> -1;
        };
    }
    double angle(int lane){return Math.toRadians(origin.yaw()+(lane-1)*42);}
    double x(int lane){return origin.x()-5.5*Math.sin(angle(lane));}
    double z(int lane){return origin.z()+5.5*Math.cos(angle(lane));}
    boolean deer(int lane){return (lane==lit())==(step%2==0);}
    String volumes(){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<3;i++)b.append(deer(i)?"鹿 ":"蛾 ");
        return b+"· 找孤本";
    }
    String direction(Input in){
        if(Math.abs(in.pitch())>30)return "平视";
        double dx=x(1)-in.x(),dz=z(1)-in.z();
        double delta=Math.atan2(-dx,dz)-Math.toRadians(in.yaw());
        return Math.sin(delta)>0?"向右找中间":"向左找中间";
    }
    int facing(Input in){
        if(Math.abs(in.pitch())>30)return -1;
        double closest=Math.cos(Math.toRadians(16));
        int chosen=-1;
        double yaw=Math.toRadians(in.yaw());
        for(int i=0;i<3;i++){
            double dx=x(i)-in.x(),dz=z(i)-in.z();
            double dot=(dz*Math.cos(yaw)-dx*Math.sin(yaw))/Math.hypot(dx,dz);
            if(dot>closest){closest=dot;chosen=i;}
        }
        return chosen;
    }
    private boolean present(Input s){
        double dx=s.x()-origin.x(),dy=s.y()-origin.y(),dz=s.z()-origin.z();
        return dx*dx+dy*dy+dz*dz<=4 && stop.point().contains(block(s.x()),block(s.z()));
    }
    Result sample(Input in){
        if(result!=Result.PLAYING)return result;
        if(!present(in))return result=Result.LEFT;
        age++;
        if(listening()){beat++;return checkTime();}
        boolean aimed=in.standing() && facing(in)==target() && (!kneel() || in.crouch());
        held=aimed?held+1:0;
        if(held>=DWELL){
            held=0;
            if(++step==rounds())return result=Result.COMPLETE;
            if(stop.site()==Site.TRAIN)beat=0;
        }
        return checkTime();
    }
    private Result checkTime(){
        if(age>=LIMIT)result=Result.EXPIRED;
        return result;
    }
    String cue(){
        if(listening())return (stop.site()==Site.TRAIN?"车灯 ":"钟声 ")+(beat/BEAT+1)+" · "+LANE[lit()];
        return switch(stop.site()){
            case PLATFORM -> "跟灯 · "+LANE[lit()];
            case BELFRY -> "按钟声顺序回望";
            case STACKS -> volumes();
            case TRAIN -> "灯未经过哪一处？";
            case BORROWER -> kneel()?"影在中央 · 潜行看中间":"影在"+LANE[lit()]+" · 看对侧";
        };
    }
}
