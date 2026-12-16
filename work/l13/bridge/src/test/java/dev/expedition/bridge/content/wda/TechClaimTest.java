package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TechClaimTest {
    private static final String CAMP="dungeons_arise:merchant_campsite";
    private static final TechSupplies.Site SOURCE=new TechSupplies.Site(0,64,-7,
            "dungeons_arise:chests/merchant_campsite/merchant_campsite_supply");
    private static final TechSupplies.Award BASIC=new TechSupplies.Award(SOURCE,"create:cogwheel",1);
    private static final UUID ID=new UUID(9,73);

    private static PortalRecord build(UUID id,PortalKind kind,int tier,int pocket,String dimension) {
        var portal=new PortalRecord(id,kind,kind==PortalKind.EXPLORATION?tier:0,
                new PortalRecord.Site("minecraft:overworld",1,64,1),20261104);
        if(kind!=PortalKind.GOLD) {
            var spec=new DungeonSpec("expedition_bridge:merchant_campsite",DungeonSpec.Provider.WDA,
                    CAMP,Set.of(tier),1,new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.GRASS),2);
            portal.selectContent(new DungeonCatalog.Choice(tier,spec));
        }
        portal.reserve(CAMP,new PortalRecord.Destination(dimension,pocket,new BlockBounds(-10,0,-10,20,120,20),
                new PortalRecord.Site(dimension,1,64,1)));
        portal.generationStarted();
        return portal;
    }

    private static PortalRecord camp(){return build(ID,PortalKind.EXPLORATION,2,9,TechSupplies.DIMENSION);}
    private static CompoundTag issued(PortalRecord p) {
        var data=new CompoundTag();
        assertTrue(TechClaim.stamp(data,p,BASIC));
        assertFalse(TechClaim.stamp(data,p,BASIC));
        return data;
    }

    private static CompoundTag reload(CompoundTag data) throws IOException {
        var out=new ByteArrayOutputStream();NbtIo.writeCompressed(data,out);
        return NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
    }

    @Test void pinSurvivesSaveAndCannotRefillAfterAnotherSave() throws Exception {
        var p=camp();var data=issued(p);data.putString("Unrelated","untouched");
        var loaded=reload(data);
        assertEquals(ID,TechClaim.owner(loaded.getCompound(TechClaim.KEY)));
        var restored=camp();restored.generationComplete();
        assertEquals(BASIC,TechClaim.take(loaded,restored,SOURCE));
        assertEquals("untouched",loaded.getString("Unrelated"));
        assertFalse(loaded.contains(TechClaim.KEY));
        assertNull(TechClaim.take(reload(loaded),restored,SOURCE));
        assertFalse(TechClaim.stamp(loaded,restored,BASIC));
    }

    @Test void rejectWrongPortalPocketTierAndDimension() {
        for(var p:List.of(build(new UUID(8,1),PortalKind.EXPLORATION,2,9,TechSupplies.DIMENSION),
                build(ID,PortalKind.EXPLORATION,2,10,TechSupplies.DIMENSION),
                build(ID,PortalKind.EXPLORATION,4,9,TechSupplies.DIMENSION),
                build(ID,PortalKind.EXPLORATION,2,9,"minecraft:overworld"),
                build(ID,PortalKind.GOLD,2,9,TechSupplies.DIMENSION))) {
            p.generationComplete();
            var data=issued(camp());
            assertNull(TechClaim.take(data,p,SOURCE));assertFalse(data.contains(TechClaim.KEY));
        }
        var generating=camp();
        assertNull(TechClaim.take(issued(generating),generating,SOURCE));
        assertNull(TechClaim.take(issued(camp()),null,SOURCE));
    }

    @Test void unstableUsesPinnedTierNotZero() {
        var p=build(ID,PortalKind.UNSTABLE,4,9,TechSupplies.DIMENSION);
        var data=new CompoundTag();
        var award=new TechSupplies.Award(SOURCE,"create:electron_tube",1);
        assertTrue(TechClaim.stamp(data,p,award));
        assertFalse(TechClaim.stamp(new CompoundTag(),camp(),award));
        p.generationComplete();
        assertEquals(award,TechClaim.take(data,p,SOURCE));
    }

    @Test void movedOrRetargetedContainerAndMalformedDataFailClosed() {
        var p=camp();p.generationComplete();
        assertNull(TechClaim.take(issued(camp()),p,new TechSupplies.Site(1,64,-7,SOURCE.table())));
        assertNull(TechClaim.take(issued(camp()),p,new TechSupplies.Site(0,64,-7,SOURCE.table().replace("supply","tent"))));
        for(String key:List.of("Portal","Pocket","X","Y","Z","Table","Item","Tier","Count")) {
            var data=issued(camp());data.getCompound(TechClaim.KEY).remove(key);
            assertNull(TechClaim.take(data,p,SOURCE),key);
        }
        var data=issued(camp());data.getCompound(TechClaim.KEY).putString("Item","create:sturdy_sheet");
        assertNull(TechClaim.take(data,p,SOURCE));
    }

    @Test void nativeInventoryWinsEvenWhenFull() {
        assertEquals(-1,TechClaim.spareSlot(27,i->false));
        assertEquals(26,TechClaim.spareSlot(27,i->i==26));
        assertEquals(4,TechClaim.spareSlot(27,i->i==4 || i==5));
        var p=camp();var data=issued(p);p.generationComplete();
        assertNotNull(TechClaim.take(data,p,SOURCE));
        assertNull(TechClaim.take(data,p,SOURCE));
    }
}
