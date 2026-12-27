package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.EncounterBudget;
import java.time.Instant;
import java.util.*;

/** Bounded per-stage measurements, not a build journal, progress percentage or acceptance verdict. */
public final class WdaBuildReport {
    public enum Delay { OPEN, HOPPER_TICK, HOPPER_PICKUP, INSERT, EXTRACT }
    private final long[] delayed=new long[Delay.values().length];
    public void deferred(Delay reason){delayed[reason.ordinal()]++;}
    private record Slice(String stage,long start,long budget){}
    private static final class Timing {
        long samples,total,max,overBudget,budget;
    }
    private final UUID run=UUID.randomUUID(),portal;
    private final JsonObject identity=new JsonObject();
    private final Map<String,Timing> timings=new LinkedHashMap<>();
    private final long started;
    private Long finished;
    // Fixed histogram: ceil to whole ms. Bucket 101 is the open overflow interval.
    private final long[] queueMillis=new long[102];
    private long queueTicks,queueSteps,multiStepTicks,maxQueueNanos,over50;
    private long idleTerrainSteps;
    public void queueTick(int steps,long nanos) { queueTick(steps,nanos,0); }
    public void queueTick(int steps,long nanos,int extraSteps) {
        if(extraSteps<0 || extraSteps>=steps)throw new IllegalArgumentException("Invalid terrain step count");
        if(finished!=null || steps<=0 || nanos<0)throw new IllegalArgumentException("Invalid queue measurement");
        queueTicks++;queueSteps+=steps;idleTerrainSteps+=extraSteps;
        if(steps>1)multiStepTicks++;
        if(nanos>50_000_000L)over50++;
        maxQueueNanos=Math.max(maxQueueNanos,nanos);
        int bucket=nanos>100_000_000L?101:(int)((nanos+999_999L)/1_000_000L);
        queueMillis[bucket]++;
    }
    private static final class Window {
        int requests,waits;
        int sync,resumed;
    }
    private static final class Phase {
        long ticks,steps,nanos,max,over50;
        long measured,before,peakBefore,lateEnds,recovered;
        final Map<String,Long> yields=new LinkedHashMap<>();
    }
    private final Map<String,Window> windows=new LinkedHashMap<>();
    private final Map<String,Phase> phases=new LinkedHashMap<>();
    public void chunkWindow(String name,int requests,int waits,int sync,int resumed) {
        var w=windows.computeIfAbsent(name,k->new Window());
        w.requests=requests;w.waits=waits;w.sync=sync;w.resumed=resumed;
    }

    // Every batch belongs to exactly one phase, including its last step and any readiness polls.
    public void queueTick(int steps,long nanos,int extraSteps,String phase,String reason) {
        queueTick(steps,nanos,extraSteps);
        var p=phases.computeIfAbsent(phase,k->new Phase());
        p.ticks++;p.steps+=steps;p.nanos+=nanos;p.max=Math.max(p.max,nanos);
        if(nanos>50_000_000L)p.over50++;
        p.yields.merge(reason,1L,Long::sum);
    }

    /** From Forge START to our END callback. Do not include a missing START as zero. */
    public void serverWindow(String phase,long before,long work,int recovered){
        var p=phases.get(phase);
        if(finished!=null||p==null||p.measured>=p.ticks||work<0||recovered<0
                ||recovered>p.steps-p.ticks-p.recovered||recovered>0&&(!"ISLAND".equals(phase)||before<0))
            throw new IllegalArgumentException("Invalid server measurement");
        if(before<0)return;
        p.measured++;p.before+=before;p.peakBefore=Math.max(p.peakBefore,before);
        if(before+work>50_000_000L)p.lateEnds++;
        p.recovered+=recovered;
    }

