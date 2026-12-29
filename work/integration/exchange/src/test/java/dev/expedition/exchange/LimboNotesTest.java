package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class LimboNotesTest {
    // Deliberately narrow layout estimate. Check physical books in the next client pass.
    static void page(String page){
        assertTrue(Arrays.stream(page.split("\\n",-1)).mapToInt(line->Math.max(1,(line.length()+9)/10)).sum()<=14,page);
    }
    @Test void bookFitsWithIconsRelicAndInstructions(){
        for(var k:LimboSurvey.Kind.values())
            page(k.name+"  □\n\n"+LimboNotes.entry(k)+"\n\n□ "+k.relic+"\n"+k.power+"。");
        page(LimboNotes.KNOCK);page(LimboNotes.FACE);page(LimboNotes.LAST);
        assertTrue(LimboNotes.TITLE.length()<32);
        assertTrue(LimboNotes.KNOCK.startsWith(LimboTide.Kind.KNOCK.creature+"\n"));
        assertTrue(LimboNotes.FACE.startsWith(LimboTide.Kind.MIRROR.creature+"\n"));
    }
    @Test void namesAndChaptersDoNotReassignRewardsOrPositions(){
        var data=new CompoundTag();
        assertEquals("expedition_exchange:limbo_folio",LimboSurvey.KEY);
        assertEquals("expedition_exchange:limbo_archive",LimboArchive.KEY);
        int bit=1;
        for(var k:LimboSurvey.Kind.values()){
            assertEquals(bit,k.bit);bit*=2;
            assertTrue(LimboSurvey.record(data,k));
        }
        assertTrue(LimboSurvey.complete(LimboSurvey.read(data)));
        assertFalse(LimboSurvey.complete(-1));
        var titles=new HashSet<String>();
        bit=1;
        for(var site:LimboArchive.Site.values()){
            assertEquals(bit,site.bit);bit*=2;
            assertTrue(titles.add(site.title));
            assertTrue(site.story.contains("我") && !site.rule.isBlank());
            assertTrue(LimboArchive.record(data,site));
        }
        var original=data.copy();
        assertEquals(31,LimboArchive.read(data));
        assertTrue(LimboSurvey.complete(LimboSurvey.read(data)));
        for(var site:LimboArchive.Site.values())assertTrue(site.found(LimboArchive.read(data)));
        assertEquals(original,data);
    }
}
