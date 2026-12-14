package dev.expedition.bridge.client;

import com.google.gson.JsonParser;
import dev.expedition.bridge.domain.BuildProgress;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildCueTimelineTest {
    @Test void noClockBasedCompletionEvenWhenFinalSaveStalls() {
        var bar=new BuildCueTimeline(BuildProgress.START,0);
        bar.accept(BuildProgress.structure(true,5,10),4);
        assertEquals(0,bar.percent(4));
        assertTrue(bar.percent(6)>0 && bar.percent(6)<75);
        assertEquals(755,bar.value(8));
        bar.accept(BuildProgress.ROUTES,10);
        assertEquals(860,bar.value(80));
        bar.accept(BuildProgress.SAVING,81);
        assertEquals(99,bar.percent(1000));
        bar.accept(BuildProgress.READY,1001);
        assertEquals(100,bar.percent(1001));
        assertFalse(bar.expired(1040));
        assertTrue(bar.expired(1041));
    }

    @Test void earlySampleNeverOvertakesServerAndFailureClearsBar() {
        var bar=new BuildCueTimeline(BuildProgress.START,0);
        bar.accept(BuildProgress.room(1,2),1);
        var partial=bar.value(2);
        bar.accept(BuildProgress.room(2,2),2);
        assertEquals(partial,bar.value(2));
        assertEquals(900,bar.value(6));
        bar.accept(BuildProgress.FAILED,7);
        assertEquals(0,bar.percent(7));
        bar.accept(BuildProgress.START,9);
        assertEquals(BuildProgress.Stage.PREPARING,bar.stage());
        assertEquals(0,bar.percent(20));
    }

    @Test void lateJoinAndHeartbeatRetainPositionButLostTaskExpires() {
        var bar=new BuildCueTimeline(BuildProgress.index(1,2),100);
        assertEquals(935,bar.value(100));
        bar.accept(BuildProgress.index(1,2),140);
        assertFalse(bar.expired(259));
        assertTrue(bar.expired(260));
        assertEquals(9,Arrays.stream(NaturalEntryPlan.Type.values()).map(BuildCueTimeline::color).distinct().count());
    }

    @Test void bothLocalesAndTheTwoPixelLayersArePackaged() throws Exception {
        for(String language:List.of("zh_cn","en_us")) {
            try(var r=new InputStreamReader(resource("lang/"+language+".json"),StandardCharsets.UTF_8)) {
                var dict=JsonParser.parseReader(r).getAsJsonObject();
                for(var stage:BuildProgress.Stage.values()) {
                    var text=dict.get("build.expedition_bridge."+stage.name().toLowerCase(Locale.ROOT)).getAsString();
                    assertFalse(text.isBlank());
                }
            }
        }
        for(String file:List.of("loading/keystone","loading/filament","combat/spark")) {
            try(var in=resource("textures/"+file+".png")) {
                var img=ImageIO.read(in);
                assertEquals(16,img.getWidth());
                assertEquals(16,img.getHeight());
                assertTrue(img.getColorModel().hasAlpha());
                if(file.endsWith("filament"))assertNotEquals(img.getRGB(5,3),img.getRGB(5,11));
                else assertEquals(0,img.getRGB(0,0)>>>24);
            }
        }
    }

    private InputStream resource(String path) {
        return Objects.requireNonNull(getClass().getResourceAsStream("/assets/expedition_bridge/"+path),path);
    }
}