    private int waitTicks;
    private boolean synchronousFallback;
    public void terrainWindow(int waits, boolean fallback) {
        waitTicks=waits;
        synchronousFallback=fallback;
    }
    private JsonObject queueSummary() {
        var q=new JsonObject();
        if(!phases.isEmpty()) {
            q.addProperty("scheduler","windowed-v5");
            var detail=new JsonObject();
            phases.forEach((name,p)->{
                var row=new JsonObject();
                row.addProperty("measuredStarts",p.measured);
                row.addProperty("beforeBatchMs",p.before/1e6);
                row.addProperty("peakBeforeBatchMs",p.peakBefore/1e6);
                row.addProperty("lateEnds",p.lateEnds);
                row.addProperty("recoveredSteps",p.recovered);
                row.addProperty("ticks",p.ticks);row.addProperty("steps",p.steps);
                row.addProperty("workMilliseconds",p.nanos/1_000_000.0);
                row.addProperty("maxMilliseconds",p.max/1_000_000.0);
                row.addProperty("over50Milliseconds",p.over50);
                var reasons=new JsonObject();
                p.yields.forEach(reasons::addProperty);row.add("yields",reasons);
                var window=windows.get(name);
                if(window!=null) {
                    row.addProperty("ticketRequests",window.requests);
                    row.addProperty("waitTicks",window.waits);
                    row.addProperty("synchronousFallback",window.sync>0);
                    row.addProperty("syncSteps",window.sync);
                    row.addProperty("resumedSteps",window.resumed);
                }
                detail.add(name,row);
            });
            q.add("phases",detail);
        }
        q.addProperty("terrainWaitTicks",waitTicks);
        q.addProperty("terrainSynchronousFallback",synchronousFallback);
        q.addProperty("ticks",queueTicks);q.addProperty("steps",queueSteps);
        q.addProperty("multiStepTicks",multiStepTicks);
        q.addProperty("idleTerrainSteps",idleTerrainSteps);
        q.addProperty("maxMilliseconds",maxQueueNanos/1_000_000.0);
        q.addProperty("over50Milliseconds",over50);
        long rank=queueTicks-queueTicks/20;
        for(int i=0;i<queueMillis.length;i++) {
            rank-=queueMillis[i];
            if(rank<=0) {
                if(i<=100)q.addProperty("p95UpperMilliseconds",i);
                else q.addProperty("p95Above100Milliseconds",true);
                break;
            }
        }
        return q;
    }
    private Slice slice;
    private String state="RUNNING",stage="PREPARATION",portalPhase="NEW",failure;
    private JsonObject progress=new JsonObject();
    public WdaBuildReport(UUID portal,String target,long seed,long now) {
        this.portal=Objects.requireNonNull(portal);started=now;
        identity.addProperty("reportSchema",1);identity.addProperty("runId",run.toString());
        identity.addProperty("portal",portal.toString());identity.addProperty("structure",target);identity.addProperty("seed",seed);
        identity.addProperty("startedAtUtc",Instant.now().toString());identity.addProperty("runtimeAcceptancePassed",false);
    }
    public UUID runId(){return run;}
    public UUID portalId(){return portal;}
    public void begin(String stage,long now,long softBudgetNanos) {
        if(finished!=null || slice!=null)throw new IllegalStateException("Nested or finished measurement");
        if(softBudgetNanos<0)throw new IllegalArgumentException("Negative budget");
        this.stage=Objects.requireNonNull(stage);slice=new Slice(stage,now,softBudgetNanos);
    }
    public void end(long now) {
        if(slice==null)return;
        long duration=now-slice.start();if(duration<0)throw new IllegalArgumentException("Backwards monotonic clock");
        var timing=timings.computeIfAbsent(slice.stage(),key->new Timing());
        timing.samples++;timing.total+=duration;timing.max=Math.max(timing.max,duration);timing.budget=slice.budget();
        if(slice.budget()>0 && duration>slice.budget())timing.overBudget++;
        slice=null;
    }
    public void nativePlanning(long before,long graph,long after){
        if(before<0||graph<0||after<0)throw new IllegalArgumentException("Invalid planning measurement");
        var plan=new JsonObject();
        plan.addProperty("preflightMs",before/1e6);
        plan.addProperty("graphMs",graph/1e6);
        plan.addProperty("inspectMs",after/1e6);
        identity.add("planningWork",plan);
    }
    public void nativeSlices(long pauses,long maxNanos){
        identity.addProperty("placementPauses",pauses);
        identity.addProperty("peakPlacementSliceMs",maxNanos/1e6);
    }
    public void placementProfile(long count,long first,long total,long peak,long ordinal){
        var row=new JsonObject();
        row.addProperty("chunks",count);
        row.addProperty("firstMs",first/1e6);
        row.addProperty("totalMs",total/1e6);
        row.addProperty("peakMs",peak/1e6);
        row.addProperty("peakOrdinal",ordinal);
        identity.add("placementWork",row);
    }
    public void planned(int pieces,BlockBounds building,BlockBounds reserved) {
        identity.addProperty("plannedPieceCount",pieces);identity.add("buildingBounds",new Gson().toJsonTree(building));
        identity.add("reservedBounds",new Gson().toJsonTree(reserved));
    }
    public void kayra(JsonObject data){identity.add("kayra",data);}
    public void airship(JsonObject data){identity.add("airship",data);}
    public void aviary(JsonObject data){identity.add("aviary",data);}
    public void mining(JsonObject data){identity.add("mining",data);}
    public void foundry(JsonObject data,String rotation,dev.expedition.bridge.domain.BoardingRouteSearch.Cell foot,
                        int upper,int lower,java.util.List<dev.expedition.bridge.domain.PortalRecord.Site> exits){
        data.addProperty("rotation",rotation);
        data.add("shaftFoot",new Gson().toJsonTree(foot));
        data.addProperty("upperSteps",upper);data.addProperty("lowerSteps",lower);
        data.add("plannedExits",new Gson().toJsonTree(exits));
        identity.add("foundry",data);
    }
    public void fleet(int tier,int retained,int cages,int boxes,int stock,dev.expedition.bridge.domain.BoardingRouteSearch.Plan route){
        var data=new JsonObject();
        data.addProperty("tier",tier);
        data.addProperty("retained",retained);
        data.addProperty("boundCages",cages);
        data.addProperty("checkedBoxes",boxes);
        data.addProperty("settlementEnabled",stock>=0);
        if(stock>=0)data.addProperty("stock36",stock);
        if(route!=null){
            data.addProperty("steps",route.feet().size());
            data.addProperty("supports",route.additions().size());
            data.addProperty("deckCells",route.deckCells());
            data.add("shore",new Gson().toJsonTree(route.shore()));
            data.add("landing",new Gson().toJsonTree(route.landing()));
        }
        identity.add("fleet",data);
    }
    /** Safe-position filtering places a prefix of the planned squad. A rolled-back batch commits zero. */
    public void encounter(EncounterBudget.Config cfg,EncounterBudget.Plan plan,int retained,int positions,int placed) {
        encounter(cfg,plan,retained,positions,plan.placed(cfg,placed,(g,i)->true,(g,i)->true));
    }
    public void encounter(EncounterBudget.Config cfg,EncounterBudget.Plan plan,int retained,int positions,EncounterBudget.Plan actual) {
        var data=new JsonObject();
        if(cfg.garrison()!=null&&cfg.garrison().dense())data.addProperty("garrisonEdition",2);
        data.addProperty("budget",cfg.budget());
        data.addProperty("sizeBonus",cfg.sizeBonus());
        data.addProperty("battlePoints",cfg.battlePoints());
        data.addProperty("reservedPoints",cfg.reservePoints());
        data.addProperty("reinforcementWaves",cfg.reinforcementWaves());
        data.addProperty("retainedHostiles",retained);
        data.addProperty("retainedCost",cfg.retainedCost());
        data.addProperty("deducted",plan.pointsDeducted());
        data.addProperty("positions",positions);
        data.addProperty("plannedPoints",plan.usedBudget());
        data.addProperty("plannedMembers",plan.squad().size());
        data.addProperty("placedMembers",actual.squad().size());
        data.addProperty("unspentAtPlanning",cfg.budget()-plan.usedBudget());
        data.addProperty("unplacedMembers",plan.squad().size()-actual.squad().size());
        data.addProperty("refundedPoints",plan.usedBudget()-actual.usedBudget());
        if(cfg.role("boss")!=null) {
            String status;
            if(actual.byRole().containsKey("boss"))status="placed";
            else if(plan.byRole().containsKey("boss"))status="planned_not_committed";
            else if(positions==0)status="no_positions";
            else if(cfg.budget()-plan.pointsDeducted()<cfg.role("boss").cost())status="insufficient_budget";
            else status="not_selected";
            data.addProperty("bossStatus",status);
        }
        var plannedRoles=new JsonObject();
        plan.byRole().forEach(plannedRoles::addProperty);
        data.add("plannedRoles",plannedRoles);
        var placedRoles=new JsonObject();
        actual.byRole().forEach(placedRoles::addProperty);
        data.add("placedRoles",placedRoles);
        data.addProperty("usedPoints",actual.usedBudget());
        data.addProperty("placedMechanicPoints",actual.mechanicPoints());
        data.addProperty("guardedMembers",actual.guards().stream().filter(g->g>=0).count());
        data.addProperty("plannedPairs",plan.symbionts().stream().filter(i->i>=0).count()/2);
        data.addProperty("placedPairs",actual.symbionts().stream().filter(i->i>=0).count()/2);
        // Mechanic totals: planned assignments and points, then the actual surviving slots.
        var plannedMechanics=new JsonObject();
        plan.byMechanic().forEach(plannedMechanics::addProperty);
        data.add("plannedMechanics",plannedMechanics);
        data.addProperty("plannedMechanicPoints",plan.mechanicPoints());
        var placedMechanicsJson=new JsonObject();
        actual.byMechanic().forEach(placedMechanicsJson::addProperty);
        data.add("placedMechanics",placedMechanicsJson);
        identity.add("encounterBudget",data);
    }

