package dev.expedition.bridge.client;

import com.google.gson.JsonParser;
import dev.expedition.bridge.portal.CombatCue;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.portal.CombatCue.*;

class CueTimelineTest {
    private static CombatCue armor(int pool) {
        return new CombatCue(false,false,false,null,pool,Stage.NONE,Stage.NONE,false,false);
    }
    @Test void breakOutlivesEmptyPacketThenExpiresWithoutReplaying() {
        var fx=new CueTimeline();
        fx.update(armor(100),0,10);
        fx.update(armor(60),ABSORB,20);
        assertEquals(1f,fx.flash(20));
        assertEquals(0f,fx.flash(28));
        fx.update(EMPTY,BREAK,30);
        assertTrue(fx.badges().isEmpty());
        assertEquals(0f,fx.shatter(30));
        assertFalse(fx.finished(45.99));
        assertTrue(fx.finished(46));
        var fresh=new CueTimeline();
        fresh.update(EMPTY,BREAK,50);
        assertTrue(fresh.finished(50));
        fx.update(armor(100),0,51);
        assertEquals(1f,fx.shatter(51));
    }

    @Test void woundedToughMobDoesNotPulseOnReload() {
        var fresh=new CueTimeline();
        var half=new CombatCue(false,false,false,null,0,Stage.NONE,Stage.NONE,true,true);
        var full=new CombatCue(false,false,false,null,0,Stage.NONE,Stage.NONE,true,false);
        fresh.update(half,0,1);
        assertEquals(0f,fresh.heart(1));
        fresh.update(full,0,10);
        fresh.update(half,0,20);
        assertEquals(1f,fresh.heart(20));
        assertEquals(0f,fresh.heart(32));
    }

    @Test void consumedFrenzyHidesAndStrikeImpactIsIndependentOfTheNextCharge() {
        var fx=new CueTimeline();
        fx.update(new CombatCue(false,false,false,null,0,Stage.ACTIVE,Stage.ACTIVE,false,false),0,0);
        assertEquals(List.of("raging","armed"),fx.badges().stream().map(CueTimeline.Badge::label).toList());
        fx.update(new CombatCue(false,false,false,null,0,Stage.SPENT,Stage.WARNING,false,false),STRIKE,5);
        assertEquals(List.of("charging"),fx.badges().stream().map(CueTimeline.Badge::label).toList());
        assertEquals(1f,fx.strike(5));
        assertEquals(0f,fx.strike(14));
        fx.update(new CombatCue(false,false,false,null,0,Stage.SPENT,Stage.NONE,false,false),0,16);
        assertTrue(fx.finished(16));
    }

    private static CombatCue pair(UUID id) {
        return new CombatCue(false,false,false,null,0,Stage.NONE,Stage.NONE,false,false,true,id,true,List.of());
    }
    @Test void transferRequiresAnEstablishedPairAndClearsOnSeparationOrRelink() {
        var fx=new CueTimeline();
        var both=pair(UUID.randomUUID());
        fx.update(both,SHARE|ADAPT,1);
        assertEquals(1f,fx.transfer(1));
        assertEquals(0f,fx.crystal(1));
        assertEquals(List.of("symbiosis","adaptation"),fx.badges().stream().map(CueTimeline.Badge::label).toList());
        fx.update(both,SHARE|ADAPT,2);
        assertEquals(.5f,fx.transfer(7));
        assertEquals(.5f,fx.crystal(7));
        fx.update(pair(null),SHARE,8);
        assertEquals("unlinked",fx.badges().get(0).label());
        assertEquals(1f,fx.transfer(8));
        fx.update(both,SHARE,9);
        assertEquals(1f,fx.transfer(9));
        fx.update(both,SHARE,10);
        fx.update(pair(UUID.randomUUID()),SHARE,11);
        assertEquals(1f,fx.transfer(11));
        fx.update(EMPTY,0,12);
        assertTrue(fx.finished(12));
        assertEquals(0f,fx.crystal(12));
    }

    @Test void eachBadgeHasBothTranslationsAndAllImagesUseTheExpectedPixelGrid() throws Exception {
        var labels=new HashSet<String>();
        var fx=new CueTimeline();
        for(var stage:Stage.values())for(boolean active:List.of(true,false)) {
            fx.update(new CombatCue(true,active,true,active?UUID.randomUUID():null,50,stage,stage,true,false),0,0);
            for(var b:fx.badges())labels.add(b.label());
        }
        for(var cue:List.of(pair(null),pair(UUID.randomUUID()))) {
            fx.update(cue,0,1);
            for(var b:fx.badges())labels.add(b.label());
        }
        assertEquals(15,labels.size());
        for(String lang:List.of("en_us","zh_cn")) {
            try(var r=new InputStreamReader(resource("lang/"+lang+".json"),StandardCharsets.UTF_8)) {
                var dict=JsonParser.parseReader(r).getAsJsonObject();
                for(var s:School.values()) {
                    var k="cue.expedition_bridge.resist."+s.name().toLowerCase(Locale.ROOT);
                    assertTrue(dict.get(k).getAsString().endsWith(" %s%%"));
                }
                for(String l:labels) {
                    String text=dict.get("cue.expedition_bridge."+l).getAsString();
                    assertFalse(text.isBlank());
                    assertEquals(l.equals("armor"),text.contains("%s%%"));
                }
            }
        }
        var known=new HashSet<Integer>();
        for(var icon:CueTimeline.Icon.values()) {
            try(var in=resource("textures/combat/"+icon.name().toLowerCase(Locale.ROOT)+".png")) {
                var img=ImageIO.read(in);
                assertEquals(16,img.getWidth());assertEquals(16,img.getHeight());
                assertTrue(img.getColorModel().hasAlpha());
                var pixels=img.getRGB(0,0,16,16,null,0,16);
                assertTrue(known.add(Arrays.hashCode(pixels)));
                assertTrue(Arrays.stream(pixels).anyMatch(c->c>>>24==255));
                if(icon!=CueTimeline.Icon.PIXEL)assertTrue(Arrays.stream(pixels).anyMatch(c->c>>>24==0));
            }
        }
    }
    private InputStream resource(String path) {
        return Objects.requireNonNull(getClass().getResourceAsStream("/assets/expedition_bridge/"+path),path);
    }
}
