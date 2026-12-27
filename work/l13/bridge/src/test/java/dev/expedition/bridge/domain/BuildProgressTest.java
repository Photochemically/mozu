package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildProgressTest {
    @Test void stoneColumnsReachTheirFinalHeightOnceWithTheSameCellsAndProgress(){
        for(var surface:IslandPlan.Surface.values()){
            var plan=new IslandPlan(new BlockBounds(-31,8,-19,9,108,18),70,8,6,12,surface,
                    surface==IslandPlan.Surface.WATER?4:0);
            var base=new IslandCursor(plan);var fill=IslandCursor.foundation(plan);
            int heights=0,writes=0;
            int maxY=Integer.MIN_VALUE,changes=0;
            while(base.hasNext()){
                assertEquals(base.peekChunk(),fill.peekChunk());
                var a=base.next();var b=fill.next();writes++;
                var range=plan.solidColumn(a.x(),a.z());
                int top=range.top()-(surface==IslandPlan.Surface.GRASS?3:0);
                if(a.y()==range.bottom()){maxY=Integer.MIN_VALUE;heights++;}
                if(b.y()>maxY){changes++;maxY=b.y();}
                assertEquals(new IslandCursor.Cell(a.x(),a.y()<=top?top-(a.y()-range.bottom()):a.y(),a.z()),b);
                assertEquals(plan.material(b.x(),b.y(),b.z()),fill.material(b));
                assertEquals(base.material(a),fill.material(b));
                assertEquals(base.completedColumns(),fill.completedColumns());
            }
            assertFalse(fill.hasNext());
            if(surface!=IslandPlan.Surface.VOID)assertTrue(heights>0 && writes>50*heights);
            assertTrue(changes<=heights*(surface==IslandPlan.Surface.GRASS?4:1));
        }
    }

    @Test void cachedLayersMatchValidatedCellsAcrossRimsBanksAndWater() {
        for (var surface : IslandPlan.Surface.values()) {
            var plan=new IslandPlan(new BlockBounds(-22,40,-7,11,59,8),50,5,7,5,surface,
                    surface==IslandPlan.Surface.WATER?4:0);
            for (boolean water : new boolean[]{false,true}) {
                var cursor=new IslandCursor(plan,water);
                long before=0;
                while(cursor.hasNext()) {
                    var progress=BuildProgress.terrain(cursor,plan.waterDepth()>0,water);
                    assertEquals(progress,BuildProgress.terrain(cursor,plan.waterDepth()>0,water));
                    assertTrue(cursor.completedColumns()>=before);
                    before=cursor.completedColumns();
                    var cell=cursor.next();
                    assertEquals(plan.material(cell.x(),cell.y(),cell.z()),cursor.material(cell));
                }
                assertFalse(cursor.hasNext());
                assertEquals(cursor.totalColumns(),cursor.completedColumns());
            }
        }
    }

    @Test void readingProgressNeverSkipsACellOrCompletesAPartialColumn() {
        var plan=new IslandPlan(new BlockBounds(0,20,0,15,50,15),45,6,7,5,IslandPlan.Surface.ROCK);
        var cursor=new IslandCursor(plan);
        assertEquals(0,cursor.completedColumns());
        while(cursor.hasNext()) {
            var c=cursor.next();
            if(c.y()<40) {
                var seen=cursor.completedColumns();
                assertTrue(cursor.hasNext());
                assertEquals(seen,cursor.completedColumns());
                assertEquals(c.y()+1,cursor.next().y());
                return;
            }
        }
        fail("no deep column");
    }

    @Test void stageMilestonesReserveCompletionForActivation() {
        assertEquals(0,BuildProgress.structure(false,0,18).permille());
        assertEquals(650,BuildProgress.structure(true,0,18).permille());
        assertEquals(860,BuildProgress.structure(true,18,18).permille());
        assertEquals(970,BuildProgress.index(22,22).permille());
        assertEquals(450,BuildProgress.room(11,22).permille());
        assertEquals(900,BuildProgress.room(22,22).permille());
        assertEquals(990,BuildProgress.SAVING.permille());
        assertThrows(IllegalArgumentException.class,()->new BuildProgress(BuildProgress.Stage.INDEX,1000));
        assertThrows(IllegalArgumentException.class,()->new BuildProgress(BuildProgress.Stage.READY,990));
        assertTrue(BuildProgress.FAILED.stage().terminal());
        assertEquals(1000,BuildProgress.READY.permille());
    }
}
