package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.BlockBounds;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class WdaBuildReportTest {
    @Test void measuredServerWorkIsNotChargedToStructureOrMissingStarts(){
        var report=report();
        report.queueTick(1,1,0,"ISLAND","NO_START");
        report.serverWindow("ISLAND",-1,1,0);
        report.queueTick(3,13_000_000,0,"ISLAND","SERVER_TIME");
        report.serverWindow("ISLAND",38_000_000,13_000_000,2);
        var phase=report.snapshot(60_000_000).getAsJsonObject("queueWork").getAsJsonObject("phases").getAsJsonObject("ISLAND");
        assertEquals(1,phase.get("measuredStarts").getAsInt());
        assertEquals(38,phase.get("beforeBatchMs").getAsInt());
        assertEquals(38,phase.get("peakBeforeBatchMs").getAsInt());
        assertEquals(1,phase.get("lateEnds").getAsInt());
        assertEquals(2,phase.get("recoveredSteps").getAsInt());
    }
    @Test void planningAndChunkBreakdownDoesNotDoubleCountPhases(){
        var r=report();
        r.begin("TEMPLATE_WAIT",0,0);r.end(30_000_000L);
        r.begin("PLANNING",30_000_000L,0);
        r.nativePlanning(1_000_000L,2_000_000L,3_000_000L);r.end(36_000_000L);
        r.nativeSlices(2,300_000L);
        r.placementProfile(1,500_000L,500_000L,500_000L,1);
        var a=r.snapshot(40_000_000L);
        r.nativeSlices(3,400_000L);
        assertEquals(2,a.get("placementPauses").getAsInt());
        assertEquals(0.3,a.get("peakPlacementSliceMs").getAsDouble());
        r.placementProfile(2,500_000L,1_500_000L,1_000_000L,2);
        assertEquals(1,a.getAsJsonObject("placementWork").get("peakOrdinal").getAsInt());
        assertEquals(2,a.getAsJsonObject("planningWork").get("graphMs").getAsDouble());
        assertEquals(2,a.getAsJsonArray("timings").size());
        assertThrows(IllegalArgumentException.class,()->r.nativePlanning(0,-1,2));
    }
    private WdaBuildReport report(){return new WdaBuildReport(UUID.randomUUID(),"dungeons_arise:merchant_campsite",42,0);}
    @Test void softBudgetCountsActualOverrunsWithoutPretendingToEnforceAHardLimit() {
        var r=report();r.begin("STRUCTURE",0,4_000_000);r.end(9_000_000);
        r.begin("STRUCTURE",10_000_000,4_000_000);r.end(14_000_000);
        var t=r.snapshot(20_000_000).getAsJsonArray("timings").get(0).getAsJsonObject();
        assertEquals(2,t.get("samples").getAsInt());assertEquals(13,t.get("measuredMilliseconds").getAsDouble());
        assertEquals(9,t.get("maxSampleMilliseconds").getAsDouble());assertEquals(1,t.get("samplesOverSoftBudget").getAsInt());
    }
    @Test void planningAndFinalSaveRemainSeparatelyMeasuredWithoutClaimingBudgetCompliance() {
        var r=report();r.begin("PLANNING",0,0);r.end(90_000_000);
        r.begin("FINALIZATION",100_000_000,0);r.end(400_000_000);r.finish("READY",null,500_000_000);
        var json=r.snapshot(1_000_000_000);assertEquals(500,json.get("elapsedMilliseconds").getAsDouble());
        assertEquals("READY",json.get("state").getAsString());assertFalse(json.get("runtimeAcceptancePassed").getAsBoolean());
        var timings=json.getAsJsonArray("timings");assertEquals(2,timings.size());
        assertEquals(300,timings.get(1).getAsJsonObject().get("maxSampleMilliseconds").getAsDouble());
        assertEquals(0,timings.get(1).getAsJsonObject().get("softBudgetMilliseconds").getAsInt());
    }
    @Test void contentReadyDoesNotImplyPortalReadyOrSuccessfulAcceptance() {
        var r=report();r.progress("CONTENT_READY",7000,4,4,4,0);
        assertEquals("RUNNING",r.snapshot(5).get("state").getAsString());
        r.finish("GENERATING",null,10);var json=r.snapshot(20);
        assertEquals("FINALIZATION_INCOMPLETE",json.get("state").getAsString());
        assertEquals("GENERATING",json.get("portalPhaseAtFinish").getAsString());
        assertFalse(json.get("runtimeAcceptancePassed").getAsBoolean());
    }
    @Test void failedPlanningHasNoInventedDestinationOrCompletedChunkCounts() {
        var r=report();r.begin("PLANNING",0,0);r.finish("FAILED","height limit",100);
        var json=r.snapshot(200);assertEquals("FAILED",json.get("state").getAsString());
        assertEquals("PLANNING",json.get("stage").getAsString());assertEquals("height limit",json.get("failure").getAsString());
        assertFalse(json.has("reservedBounds"));assertTrue(json.getAsJsonObject("progress").entrySet().isEmpty());
        assertEquals(1,json.getAsJsonArray("timings").size());
    }
    @Test void observationsAreCopiesAndCountersDescribePartialWorkOnly() {
        var r=report();var bounds=new BlockBounds(0,0,0,31,31,31);r.planned(8,bounds,bounds.expand(16));
        r.progress("STRUCTURE",1000,1,4,0,25);var first=r.snapshot(10);
        first.getAsJsonObject("progress").addProperty("structureChunksPlaced",999);
        first.getAsJsonObject("buildingBounds").addProperty("minX",999);
        r.progress("INDEX",1000,4,4,2,25);var next=r.snapshot(20);
        assertEquals(4,next.getAsJsonObject("progress").get("structureChunksPlaced").getAsLong());
        assertEquals(2,next.getAsJsonObject("progress").get("structureChunksIndexed").getAsLong());
        assertEquals(0,next.getAsJsonObject("buildingBounds").get("minX").getAsInt());
        assertEquals(25,next.getAsJsonObject("progress").get("deferredFluidTicksRemaining").getAsLong());
    }
    @Test void longBuildKeepsOneAggregatePerStageInsteadOfEveryTick() {
        var r=report();for(int i=0;i<10000;i++){r.begin("ISLAND",i*100L,4);r.end(i*100L+5);}
        var samples=r.snapshot(2_000_000).getAsJsonArray("timings");assertEquals(1,samples.size());
        assertEquals(10000,samples.get(0).getAsJsonObject().get("samples").getAsInt());
        assertEquals(10000,samples.get(0).getAsJsonObject().get("samplesOverSoftBudget").getAsInt());
    }
    @Test void stoppingKeepsLastWorkAndReportCannotRestartGeneration() {
        var r=report();r.progress("STRUCTURE",2000,2,7,0,0);
        r.finish("FAILED","Server stopped during generation",100);
        assertEquals(2,r.snapshot(200).getAsJsonObject("progress").get("structureChunksPlaced").getAsInt());
        assertThrows(IllegalStateException.class,()->r.begin("STRUCTURE",300,4));
        assertThrows(IllegalStateException.class,()->r.finish("READY",null,300));
    }
    @Test void onlyCountsExtraTerrainStepsThatActuallyRan() {
        var r=report();
        r.queueTick(6,24_000_000,2);
        r.queueTick(4,16_000_000);
        assertThrows(IllegalArgumentException.class,()->r.queueTick(1,10,1));
        var q=r.snapshot(0).getAsJsonObject("queueWork");
        assertEquals(2,q.get("idleTerrainSteps").getAsInt());
        assertEquals(10,q.get("steps").getAsInt());
    }
    @Test void queueHistogramCountsTicksNotSlicesAndKeepsExtremeSpikes() {
        var r=report();
        for(int i=0;i<19;i++)r.queueTick(4,15_000_001);
        r.queueTick(1,1_358_000_000);
        r.terrainWindow(5,true);
        var q=r.snapshot(0).getAsJsonObject("queueWork");
        assertEquals(20,q.get("ticks").getAsInt());
        assertEquals(5,q.get("terrainWaitTicks").getAsInt());
        assertTrue(q.get("terrainSynchronousFallback").getAsBoolean());
        assertEquals(77,q.get("steps").getAsInt());
        assertEquals(19,q.get("multiStepTicks").getAsInt());
        assertEquals(16,q.get("p95UpperMilliseconds").getAsInt());
        assertEquals(1358,q.get("maxMilliseconds").getAsDouble());
        assertEquals(1,q.get("over50Milliseconds").getAsInt());
        r.queueTick(1,150_000_000);
        var next=r.snapshot(0).getAsJsonObject("queueWork");
        assertTrue(next.get("p95Above100Milliseconds").getAsBoolean());
        assertFalse(next.has("p95UpperMilliseconds"));
    }

    @Test void queuesKeepIndependentWindowsAndDoNotChangeEarlierSnapshots(){
        var report=report();
        report.chunkWindow("STRUCTURE",3,1,0,0);
        report.queueTick(1,1_000_000,0,"STRUCTURE","STEP_BOUNDARY");
        var before=report.snapshot(1_000_000).getAsJsonObject("queueWork");
        report.chunkWindow("STRUCTURE",7,2,1,0);
        report.queueTick(1,61_000_000,0,"STRUCTURE","STEP_BOUNDARY");
        report.chunkWindow("INDEX",4,0,0,0);
        report.queueTick(2,5_000_000,0,"INDEX","BACKPRESSURE");
        var after=report.snapshot(67_000_000).getAsJsonObject("queueWork");
        assertEquals("windowed-v5",after.get("scheduler").getAsString());
        assertEquals(1,before.getAsJsonObject("phases").getAsJsonObject("STRUCTURE").get("waitTicks").getAsInt());
        var phases=after.getAsJsonObject("phases");
        var row=phases.getAsJsonObject("STRUCTURE");
        assertTrue(row.get("synchronousFallback").getAsBoolean());
        assertEquals(7,row.get("ticketRequests").getAsInt());
        assertEquals(2,row.getAsJsonObject("yields").get("STEP_BOUNDARY").getAsInt());
        assertEquals(1,row.get("over50Milliseconds").getAsInt());
        assertEquals(62,row.get("workMilliseconds").getAsDouble());
        assertEquals(1,row.get("syncSteps").getAsInt());
        assertEquals(0,row.get("resumedSteps").getAsInt());
        assertEquals(2,phases.getAsJsonObject("INDEX").get("steps").getAsInt());
        assertFalse(phases.getAsJsonObject("INDEX").get("synchronousFallback").getAsBoolean());
    }
}