    public void field(String job,String house,boolean resident,dev.expedition.bridge.domain.GrassSurvey.Result result,
                      List<String> placed,boolean budgeted,List<String> unfunded,List<String> exhausted) {
        var f=new JsonObject();
        f.addProperty("edition","grass_v1");
        f.addProperty("budgeted",budgeted);
        if(budgeted){
            f.add("unfunded",new Gson().toJsonTree(unfunded));
            f.add("exhausted",new Gson().toJsonTree(exhausted));
        }
        if(house!=null){
            f.addProperty("job",job);f.addProperty("house",house);f.addProperty("residentAdded",resident);
        }
        if(result!=null){
            f.addProperty("ground",result.ground());f.addProperty("usable",result.usable());
            f.addProperty("chancePerTenThousand",result.chancePerTenThousand());
            f.add("planned",new Gson().toJsonTree(result.plots().stream().map(p->p.site().name()).toList()));
            f.add("placed",new Gson().toJsonTree(placed));
        }
        identity.add("field",f);
    }
    public void fieldSurvey(int requests,int cold,int waits,int clear,java.util.Map<String,Integer> rejected,String blockage){
        var survey=new JsonObject();
        survey.addProperty("requestedChunks",requests);
        survey.addProperty("coldAtRequest",cold);
        survey.addProperty("waitSteps",waits);
        survey.addProperty("clearBeforeExclusions",clear);
        survey.add("excludedColumns",new Gson().toJsonTree(rejected));
        if(blockage!=null)survey.addProperty("lastBlockage",blockage);
        identity.getAsJsonObject("field").add("survey",survey);
    }
    public void residents(dev.expedition.bridge.domain.ResidentTrace trace){
        if(!trace.run().equals(run)||!trace.portal().equals(portal))throw new IllegalArgumentException("Foreign resident trace");
        identity.add("residents",new Gson().toJsonTree(trace));
    }
    public void fieldTrace(dev.expedition.bridge.domain.FieldTrace trace,List<String> obstructed,
                           dev.expedition.bridge.domain.GrassSurvey.Window window){
        if(!trace.run().equals(run)||!trace.portal().equals(portal))throw new IllegalArgumentException("Foreign field trace");
        var field=identity.getAsJsonObject("field");
        field.add("trace",new Gson().toJsonTree(trace));
        field.add("window",new Gson().toJsonTree(window));
        field.add("obstructed",new Gson().toJsonTree(obstructed));
    }
    public void fieldCells(int clear,int passages,int stage,int yard){
        var data=identity.getAsJsonObject("encounterBudget");
        data.addProperty("fieldClear",clear);
        data.addProperty("fieldPassages",passages);
        if(stage!=0){
            data.addProperty("pubReserve",stage==1?"ROOMS":"YARD");
            data.addProperty("pubYardSites",yard);
        }
    }
    public void garrison(int probes,List<List<net.minecraft.core.BlockPos>> wings,List<Cell> placedFeet){
        garrison(probes,wings,placedFeet,false);
    }
    public void garrison(int probes,List<List<net.minecraft.core.BlockPos>> wings,List<Cell> placedFeet,boolean keep){
        var data=identity.getAsJsonObject("encounterBudget");
        data.addProperty("siteSource",keep?"kayra_v10":"grass_v1");
        data.addProperty("fieldProbes",probes);
        var groups=new JsonArray();
        for(var sites:wings){
            var group=new JsonObject();
            group.addProperty("available",sites.size());
            var feet=new JsonArray();
            for(var p:sites)if(placedFeet.contains(new Cell(p.getX(),p.getY(),p.getZ()))){
                var xyz=new JsonArray();xyz.add(p.getX());xyz.add(p.getY());xyz.add(p.getZ());
                feet.add(xyz);
            }
            group.add("placed",feet);
            groups.add(group);
        }
        data.add("fieldWings",groups);
    }
    public void explicitSites(int sectors,List<Cell> placedFeet) {
        var data=identity.getAsJsonObject("encounterBudget");
        data.addProperty("siteSource","encounter_sites");
        data.addProperty("sectors",sectors);
        var feet=new JsonArray();
        for(var q:placedFeet) {
            var pos=new JsonArray();pos.add(q.x());pos.add(q.y());pos.add(q.z());feet.add(pos);
        }
        data.add("placedFeet",feet);
    }

