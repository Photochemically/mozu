package dev.expedition.bridge.city;

import java.util.*;

/** Bounded two-block-high, single-level connectivity test at the queried feet.
 * Read-only, no persistent claim, no clock, no player names. */
public final class CityRoom {
    private CityRoom() {}
    public static final int RADIUS=12,MAX_AREA=192,MAX_CEILING=7;
    static final int MIN_AREA=6,MIN_LIGHT=1,PEAK_LIGHT=8;
    public enum Kind { FREE, BED, FURNITURE, WALL, CLOSED_DOOR, WORK, SPAWNER, GAP, NO_ROOF, WET, OBSTRUCTED, UNAVAILABLE }
    public enum State { UNCHECKED, UNKNOWN, OPEN, SMALL, DARK, LIT, LIVING, CONTESTED }
    public enum Reason { OUTSIDE, UNLOADED, RADIUS, AREA, GAP, NO_ROOF, WET, OBSTRUCTION, ORIGIN,
                         TINY, DARK_SPOT, WEAK_LIGHT, NO_BED, NO_WORK, THREAT, SECURED }
    public record Tile(Kind kind,int light,int clearance,boolean spawner) {
        public Tile {
            if(kind==null||light<0||light>15||clearance<0||clearance>MAX_CEILING
                    ||(kind==Kind.FREE||kind==Kind.BED||kind==Kind.FURNITURE)&&clearance<2)
                throw new IllegalArgumentException("Invalid city sample");
        }
        public static Tile edge(Kind kind){return new Tile(kind,0,0,kind==Kind.SPAWNER);}
    }
    // Match only continuous, aligned faces at the foot and head levels.
    // A single post, an L-shaped corner or a crossing of two half-walls
    // cannot stand in for a sealed two-block partition.
    static int axes(boolean full,boolean east,boolean west,boolean north,boolean south){
        return full?3:((east&&west?1:0)|(north&&south?2:0));
    }
    static boolean partition(int lower,int upper){return (lower&upper)!=0;}
    public record Cell(int x,int z) {}
    public interface View {
        Tile read(int x,int z);
        boolean enemyInside(Map<Cell,Integer> ceiling);
    }
    public record Result(State state,Reason reason,int cells,int inspected,int minBlockLight,int maxBlockLight,
                         boolean bed,boolean workstation,boolean spawner,boolean hostile,boolean closed) {
        static final Result NONE=new Result(State.UNCHECKED,Reason.OUTSIDE,0,0,-1,-1,false,false,false,false,false);
    }
    private static final class Walk {
        final Map<Cell,Integer> space=new HashMap<>();
        final ArrayDeque<Cell> queue=new ArrayDeque<>();
        final Set<Cell> seen=new HashSet<>();
        int low=15,high=0,reads;
        boolean bed,work,spawner,enemy,closed;
        void push(int x,int z){var p=new Cell(x,z);if(seen.add(p))queue.addLast(p);}
        Result done(State state,Reason reason) {
            return new Result(state,reason,space.size(),reads,space.isEmpty()?-1:low,space.isEmpty()?-1:high,
                    bed,work,spawner,enemy,closed);
        }
    }
    public static Result scan(int x,int z,View view) {
        var w=new Walk();
        w.push(x,z);
        while(!w.queue.isEmpty()) {
            var p=w.queue.removeFirst();
            int a=p.x,b=p.z;
            if(Math.abs((long)a-x)>RADIUS||Math.abs((long)b-z)>RADIUS)
                return w.done(State.UNKNOWN,Reason.RADIUS);
            Tile t=view.read(a,b);w.reads++;
            w.spawner|=t.spawner||t.kind==Kind.SPAWNER;
            switch(t.kind) {
                case UNAVAILABLE -> {return w.done(State.UNKNOWN,Reason.UNLOADED);}
                case OBSTRUCTED -> {return w.done(State.UNKNOWN,Reason.OBSTRUCTION);}
                case NO_ROOF -> {return w.done(State.OPEN,Reason.NO_ROOF);}
                case GAP -> {return w.done(State.OPEN,Reason.GAP);}
                case WET -> {return w.done(State.OPEN,Reason.WET);}
                case CLOSED_DOOR, WALL, WORK, SPAWNER -> {
                    if(w.reads==1)return w.done(State.UNKNOWN,Reason.ORIGIN);
                    w.work|=t.kind==Kind.WORK;
                    continue;
                }
                case FREE, BED, FURNITURE -> {
                    if(w.reads==1&&t.kind==Kind.FURNITURE)return w.done(State.UNKNOWN,Reason.ORIGIN);
                    w.work|=t.kind==Kind.FURNITURE;
                    if(w.space.size()>=MAX_AREA)return w.done(State.UNKNOWN,Reason.AREA);
                    w.space.put(p,t.clearance);
                    w.bed|=t.kind==Kind.BED;
                    w.low=Math.min(w.low,t.light);w.high=Math.max(w.high,t.light);
                    w.push(a-1,b);w.push(a+1,b);w.push(a,b-1);w.push(a,b+1);
                }
            }
        }
        w.closed=true;
        if(w.space.size()<MIN_AREA)return w.done(State.SMALL,Reason.TINY);
        if(w.low<MIN_LIGHT)return w.done(State.DARK,Reason.DARK_SPOT);
        if(w.high<PEAK_LIGHT)return w.done(State.DARK,Reason.WEAK_LIGHT);
        w.enemy=view.enemyInside(Collections.unmodifiableMap(w.space));
        if(w.spawner||w.enemy)return w.done(State.CONTESTED,Reason.THREAT);
        if(!w.bed||!w.work)return w.done(State.LIT,w.bed?Reason.NO_WORK:Reason.NO_BED);
        return w.done(State.LIVING,Reason.SECURED);
    }
}
