package dev.expedition.exchange;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Horizontal coordinates are relative to the centre of the seven-by-seven court. */
final class LightFight {
    enum Step { RISE, TELL, RUSH, OPEN, TURN }
    record Point(double x,double z){
        double d2(){return x*x+z*z;}
        boolean close(Point p,double half){
            return Math.abs(x-p.x)<=half && Math.abs(z-p.z)<=half;
        }
    }
    static final int CAP=4, LIMIT=20*180;
    static final double WIDTH=.88, LAMP=.77;
    static final Point ZERO=new Point(0,0);
    record Sweep(boolean alongX,int side,int row,boolean cross,Point refuge){
        Point at(double progress){
            double along=side*(2.7-5.4*progress);
            return alongX?new Point(along,row):new Point(row,along);
        }
        boolean danger(Point p){
            if(refuge.close(p,LAMP))return false;
            double along=alongX?p.x:p.z,across=alongX?p.z:p.x;
            return Math.abs(across-row)<=WIDTH && Math.abs(along)<=3.5 ||
                cross && Math.abs(along)<=WIDTH && Math.abs(across)<=3.5;
        }
    }
    private final Set<UUID> party=new LinkedHashSet<>(),hit=new LinkedHashSet<>(),joined=new LinkedHashSet<>();
    private Step step=Step.RISE;
    private Point from=ZERO;
    private Sweep sweep;
    private int age,round,ticks;
    private boolean second;
    boolean join(UUID id){return (step==Step.RISE || round==1 && step==Step.TELL) && joined.size()<CAP && joined.add(id) && party.add(id);}
    boolean leave(UUID id){return party.remove(id);}
    boolean member(UUID id){return party.contains(id);}
    List<UUID> members(){return List.copyOf(party);}
    boolean empty(){return party.isEmpty();}
    boolean expired(){return ticks>=LIMIT;}
    boolean second(){return second;}
    Step step(){return step;}
    Sweep sweep(){return sweep;}
    int age(){return age;}
    int span(){
        return switch(step){
            case RISE -> 55;
            case TELL -> second?32:44;
            case RUSH -> 10;
            case OPEN -> second?25:34;
            case TURN -> 38;
        };
    }
    int pose(){return step.ordinal()+(second?Step.values().length:0);}
    boolean vulnerable(UUID id){return member(id) && (step==Step.TELL || step==Step.OPEN);}
    float damageFloor(float desired,float maxHealth){
        return second?desired:Math.max(desired,maxHealth*.5f);
    }
    boolean hit(UUID id,Point p){
        if(step!=Step.RUSH || !member(id) || hit.contains(id) || !sweep.danger(p))return false;
        double progress=age/9.0;
        double a=sweep.alongX?p.x:p.z,b=sweep.alongX?p.z:p.x;
        boolean front=Math.abs(b-sweep.row)<=WIDTH && Math.abs(a-sweep.side*(2.7-progress*5.4))<=.88;
        // The second shadow runs perpendicular to the first, never twice on one player.
        if(front || sweep.cross && Math.abs(a)<=WIDTH && Math.abs(b+sweep.side*(2.7-progress*5.4))<=.88)
            return hit.add(id);
        return false;
    }
    Point position(){
        if(step==Step.RISE)return ZERO;
        if(step==Step.OPEN)return sweep.at(1);
        if(step==Step.RUSH)return sweep.at(age/9.0);
        var to=step==Step.TURN?ZERO:sweep.at(0);
        double t=Math.min(1,age/12.0);
        return new Point(from.x+(to.x-from.x)*t,from.z+(to.z-from.z)*t);
    }
    UUID focus(){return members().get(round%party.size());}
    private void begin(Point aim){
        boolean alongX=round%2==0;
        int side=round%4<2?-1:1;
        int row=(int)Math.round(Math.max(-2,Math.min(2,alongX?aim.z:aim.x)));
        boolean cross=second && (round%3!=2);
        int safe=second?(round%4==0 || round%4==3?2:-2):0;
        var refuge=alongX?new Point(safe,row):new Point(row,safe);
        sweep=new Sweep(alongX,side,row,cross,refuge);
        round++;
        hit.clear();
        step=Step.TELL;
    }
    void advance(boolean half,Point aim){
        ticks++;
        Point here=position();
        if(half && !second){
            second=true;step=Step.TURN;from=here;age=0;
            return;
        }
        if(++age<span())return;
        from=here;age=0;
        switch(step){
            case RISE,OPEN,TURN -> begin(aim);
            case TELL -> step=Step.RUSH;
            case RUSH -> step=Step.OPEN;
        }
    }
}
