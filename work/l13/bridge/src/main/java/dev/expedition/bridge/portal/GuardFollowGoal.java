package dev.expedition.bridge.portal;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/**
 * Active guardian follow (DUNGEON_MONSTER_ECOSYSTEM.md#combat-feedback): a guardian with the paid
 * {@code guard} mechanic shadows its bound allies so the 8-block protection band stays useful.
 *
 * <p>Behavior contract:
 * <ul>
 *   <li>Follows only bound, alive allies of the same instance; loaded entities only, never
 *       teleports, never holds chunk tickets.</li>
 *   <li>Starts pathing when an ally approaches the range edge ({@link #START_DISTANCE}), stops in
 *       the inner circle ({@link #STOP_DISTANCE}) so it does not oscillate at the boundary.</li>
 *   <li>Keeps the current ally while it stays inside {@link #KEEP_DISTANCE}; with two allies it
 *       prefers a stable, reachable one instead of switching every scan.</li>
 *   <li>Preserves the original AI: the mob's attack goals have lower priority numbers and always
 *       win while a combat target exists, so players can still pull the guardian away; terrain
 *       separation stops the chase without any teleport.</li>
 *   <li>Rate-limited: ally re-evaluation every {@link #SCAN_INTERVAL} ticks, path recompute every
 *       {@link #PATH_INTERVAL} ticks or when the ally moved off the current path.</li>
 * </ul>
 *
 * <p>The goal is attached once per guardian by {@link #attach(Mob)} at first generation and lazily
 * after reloads ({@link MechanicEvents#tick}). Saves from before the guardian-side mirror exist
 * are recovered from loaded allies in a bounded scan around the guardian.</p>
 */
public final class GuardFollowGoal extends Goal {
    /** Inserted below the BiC attack goals (1) and above RestrictSunGoal (4) / stroll (5). */
    public static final int PRIORITY=3;
    /** Outer edge: an ally farther than this needs following (well inside the 8-block band). */
    public static final double START_DISTANCE=6.5;
    /** Inner circle: stop following once this close, so the goal does not jitter at the edge. */
    public static final double STOP_DISTANCE=4.0;
    /** Keep following the current ally while it stays this close; beyond it, re-pick. */
    public static final double KEEP_DISTANCE=12.0;
    /** Follow targets only within this radius: farther allies count as separated, no long treks. */
    public static final double ENGAGE_RADIUS=24.0;
    /** Ticks between ally re-evaluations (loaded lookups only, no scans of the whole world). */
    public static final int SCAN_INTERVAL=10;
    /** Ticks between path recomputes while the target stands still or follows the old path. */
    public static final int PATH_INTERVAL=20;
    /** Re-try an ally whose pathfinding failed after this many ticks. */
    public static final int UNREACHABLE_RETRY=160;
    static final double START_DISTANCE_SQUARED=START_DISTANCE*START_DISTANCE;
    static final double STOP_DISTANCE_SQUARED=STOP_DISTANCE*STOP_DISTANCE;
    static final double KEEP_DISTANCE_SQUARED=KEEP_DISTANCE*KEEP_DISTANCE;
    static final double ENGAGE_RADIUS_SQUARED=ENGAGE_RADIUS*ENGAGE_RADIUS;
    /** Ally movement below this squared distance since the last path keeps the current path. */
    static final double PATH_RETRIGGER_SQUARED=16.0;

    private static final WeakHashMap<Mob,Boolean> ATTACHED=new WeakHashMap<>();

    private final Mob guardian;
    private final PathNavigation navigation;
    /** Cached at attach: mechanics bind once, so the paid guard flag never changes afterwards. */
    private final boolean guardMechanic;
    private LivingEntity ally;
    private Vec3 lastAllyPos;
    private UUID failedAlly;
    private long failedAt;
    private int scanCooldown;
    private int pathCooldown;

