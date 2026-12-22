package dev.expedition.bridge.city;

import com.google.gson.Gson;
import dev.expedition.bridge.portal.EntranceInspection;
import static dev.expedition.bridge.portal.EntranceInspection.State.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkylineReportTest {
    private static SkylineReport fixture(boolean preset,boolean end) {
        var context=new SkylineReport.Run(new UUID(0,preset?1:2),new UUID(0,3),end?620:20,
                end?-2:0,end?4:0,8,6,false,1);
        int total=end?140:30,tail=preset?6:9;
        var timing=new CityTiming.Sample("OK",total,Math.min(100,total),3.5,tail,12);
        var tower=new SkylineReport.Tower(-24,72,119,8,"test:paired","CRIMSON","PREVIEW",null,null,null);
        var spot=new RoofSite.Spot(-25,119,71,3);
        boolean here=end&&preset;
        return new SkylineReport(2,preset?Skyline.NAME:"default",false,timing,here?List.of(tower):List.of(),
                0,here?"TOWER":preset?"NOT_TOWER":"OTHER_PROFILE",here?tower:null,here?spot:null,
                here?new RoofSite.Survey(spot,RoofSite.Result.READY,1,2,1):null,new RoofCoverage.Stats(0,0,0),
                48,here,context,here?new SkylineReport.Geometry(-3,4,2,1,71,8,null):null,null);
    }
    @Test void ledgerAloneNeverProvesAPhysicalDoorOrItsRemoval(){
        assertEquals(RoofAudit.INTACT,RoofAudit.classify(false,new EntranceInspection(INTACT,true,true)));
        assertEquals(RoofAudit.WRONG_TARGET,RoofAudit.classify(false,new EntranceInspection(WRONG_TARGET,true,true)));
        assertEquals(RoofAudit.NO_RIFT,RoofAudit.classify(false,new EntranceInspection(NO_RIFT,true,false)));
        assertEquals(RoofAudit.BROKEN_HALVES,RoofAudit.classify(false,new EntranceInspection(LOWER_ONLY,true,true)));
        assertEquals(RoofAudit.CLOSED_REMNANT,RoofAudit.classify(true,new EntranceInspection(MISMATCH,true,false)));
        assertEquals(RoofAudit.CLOSED_REMNANT,RoofAudit.classify(true,new EntranceInspection(MISMATCH,false,true)));
        assertEquals(RoofAudit.CLOSED_CLEAR,RoofAudit.classify(true,new EntranceInspection(CLEAR,false,false)));
        assertEquals(RoofAudit.UNLOADED,RoofAudit.classify(true,new EntranceInspection(UNLOADED,false,false)));
    }
    static void samples(Path dir) throws Exception {
        for(boolean preset:List.of(false,true))for(boolean end:List.of(false,true)){
            var name="sky-"+(preset?"survival":"default")+(end?"-end":"-start")+".json";
            Files.writeString(dir.resolve(name),new Gson().toJson(fixture(preset,end)));
        }
    }
    @Test void fieldReaderGetsSameSchemaAsTheLiveCommand(){
        var gson=new Gson();
        for(boolean preset:List.of(false,true))for(boolean end:List.of(false,true)){
            var sample=fixture(preset,end);var text=gson.toJson(sample);
            assertEquals(sample,gson.fromJson(text,SkylineReport.class));
            assertFalse(text.contains("playerName"));assertFalse(text.contains("\"seed\""));
        }
        assertTrue(fixture(true,true).label().contains("候选位置可用"));
    }
}