    public void progress(String stage,long blocks,long placements,long totalChunks,long indexed,long fluids) {
        this.stage=stage;progress=new JsonObject();
        progress.addProperty("terrainBlocksWritten",blocks);progress.addProperty("structureChunksPlaced",placements);
        progress.addProperty("structureChunksTotal",totalChunks);progress.addProperty("structureChunksIndexed",indexed);
        progress.addProperty("deferredFluidTicksRemaining",fluids);
    }
    public void finish(String phase,String failure,long now) {
        if(finished!=null)throw new IllegalStateException("Report already finished");
        end(now);portalPhase=phase;this.failure=failure;finished=now;
        state=phase.equals("READY")?"READY":phase.equals("FAILED")?"FAILED":"FINALIZATION_INCOMPLETE";
    }
    public JsonObject snapshot(long now) {
        var root=identity.deepCopy();root.addProperty("state",state);root.addProperty("stage",stage);
        var waits=new JsonObject();
        for(var reason:Delay.values())waits.addProperty(reason.name().toLowerCase(Locale.ROOT),delayed[reason.ordinal()]);
        root.add("deferredInventoryCalls",waits);
        if(finished!=null)root.addProperty("portalPhaseAtFinish",portalPhase);
        root.addProperty("elapsedMilliseconds",((finished==null?now:finished)-started)/1_000_000.0);
        if(failure!=null)root.addProperty("failure",failure);root.add("progress",progress.deepCopy());
        if(queueTicks>0)root.add("queueWork",queueSummary());
        var stages=new JsonArray();
        timings.forEach((name,t)->{
            var row=new JsonObject();row.addProperty("stage",name);row.addProperty("samples",t.samples);
            row.addProperty("measuredMilliseconds",t.total/1_000_000.0);row.addProperty("maxSampleMilliseconds",t.max/1_000_000.0);
            row.addProperty("softBudgetMilliseconds",t.budget/1_000_000.0);row.addProperty("samplesOverSoftBudget",t.overBudget);
            stages.add(row);
        });root.add("timings",stages);
        var limits=new JsonArray();
        for(var limit:List.of("Stage counters are not proof of full building, traversal, entity or loot correctness",
                "No hard tick-time guarantee: native planning, chunk placement and final save can block",
                "queueWork measures build steps per tick only, excluding planning, finalization and other server work",
                "Measured slices exclude report I/O; finalization includes exits, save barrier and waiting-player transit",
                "Process crash may leave no terminal report; never resume or regenerate from diagnostics",
                "No live block scan, chunk loading, gameplay mutation or RNG draw by snapshot"))limits.add(limit);
        root.add("limitations",limits);return root;
    }
}
