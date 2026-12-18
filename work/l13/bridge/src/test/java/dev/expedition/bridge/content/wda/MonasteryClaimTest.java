package dev.expedition.bridge.content.wda;

import com.google.gson.JsonParser;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.TechSupplies.*;
import dev.expedition.bridge.domain.MonasterySupplies.Reservation;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MonasteryClaimTest {
    private static final String TARGET=MonasterySupplies.TARGET;
    private static final String DIM=TechSupplies.DIMENSION;
    private static final String BASE="dungeons_arise:chests/monastery/monastery_";
    private static final Site SITE=new Site(3,70,9,BASE+"bridges");
    private static final Reservation RESERVED=new Reservation(new Award(SITE,"create:electron_tube",1),48*36);
    private static PortalRecord portal(int tier,int pocket,PortalKind kind) {
        var portal=new PortalRecord(new UUID(55,66),kind,kind==PortalKind.EXPLORATION?tier:0,
                new PortalRecord.Site("minecraft:overworld",1,64,1),58);
        if(kind!=PortalKind.GOLD) {
            var spec=new DungeonSpec("expedition_bridge:monastery",DungeonSpec.Provider.WDA,TARGET,Set.of(tier),
                    1,new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.GRASS),2);
            portal.selectContent(new DungeonCatalog.Choice(tier,spec));
        }
        portal.reserve(TARGET,new PortalRecord.Destination(DIM,pocket,new BlockBounds(-10,0,-10,20,120,20),
                new PortalRecord.Site(DIM,1,64,1)));
        portal.generationStarted();
        return portal;
    }
    private static PortalRecord build(){return portal(4,18,PortalKind.EXPLORATION);}
    private static CompoundTag issued() {
        var tag=new CompoundTag();
        tag.putString("foreign","preserved");
        assertTrue(TechClaim.reserve(tag,build(),RESERVED));
        return tag;
    }
    private static CompoundTag save(CompoundTag tag) throws IOException {
        var bytes=new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }

    @Test void replacementPriorityIsIsolatedToNewHighTierMonasteries() throws IOException {
        var data="/data/expedition_bridge/expedition_tech/";
        var legacy=TechSupplies.read(JsonParser.parseString(Files.readString(
                Path.of("../tech-loot/pilot-pack"+data+"pilot.json"))).getAsJsonObject());
        var profile=MonasterySupplies.read(JsonParser.parseString(Files.readString(
                Path.of("../loot-budget/monastery/pilot-pack"+data+"monastery.json"))).getAsJsonObject());
        var both=new TechSupplyPilot.Profiles(legacy,profile);
        var only=new TechSupplyPilot.Profiles(null,profile);
        for(int tier=1;tier<=5;tier++) {
            assertEquals(tier>=3,both.replaces(TARGET,tier));
            assertEquals(tier>=3,only.enabled(TARGET,tier));
            assertTrue(both.enabled(TARGET,tier));
            assertFalse(only.enabled("dungeons_arise:thornborn_towers",tier));
            assertFalse(both.replaces("dungeons_arise:merchant_campsite",tier));
            assertFalse(new TechSupplyPilot.Profiles(legacy,null).replaces(TARGET,tier));
        }
        assertFalse(new TechSupplyPilot.Profiles(null,null).enabled(TARGET,5));
    }

    @Test void preOpenSaveThenTwoOpensAndPostOpenSavePayOnlyOnce() throws Exception {
        var box=save(issued());
        var portal=build();
        assertEquals(portal.id(),TechClaim.owner(TechClaim.source(box)));
        assertFalse(TechClaim.reserve(box,portal,RESERVED));
        assertFalse(TechClaim.stamp(box,portal,RESERVED.award()));
        portal.generationComplete();
        assertEquals(RESERVED,TechClaim.redeem(box,portal,SITE));
        assertFalse(TechClaim.marked(box));
        assertNull(TechClaim.redeem(box,portal,SITE));
        assertNull(TechClaim.redeem(save(box),portal,SITE));
        assertFalse(TechClaim.reserve(box,portal,RESERVED));
        assertEquals("preserved",box.getString("foreign"));
    }

    @Test void serialServerOpensInEitherOrderAndFullBoxesNeverRedirectFunds() throws Exception {
        var other=new Site(5,70,9,BASE+"barrels");
        var cheap=new Reservation(new Award(other,"create:brass_sheet",1),15*36);
        for(boolean reverse:List.of(true,false)) {
            var p=build();
            var first=issued();var second=new CompoundTag();
            assertTrue(TechClaim.reserve(second,p,cheap));
            p.generationComplete();
            if(reverse)assertEquals(cheap,TechClaim.redeem(second,p,other));
            var quote=TechClaim.redeem(first,p,SITE);
            assertEquals("full",MonasterySupplies.settle(quote,27,i->"minecraft:bread",i->1).outcome());
            if(!reverse)assertEquals(cheap,TechClaim.redeem(second,p,other));
            assertNull(TechClaim.redeem(save(first),p,SITE));
            assertNull(TechClaim.redeem(save(second),p,other));
        }
    }

    @Test void mismatchesAndMalformedMarkersAreConsumedWithoutLegacyFallback() {
        var p=build();p.generationComplete();
        for(var other:List.of(new Site(4,70,9,SITE.table()),new Site(3,70,9,BASE+"barrels"),
                new Site(3,70,9,BASE+"map"))) {
            var box=issued();
            assertNull(TechClaim.redeem(box,p,other));
            assertFalse(TechClaim.marked(box));
        }
        for(var other:List.of(portal(4,19,PortalKind.EXPLORATION),portal(5,18,PortalKind.EXPLORATION))) {
            other.generationComplete();
            assertNull(TechClaim.redeem(issued(),other,SITE));
        }
        for(String key:List.of("Cost","Allowance",TechClaim.KEY)) {
            var box=issued();box.getCompound(TechClaim.MONASTERY).remove(key);
            assertNull(TechClaim.redeem(box,p,SITE));
        }
        var tooMuch=issued();
        tooMuch.getCompound(TechClaim.MONASTERY).putInt("Allowance",Integer.MAX_VALUE);
        assertNull(TechClaim.redeem(tooMuch,p,SITE));
        var both=issued();both.put(TechClaim.KEY,TechClaim.source(both).copy());
        assertNull(TechClaim.redeem(both,p,SITE));
        assertFalse(TechClaim.marked(both));
        assertNull(TechClaim.redeem(issued(),build(),SITE));
        assertNull(TechClaim.redeem(issued(),null,SITE));
    }

    @Test void unstableUsesPinnedTierAndGoldOrLowTiersCannotIssue() {
        var p=portal(4,18,PortalKind.UNSTABLE);var box=new CompoundTag();
        assertTrue(TechClaim.reserve(box,p,RESERVED));
        p.generationComplete();
        assertEquals(RESERVED,TechClaim.redeem(box,p,SITE));
        assertFalse(TechClaim.reserve(box,portal(0,18,PortalKind.GOLD),RESERVED));
        assertFalse(TechClaim.reserve(box,portal(2,18,PortalKind.EXPLORATION),RESERVED));
        assertFalse(TechClaim.reserve(box,build(),new Reservation(RESERVED.award(),2)));
    }
}
