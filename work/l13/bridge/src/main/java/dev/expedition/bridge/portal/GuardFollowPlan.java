package dev.expedition.bridge.portal;

import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Decisions use server game time, never the number of calls made by GoalSelector. */
final class GuardFollowPlan {
    record Ally(UUID id, Vec3 pos) {}
    record Aim(Ally first, Ally second, Ally third) {
        Aim(Ally first,Ally second) { this(first,second,null); }
        boolean shared() { return second!=null; }
        Set<UUID> group() {
            return third==null?Set.of(first.id(),second.id()):Set.of(first.id(),second.id(),third.id());
        }
        Vec3 destination() {
            if(second==null)return first.pos();
            var a=first.pos();
            var b=second.pos();
            if(third==null)return a.lerp(b,0.5);
            return center(a,b,third.pos());
        }

        // Smallest enclosing circle in the allies' plane. For a flat or obtuse triangle
        // the longest side is a diameter. Acute triangles need the circumcenter.
        private static Vec3 center(Vec3 a,Vec3 b,Vec3 c) {
            var u=b.subtract(a);
            var v=c.subtract(a);
            if(u.dot(v)<=0)return b.lerp(c,0.5);
            if(b.subtract(c).dot(u)<=0)return a.lerp(c,0.5);
            if(c.subtract(b).dot(v)<=0)return a.lerp(b,0.5);
            var normal=u.cross(v);
            if(normal.lengthSqr()==0)return a.lerp(b,0.5);
            var offset=v.cross(normal).scale(u.lengthSqr()).add(normal.cross(u).scale(v.lengthSqr()));
            return a.add(offset.scale(0.5/normal.lengthSqr()));
        }
        boolean reached(Vec3 pos) {
            return shared()?covered(pos,first.pos()) && covered(pos,second.pos())
                    && (third==null || covered(pos,third.pos()))
                    :pos.distanceToSqr(first.pos())<=GuardFollowGoal.STOP_DISTANCE_SQUARED;
        }
        boolean sameTargets(Aim other) {
            return other!=null && first.id().equals(other.first.id())
                    && Objects.equals(id(second),id(other.second)) && Objects.equals(id(third),id(other.third));
        }
        private static UUID id(Ally ally) { return ally==null?null:ally.id(); }
    }

    private static final double RANGE_SQ=MechanicState.GUARD_RADIUS_SQUARED;
    private static final int FAST_REPATH=4;
    private final Map<UUID,Long> failedUntil=new HashMap<>(2);
    private final Map<Set<UUID>,Long> groupRetry=new HashMap<>();
    private long nextScan, nextPath, fastPath;
    private Vec3 lastDestination, progressOrigin;
    private long lastProgress;
    private UUID preferred;

    private static boolean covered(Vec3 a,Vec3 b) { return a.distanceToSqr(b)<=RANGE_SQ; }
    boolean scanDue(long now) { return now>=nextScan; }

    /** Only currently loaded allies with existing paid links. Never search nearby mobs. */
    Aim choose(Vec3 origin,List<Ally> allies,boolean running,long now) {
        nextScan=now+GuardFollowGoal.SCAN_INTERVAL;
        failedUntil.values().removeIf(expiry->expiry<=now);
        groupRetry.values().removeIf(expiry->expiry<=now);
        if(allies.isEmpty())return null;
        if(allies.size()==1) {
            var only=allies.get(0);
            if(failedUntil.containsKey(only.id()) && now<nextPath)return null;
            return single(origin,only,running);
        }
        int safe=0;
        for(var ally:allies)if(covered(origin,ally.pos()))safe++;
        if(safe==allies.size())return null;
        if(allies.size()==3 && failedUntil.isEmpty()) {
            var triple=new Aim(allies.get(0),allies.get(1),allies.get(2));
            if(viable(triple))return triple;
        }
        // Keep two safe allies rather than swapping one for another. A failed group
        // backs off independently so a wall doesn't prevent trying a different pair.
        if(safe>=2)return null;
        Aim best=null;
        double nearest=Double.POSITIVE_INFINITY;
        Ally solo=null;
        for(int i=0;i<allies.size();i++) {
            var a=allies.get(i);
            if(failedUntil.containsKey(a.id()))continue;
            if(solo==null || preferSecond(solo,a,origin.distanceToSqr(solo.pos()),origin.distanceToSqr(a.pos())))solo=a;
            for(int j=i+1;j<allies.size();j++) {
                var b=allies.get(j);
                if(failedUntil.containsKey(b.id()))continue;
                var pair=new Aim(a,b);
                if(!viable(pair))continue;
                double distance=origin.distanceToSqr(pair.destination());
                if(distance<nearest) { best=pair; nearest=distance; }
            }
        }
        return best!=null?best:solo==null?null:single(origin,solo,running);
    }

    private boolean viable(Aim group) {
        return !groupRetry.containsKey(group.group()) && group.reached(group.destination());
    }

    private Aim single(Vec3 origin,Ally a,boolean running) {
        double d=origin.distanceToSqr(a.pos());
        boolean continuing=running && a.id().equals(preferred);
        preferred=a.id();
        return (continuing?GuardFollowGoal.withinFollowBand(d):GuardFollowGoal.engage(d))?new Aim(a,null):null;
    }

    private boolean preferSecond(Ally a,Ally b,double da,double db) {
        if((da<=RANGE_SQ)!=(db<=RANGE_SQ))return db<=RANGE_SQ;
        if(a.id().equals(preferred) && da<=GuardFollowGoal.KEEP_DISTANCE_SQUARED)return false;
        if(b.id().equals(preferred) && db<=GuardFollowGoal.KEEP_DISTANCE_SQUARED)return true;
        return db<da;
    }

    void failed(Aim aim,long now) {
        if(aim.shared())groupRetry.put(aim.group(),now+GuardFollowGoal.UNREACHABLE_RETRY);
        else failedUntil.put(aim.first().id(),now+GuardFollowGoal.UNREACHABLE_RETRY);
        nextScan=now;
    }

    boolean pathDue(Vec3 destination,long now) {
        return lastDestination==null || now>=nextPath
                || (now>=fastPath && lastDestination.distanceToSqr(destination)>GuardFollowGoal.PATH_RETRIGGER_SQUARED);
    }
    void requested(Vec3 destination,long now) {
        lastDestination=destination;
        nextPath=now+GuardFollowGoal.PATH_INTERVAL;
        fastPath=now+FAST_REPATH;
    }
    // A route can be accepted and still leave the mob jammed in a doorway.
    // Reissuing the same route must not restart this timer.
    boolean stalled(Vec3 position,long now) {
        if(progressOrigin==null || progressOrigin.distanceToSqr(position)>=0.25) {
            progressOrigin=position;
            lastProgress=now;
        }
        return now-lastProgress>=3L*GuardFollowGoal.PATH_INTERVAL;
    }
    void invalidatePath() { lastDestination=null; progressOrigin=null; }
}
