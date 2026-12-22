package dev.expedition.bridge.city;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.city.CityPlan.*;
import static dev.expedition.bridge.city.CityRoom.*;
import static dev.expedition.bridge.city.CityRecognitionTest.*;
import static org.junit.jupiter.api.Assertions.*;

class CitySurveyTest {
    static final String OVER="minecraft:overworld";
    static final class Grid implements CitySurvey.Source {
        final TestRoom room=new TestRoom();
        final Set<Cell> reads=new HashSet<>();
        int views;
        Sample focus=new Sample(Status.OK,tower());
        public Sample sample(int x,int z) {
            assertTrue(reads.add(new Cell(x,z)),"Repeated chunk lookup");
            if(x==-1&&z==4)return focus;
            return Sample.miss(Status.UNLOADED);
        }
        public View view(){
            views++;
            return new View(){
                public Tile read(int x,int z){return room.read(x+2,z-65);}
                public boolean enemyInside(Map<Cell,Integer> cells){
                    assertTrue(cells.containsKey(new Cell(-1,65)));assertTrue(cells.containsKey(new Cell(0,65)));
                    return room.enemy;
                }
            };
        }
        CitySurvey.Report run(boolean map) {
            return CitySurvey.evaluate(OVER,-2,72,65,true,map,this);
        }
    }
    @Test void nineBoundedColumnsOnlyOneRoomAndCrossChunkFootprint() {
        var g=new Grid();var result=g.run(true);
        assertEquals(9,g.reads.size());assertEquals(1,g.views);
        assertEquals(8,result.neighbours().size());
        assertTrue(result.neighbours().stream().allMatch(row->row.status()==Status.UNLOADED));
        assertEquals(0,result.focus().floor());assertEquals(-1,result.focus().chunkX());
        assertEquals(Priority.LIVING,result.priority());
        assertTrue(CityCommands.label(result).contains("生活区"));
        assertFalse(result.gameplayChanged());assertFalse(result.runtimeAcceptancePassed());
        var json=new Gson();assertEquals(result,json.fromJson(json.toJson(result),CitySurvey.Report.class));
        var single=new Grid();var point=single.run(false);
        assertEquals(1,single.reads.size());assertEquals(0,point.neighbours().size());
        assertEquals(result.room(),point.room());
    }
    @Test void exclusionDoesNotEvenTouchProviderOrTerrain() {
        for(String dim:List.of("dimdoors:limbo","dimdoors:dungeon_pockets","minecraft:the_end","minecraft:the_nether")){
            var result=CitySurvey.evaluate(dim,0,64,0,true,true,null);
            assertEquals(Priority.OUT_OF_SCOPE,result.priority());
            assertEquals(Status.EXCLUDED,result.focus().status());assertEquals(Result.NONE,result.room());
        }
        assertEquals(Status.OUT_OF_BOUNDS,CitySurvey.evaluate(OVER,0,9999,0,false,true,null).focus().status());
    }
    @Test void missingProfileAndWrongCoordinatesNeverFallBackToOrigin() {
        for(var sample:List.of(Sample.miss(Status.NO_PROFILE),Sample.miss(Status.NO_API),Sample.miss(Status.UNLOADED),
                new Sample(Status.OK,new Column(0,0,true,71,0,0,null,null,Ground.STREET,null,null,null,null,null)))) {
            var g=new Grid();g.focus=sample;
            var r=g.run(true);assertEquals(0,g.views);assertEquals(1,g.reads.size());
            assertEquals(Priority.UNKNOWN,r.priority());assertTrue(r.neighbours().isEmpty());
        }
    }
    @Test void aboveTheRoofOrBelowTheCellarIsNotACityInterior() {
        for(int y:List.of(-55,58,101,200)){
            var g=new Grid();
            var r=CitySurvey.evaluate("lostcities:lostcity",-2,y,65,true,false,g);
            assertEquals(Priority.OUT_OF_SCOPE,r.priority());assertEquals(0,g.views);
        }
    }
    @Test void cityOpenIsNotASynonymForAStreet() throws Exception {
        assertEquals(Ground.PARK,CityMetadata.surface("PARK",true));
        assertEquals(Ground.UNKNOWN,CityMetadata.surface(null,true));
        assertEquals(Ground.UNKNOWN,CityMetadata.surface("OTHER",true));
        assertEquals(Ground.OPEN,CityMetadata.surface("NORMAL",false));
        assertEquals(Ground.STREET,CityMetadata.surface("NORMAL",true));
        assertEquals(Ground.STREET,CityMetadata.surface("FULL",true));
        assertNull(CityMetadata.transit(71,2,-1,true));
        assertEquals(53,CityMetadata.transit(71,2,-1,false));
        assertEquals(59,CityMetadata.transit(71,2,0,true));
        assertEquals(Status.INCOMPATIBLE,CityMetadata.decode(new Object(),0,0).status());
    }
    @Test void furnitureCannotSealAnOpeningIntoAnotherRoom(){
        var g=new Grid();
        g.room.work=false;
        g.room.edits.put(new Cell(4,2),new Tile(Kind.FURNITURE,10,4,false));
        g.room.set(5,2,Kind.NO_ROOF);
        assertEquals(State.OPEN,g.run(false).room().state());
        var r=new TestRoom();r.work=false;
        r.edits.put(new Cell(3,2),new Tile(Kind.FURNITURE,10,4,false));
        assertEquals(State.LIVING,r.run().state());
        assertEquals(State.UNKNOWN,scan(3,2,r).state());
    }
    /** Java report samples for the independent field reader. */
    public static void main(String[] args) throws Exception {
        var dir=Files.createDirectories(Path.of(args[0]));
        CityTraceTest.writeSamples(dir);
        SkylineReportTest.samples(dir);
        for(String phase:List.of("dark","lit","occupied","living","reload","street","excluded")) {
            var g=new Grid();
            if(phase.equals("dark"))g.room.light=0;
            if(phase.equals("lit"))g.room.bed=false;
            if(phase.equals("occupied"))g.room.enemy=true;
            if(phase.equals("street")){
                g.focus=new Sample(Status.OK,open(Ground.STREET));
                g.room.set(0,0,Kind.NO_ROOF);
            }
            var report=phase.equals("excluded")?CitySurvey.evaluate("dimdoors:dungeon_pockets",-2,72,65,true,true,g):g.run(true);
            Files.writeString(dir.resolve(phase+".json"),new Gson().toJson(report));
        }
    }
}
