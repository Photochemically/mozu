package dev.expedition.bridge.portal;

import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Decisions use server game time, never the number of calls made by GoalSelector. */
final class GuardFollowPlan {
    record Ally(UUID id, Vec3 pos) {}
    record Aim(Ally first, Ally second) {
        boolean shared() { return second!=null; }
        Vec3 destination() { return destination(first.pos(),shared()?second.pos():null); }
        static Vec3 destination(Vec3 a,Vec3 b) { return b==null?a:a.lerp(b,0.5); }
        boolean reached(Vec3 pos) {
            return shared()?covered(pos,first.pos()) && covered(pos,second.pos())
                    :pos.distanceToSqr(first.pos())<=GuardFollowGoal.STOP_DISTANCE_SQUARED;
        }
        boolean sameTargets(Aim other) {
            return other!=null && first.id().equals(other.first.id()) && shared()==other.shared()
                    && (!shared() || second.id().equals(other.second.id()));
        }
    }

    private static final double RANGE_SQ=MechanicState.GUARD_RADIUS_SQUARED;
    private static final int FAST_REPATH=4;
    private final Map<UUID,Long> failedUntil=new HashMap<>(2);
    private long sharedRetry, nextScan, nextPath, fastPath;
    private Vec3 lastDestination, progressOrigin;
    private long lastProgress;
    private UUID preferred;

    private static boolean covered(Vec3 a,Vec3 b) { return a.distanceToSqr(b)<=RANGE_SQ; }
    boolean scanDue(long now) { return now>=nextScan; }

    /** Inputs are the (at most two) living, loaded, still-bound allies within 24 blocks. */
    Aim choose(Vec3 origin,List<Ally> allies,boolean running,long now) {
        nextScan=now+GuardFollowGoal.SCAN_INTERVAL;
        failedUntil.values().removeIf(expiry->expiry<=now);
        if(allies.isEmpty())return null;
        Ally a=allies.get(0);
        if(allies.size()==2) {
            Ally b=allies.get(1);
            // Once both are safe, never chase one out of the overlap.
            if(covered(origin,a.pos()) && covered(origin,b.pos()))return null;
            boolean failA=failedUntil.containsKey(a.id()),failB=failedUntil.containsKey(b.id());
            if(!failA && !failB && now>=sharedRetry && a.pos().distanceToSqr(b.pos())<=4*RANGE_SQ)
                return new Aim(a,b);
            // Failed paths outrank preference. If both failed, release MOVE until a retry is due.
            if(failA && failB)return null;
            double da=origin.distanceToSqr(a.pos()),db=origin.distanceToSqr(b.pos());
            if(failA || (!failB && preferSecond(a,b,da,db)))a=b;
        } else if(failedUntil.containsKey(a.id()) && now<nextPath) {
            return null;
        }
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
        if(aim.shared())sharedRetry=now+GuardFollowGoal.UNREACHABLE_RETRY;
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