    public GuardFollowGoal(Mob guardian) {
        this.guardian=guardian;
        this.navigation=guardian.getNavigation();
        this.guardMechanic=MechanicState.has(guardian,MechanicState.GUARD);
        setFlags(EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK));
    }

    /** Whether the mob could carry a guard link at all; cheap tag filter for tick attachment. */
    public static boolean needsFollow(Mob mob) {
        return mob.getTags().contains(MechanicState.tag(MechanicState.GUARD));
    }

    /**
     * Idempotently adds the follow goal below the mob's attack goals. Safe to call every tick:
     * already-attached mobs are skipped via an identity map that releases unloaded entities.
     */
    public static void attach(Mob mob) {
        if(ATTACHED.containsKey(mob))return;
        if(!MechanicState.has(mob,MechanicState.GUARD))return;
        ATTACHED.put(mob,Boolean.TRUE);
        mob.goalSelector.addGoal(PRIORITY,new GuardFollowGoal(mob));
    }

    /** Pure distance band for starting a follow, testable without entities. */
    static boolean engage(double distSq) {
        return distSq>START_DISTANCE_SQUARED && distSq<=ENGAGE_RADIUS_SQUARED;
    }

    /** Pure distance band for continuing a follow: inner circle stops it, lost allies stop it. */
    static boolean withinFollowBand(double distSq) {
        return distSq>STOP_DISTANCE_SQUARED && distSq<=ENGAGE_RADIUS_SQUARED;
    }

    /**
     * Stable target choice among squad allies that actually need following (outside
     * {@link #START_DISTANCE}). Keeps the current ally inside {@link #KEEP_DISTANCE}; otherwise the
     * nearest candidate wins, unless it recently failed pathfinding and another candidate exists.
     * Returns the chosen index into {@code distSq}, or -1 when nobody needs following.
     */
    static int pickFollowTarget(double[] distSq,int currentIndex,int failedIndex,long failedAt,long now) {
        var needy=new ArrayList<Integer>();
        for(int i=0;i<distSq.length;i++)if(distSq[i]>START_DISTANCE_SQUARED)needy.add(i);
        if(needy.isEmpty())return -1;
        if(currentIndex>=0 && currentIndex<distSq.length && needy.contains(currentIndex)
                && distSq[currentIndex]<=KEEP_DISTANCE_SQUARED)return currentIndex;
        int best=needy.get(0);
        for(int idx:needy)if(distSq[idx]<distSq[best])best=idx;
        if(best==failedIndex && failedAt+UNREACHABLE_RETRY>now && needy.size()>1) {
            int alt=-1;
            for(int idx:needy)if(idx!=failedIndex && (alt<0||distSq[idx]<distSq[alt]))alt=idx;
            return alt;
        }
        return best;
    }

    @Override public boolean canUse() {
        if(!guardMechanic)return false;
        if(--scanCooldown>0)return false;
        scanCooldown=SCAN_INTERVAL;
        if(!guardian.isAlive() || guardian.isLeashed() || guardian.isPassenger()
                || guardian.getVehicle()!=null || guardian.getTarget()!=null)return false;
        ally=pickAlly();
        if(ally==null)return false;
        return engage(guardian.distanceToSqr(ally));
    }

    @Override public boolean canContinueToUse() {
        if(ally==null || !ally.isAlive() || ally.isRemoved() || ally.level()!=guardian.level()
                || !guardian.isAlive() || guardian.isLeashed() || guardian.getTarget()!=null
                || !(ally instanceof Mob mobAlly) || !MechanicState.protects(guardian,mobAlly))return false;
        return withinFollowBand(guardian.distanceToSqr(ally));
    }

    @Override public void start() {
        pathCooldown=0;
        lastAllyPos=null;
    }

    @Override public void stop() {
        navigation.stop();
    }

    @Override public void tick() {
        guardian.getLookControl().setLookAt(ally,10.0f,(float)guardian.getMaxHeadXRot());
        if(--pathCooldown>0)return;
        pathCooldown=PATH_INTERVAL;
        var pos=ally.position();
        if(!navigation.isDone() && lastAllyPos!=null && pos.distanceToSqr(lastAllyPos)<PATH_RETRIGGER_SQUARED)return;
        lastAllyPos=pos;
        // Both endpoints are loaded by construction; refuse to path if the world says otherwise.
        if(!guardian.level().hasChunkAt(guardian.blockPosition())
                || !guardian.level().hasChunkAt(ally.blockPosition()))return;
        if(navigation.moveTo(ally,1.0)) {
            if(failedAlly!=null && failedAlly.equals(ally.getUUID()))failedAlly=null;
        } else {
            failedAlly=ally.getUUID();
            failedAt=guardian.level().getGameTime();
        }
    }

    /** Loaded, alive, bound allies within follow range; old saves without the mirror self-heal. */
    private LivingEntity pickAlly() {
        if(!(guardian.level() instanceof net.minecraft.server.level.ServerLevel level))return null;
        var found=new ArrayList<Mob>();
        var ids=MechanicState.guardedUnits(guardian);
        if(!ids.isEmpty()) {
            for(var id:ids) {
                if(level.getEntity(id) instanceof Mob candidate
                        && candidate.isAlive() && MechanicState.protects(guardian,candidate))found.add(candidate);
            }
            // A mirror can miss links settled before the mirror existed; recover them nearby.
            if(found.isEmpty())scanNearby(found);
        } else {
            scanNearby(found);
        }
        if(found.isEmpty())return null;
        found.removeIf(m->guardian.distanceToSqr(m)>ENGAGE_RADIUS_SQUARED);
        if(found.isEmpty())return null;
        var dists=new double[found.size()];
        for(int i=0;i<found.size();i++)dists[i]=guardian.distanceToSqr(found.get(i));
        int current=-1;
        int failed=-1;
        for(int i=0;i<found.size();i++) {
            if(found.get(i)==ally)current=i;
            if(failedAlly!=null && found.get(i).getUUID().equals(failedAlly))failed=i;
        }
        int pick=pickFollowTarget(dists,current,failed,failedAt,guardian.level().getGameTime());
        return pick>=0?found.get(pick):null;
    }

    /** Bounded loaded-entity scan around the guardian; never loads chunks, records found links. */
    private void scanNearby(List<Mob> found) {
        var box=guardian.getBoundingBox().inflate(ENGAGE_RADIUS);
        for(var candidate:guardian.level().getEntitiesOfClass(Mob.class,box,
                m->m!=guardian && m.isAlive() && MechanicState.protects(guardian,m))) {
            found.add(candidate);
            MechanicState.addGuardedUnit(guardian,candidate.getUUID());
        }
    }
}
