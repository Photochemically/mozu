package dev.expedition.bridge.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Follow paid, bound allies only. Combat and any other higher-priority movement still win. */
public final class GuardFollowGoal extends Goal {
    public static final int PRIORITY=3;
    public static final double START_DISTANCE=6.5, STOP_DISTANCE=4.0, KEEP_DISTANCE=12.0, ENGAGE_RADIUS=24.0;
    public static final int SCAN_INTERVAL=10, PATH_INTERVAL=20, UNREACHABLE_RETRY=160;
    static final double START_DISTANCE_SQUARED=START_DISTANCE*START_DISTANCE;
    static final double STOP_DISTANCE_SQUARED=STOP_DISTANCE*STOP_DISTANCE;
    static final double KEEP_DISTANCE_SQUARED=KEEP_DISTANCE*KEEP_DISTANCE;
    static final double ENGAGE_RADIUS_SQUARED=ENGAGE_RADIUS*ENGAGE_RADIUS;
    static final double PATH_RETRIGGER_SQUARED=16.0;

    private static final WeakHashMap<Mob,Boolean> ATTACHED=new WeakHashMap<>();
    private final Mob guardian;
    private final PathNavigation navigation;
    private final GuardFollowPlan plan=new GuardFollowPlan();
    private GuardFollowPlan.Aim aim;
    private Mob first,second,third;

    public GuardFollowGoal(Mob guardian) {
        this.guardian=guardian;
        this.navigation=guardian.getNavigation();
        setFlags(EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK));
    }

    public static boolean needsFollow(Mob mob) {
        return mob.getTags().contains(MechanicState.tag(MechanicState.GUARD));
    }

    public static void attach(Mob mob) {
        if(ATTACHED.containsKey(mob) || !MechanicState.has(mob,MechanicState.GUARD))return;
        ATTACHED.put(mob,Boolean.TRUE);
        mob.goalSelector.addGoal(PRIORITY,new GuardFollowGoal(mob));
    }

    static boolean engage(double distSq) {
        return distSq>START_DISTANCE_SQUARED && distSq<=ENGAGE_RADIUS_SQUARED;
    }
    static boolean withinFollowBand(double distSq) {
        return distSq>STOP_DISTANCE_SQUARED && distSq<=ENGAGE_RADIUS_SQUARED;
    }

    private boolean freeToFollow() {
        return guardian.isAlive() && !guardian.isLeashed() && !guardian.isPassenger()
                && guardian.getTarget()==null && MechanicState.has(guardian,MechanicState.GUARD);
    }

    private boolean valid(Mob ally) {
        return ally!=null && MechanicState.protects(guardian,ally)
                && guardian.distanceToSqr(ally)<=ENGAGE_RADIUS_SQUARED;
    }

    private static GuardFollowPlan.Ally ally(Mob mob) {
        return new GuardFollowPlan.Ally(mob.getUUID(),mob.position());
    }

    private void select(long now) {
        var level=(ServerLevel)guardian.level();
        var options=new ArrayList<GuardFollowPlan.Ally>(MechanicState.MAX_GUARDED_UNITS);
        for(var id:MechanicState.guardedUnits(guardian)) {
            if(level.getEntity(id) instanceof Mob m && valid(m))options.add(ally(m));
        }
        var next=plan.choose(guardian.position(),options,aim!=null,now);
        if(next==null || !next.sameTargets(aim)) {
            if(aim!=null)navigation.stop();
            plan.invalidatePath();
        }
        aim=next;
        first=aim==null?null:(Mob)level.getEntity(aim.first().id());
        second=aim==null || !aim.shared()?null:(Mob)level.getEntity(aim.second().id());
        third=aim==null || aim.third()==null?null:(Mob)level.getEntity(aim.third().id());
    }

    @Override public boolean canUse() {
        if(!(guardian.level() instanceof ServerLevel level) || !plan.scanDue(level.getGameTime())
                || !freeToFollow())return false;
        select(level.getGameTime());
        return aim!=null;
    }

    @Override public boolean canContinueToUse() {
        return aim!=null && freeToFollow() && valid(first) && (!aim.shared() || valid(second))
                && (aim.third()==null || valid(third)) && !atDestination();
    }

    private boolean atDestination() {
        return second==null?guardian.distanceToSqr(first)<=STOP_DISTANCE_SQUARED
                :guardian.distanceToSqr(first)<=MechanicState.GUARD_RADIUS_SQUARED
                 && guardian.distanceToSqr(second)<=MechanicState.GUARD_RADIUS_SQUARED
                 && (third==null || guardian.distanceToSqr(third)<=MechanicState.GUARD_RADIUS_SQUARED);
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    private void release() {
        aim=null;
        first=second=third=null;
        plan.invalidatePath();
    }

    @Override public void stop() {
        navigation.stop();
        release();
    }

    @Override public void tick() {
        // Mob skips selector cleanup on alternate ticks. Stop as soon as a link or combat state changes.
        if(!canContinueToUse()) { stop(); return; }
        long now=guardian.level().getGameTime();
        if(plan.scanDue(now)) {
            select(now);
            if(!canContinueToUse()) { stop(); return; }
        }
        guardian.getLookControl().setLookAt(first,10.0f,guardian.getMaxHeadXRot());
        if(plan.stalled(guardian.position(),now)) { fail(now); return; }
        // Re-evaluate moving targets between scans, including a third ally leaving the overlap.
        aim=new GuardFollowPlan.Aim(ally(first),second==null?null:ally(second),third==null?null:ally(third));
        Vec3 destination=aim.destination();
        if(aim.shared() && !aim.reached(destination)) { stop(); return; }
        if(!plan.pathDue(destination,now))return;
        plan.requested(destination,now);
        // Use the live positions even when the 4-block displacement triggered an early path update.
        var level=guardian.level();
        var target=BlockPos.containing(destination);
        if(!level.hasChunkAt(guardian.blockPosition()) || !level.hasChunkAt(first.blockPosition())
                || (second!=null && !level.hasChunkAt(second.blockPosition()))
                || (third!=null && !level.hasChunkAt(third.blockPosition())) || !level.hasChunkAt(target)) {
            fail(now);
            return;
        }
        // Vanilla moveTo can accept a partial path to the wrong side of a wall. Check its actual end.
        var path=navigation.createPath(target,0);
        if(path==null || path.getNodeCount()==0
                || !aim.reached(path.getEntityPosAtNode(guardian,path.getNodeCount()-1))
                || !navigation.moveTo(path,1.0)) {
            fail(now);
        }
    }

    private void fail(long now) {
        plan.failed(aim,now);
        stop();
    }
}
