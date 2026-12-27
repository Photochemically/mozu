package dev.expedition.bridge.content.wda;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class WdaTickPacerTest {
    private final WdaTickPacer pacer = new WdaTickPacer();
    private final AtomicLong clock = new AtomicLong();
    private static final long MS = 1_000_000;
    private BooleanSupplier work(long duration) {
        return () -> { clock.addAndGet(duration); return true; };
    }

    @Test void lightServerUsesFourNormalTerrainStepsWithinSixteenMillis() {
        pacer.start(0);
        clock.set(5 * MS);
        assertEquals(new WdaTickPacer.Batch(4, 16 * MS),
                pacer.run(clock::get, () -> true, work(WdaTickPacer.STEP_NANOS)));
    }

    @Test void noStartOrMissedStartNeverReusesLastTicksAllowance() {
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
        pacer.start(0);
        assertEquals(WdaTickPacer.MAX_STEPS, pacer.run(clock::get, () -> true, work(0)).steps());
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
    }

    @Test void lateServerOrForgeBackpressureStillAdvancesOneStep() {
        pacer.start(0);
        clock.set(34 * MS);
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
        pacer.start(clock.get());
        assertEquals(1, pacer.run(clock::get, () -> false, work(1)).steps());
        pacer.start(clock.get());
        assertEquals(2, pacer.run(clock::get, () -> clock.get() < 40 * MS, work(4 * MS)).steps());
    }

    @Test void heavySingleStepAndStageBoundaryBothYieldImmediately() {
        pacer.start(0);
        assertEquals(1, pacer.run(clock::get, () -> true, work(7 * MS)).steps());
        pacer.start(clock.get());
        assertEquals(1, pacer.run(clock::get, () -> true, () -> false).steps());
    }

    @Test void localDeadlineIncludesEarlierServerWorkAndMidBatchSpikes() {
        pacer.start(0);
        clock.set(27 * MS);
        assertEquals(2, pacer.run(clock::get, () -> true, work(4 * MS)).steps());
        pacer.start(clock.get());
        assertEquals(2, pacer.run(clock::get, () -> true, () -> {
            clock.addAndGet(clock.get() == 35 * MS ? MS : 7 * MS);
            return true;
        }).steps());
    }

    private int budget(long startMs,long beforeMs,boolean solid) {
        pacer.start(startMs*MS);
        clock.set((startMs+beforeMs)*MS);
        return pacer.run(clock::get, () -> true, solid, work(4*MS)).steps();
    }

    @Test void spareTimeOnlyOnMeasuredStableSolidTerrainTicks() {
        assertEquals(4,budget(0,5,true));
        assertEquals(6,budget(50,5,true));
        assertEquals(2,pacer.extraSteps());
        assertEquals(4,budget(100,5,false));
        assertEquals(0,pacer.extraSteps());
        assertEquals(4,budget(150,11,true));
        assertEquals(4,budget(221,3,true));
        assertEquals(4,budget(250,1,true));
        assertEquals(6,budget(300,10,true));
    }

    @Test void extraTerrainStillYieldsAtBackpressureSlowStepsAndTransitions() {
        budget(0,5,true);
        pacer.start(50*MS);
        clock.set(52*MS);
        assertEquals(4,pacer.run(clock::get, () -> clock.get()<68*MS, true, work(4*MS)).steps());
        assertEquals(0,pacer.extraSteps());
        pacer.start(100*MS);
        clock.set(105*MS);
        assertEquals(1,pacer.run(clock::get, () -> true, true, work(6*MS)).steps());
        pacer.start(150*MS);
        clock.set(151*MS);
        assertEquals(1,pacer.run(clock::get, () -> true, true, () -> false).steps());
    }

    @Test void failureIsPropagatedOnceForExistingQuarantineHandler() {
        pacer.start(0);
        assertThrows(IllegalStateException.class, () -> pacer.run(clock::get, () -> true, () -> {
            throw new IllegalStateException("occupied");
        }));
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
    }

    @Test void moderateLoadRequiresThreeSteadyIntervalsAndKeepsAnAbsoluteDeadline() {
        assertEquals(4,budget(0,16,true));
        assertEquals(4,budget(50,16,true));
        assertEquals(4,budget(100,16,true));
        assertEquals(5,budget(150,16,true));
        assertEquals(WdaTickPacer.Stop.SERVER_TIME,pacer.stop());
        assertEquals(1,pacer.extraSteps());
        assertEquals(6,budget(200,12,true));
        assertEquals(4,budget(250,17,true));
        assertEquals(4,budget(300,14,false));
        assertEquals(4,budget(350,12,true));
        pacer.start(400*MS);
        clock.set(412*MS);
        assertEquals(1,pacer.run(clock::get,()->false,true,work(4*MS)).steps());
        assertEquals(4,budget(450,12,true));
        assertEquals(4,budget(525,12,true));
        assertEquals(WdaTickPacer.Stop.BATCH_TIME,pacer.stop());
    }

    @Test void steadyBusyStoneUsesHeadroomOnlyAfterServerTimeAndHonorsPressure(){
        assertEquals(1,budget(0,31,true));
        for(int t=50;t<150;t+=50)assertEquals(3,budget(t,31,true));
        assertEquals(3,budget(150,31,true));
        assertEquals(2,budget(200,33,true));
        pacer.start(250*MS);clock.set(281*MS);
        assertEquals(1,pacer.run(clock::get,()->false,true,work(4*MS)).steps());
        assertEquals(1,budget(300,31,true));
        assertEquals(1,budget(350,31,false));
        assertEquals(1,budget(400,31,true));
        assertEquals(1,budget(480,31,true));
    }
    @Test void recoveryDoesNotSurviveJitterPressureMissingStartOrOverspend(){
        assertEquals(1,budget(0,31,true));
        assertEquals(3,budget(50,31,true));
        assertEquals(2,pacer.recoveredSteps());
        assertEquals(31*MS,pacer.serverBeforeBatch());
        assertEquals(1,budget(105,31,true));
        assertEquals(0,pacer.recoveredSteps());
        assertEquals(1,budget(155,36,true));
        pacer.start(205*MS);clock.set(236*MS);
        assertEquals(1,pacer.run(clock::get,()->false,true,work(4*MS)).steps());
        assertEquals(0,pacer.recoveredSteps());
        assertEquals(1,budget(255,31,true));
        assertEquals(1,pacer.run(clock::get,()->true,true,work(4*MS)).steps());
        assertEquals(-1,pacer.serverBeforeBatch());
        assertEquals(0,pacer.recoveredSteps());
    }
    @Test void replayBusyFoundationWithJitterAndTheSameWorkCount(){
        // Synthetic 4ms steps. Independent from the field report's wall clock.
        int[] load={31,33,29,32,30};
        int[] interval={50,50,50,55,45};
        long time=0;
        int steps=0,borrowed=0;
        for(int tick=0;tick<100;tick++){
            time+=interval[tick%5];
            int before=load[tick%5];
            int batch=budget(time,before,true);
            assertTrue(before+4*batch<44);
            if(tick%5==3)assertEquals(0,pacer.recoveredSteps());
            steps+=batch;
            borrowed+=pacer.recoveredSteps();
        }
        // v4 needed three consecutive regular intervals, so only the final
        // eligible tick before each 55ms interval could use the extension.
        assertTrue(steps>180);
        assertEquals(120,steps-borrowed);
    }
    @Test void aColdTargetAndForgePressureAreDifferentFromAnOverrun() {
        pacer.start(0);
        pacer.run(clock::get,()->false,work(1));
        assertEquals(WdaTickPacer.Stop.BACKPRESSURE,pacer.stop());
        pacer.start(1);
        pacer.run(clock::get,()->true,()->false);
        assertEquals(WdaTickPacer.Stop.STEP_BOUNDARY,pacer.stop());
        pacer.start(2);
        pacer.run(clock::get,()->true,work(6*MS));
        assertEquals(WdaTickPacer.Stop.SLOW_STEP,pacer.stop());
        pacer.run(clock::get,()->true,work(1));
        assertEquals(WdaTickPacer.Stop.NO_START,pacer.stop());
    }
}
