package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.BuildingDiscovery.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.domain.EngineerLoot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.*;

class CompactLootTest {
    @Test void compactBlocksRequireExactRootAndHost(){
        for(var kind:List.of("hopper","dropper")){
            assertEquals(kind.equals("hopper")?5:9,EngineerLoot.slots(kind));
            assertEquals(kind,NaturalBuildings.packedKind("minecraft:"+kind));
            var n=new CompoundTag();n.putString("LootTable",HOUSE);n.putLong("LootTableSeed",5123L);
            var stamps=new ArrayList<Stamp>();
            NaturalBuildings.block(stamps,OVER,new BlockPos(2,3,-4),kind,n);
            assertEquals(1,stamps.size());assertEquals("village",stamps.get(0).family());
            assertEquals(5123,stamps.get(0).site().seed());
            assertNull(EngineerLoot.rule("minecraft:the_nether",HOUSE,kind));
            for(String table:List.of(EngineerLoot.ROOT,RoomOrigin.ROOT,V+"abandoned_mineshaft",
                    V+"jungle_temple_dispenser","minecraft:archaeology/ocean_ruin_warm"))
                assertNull(EngineerLoot.rule(OVER,table,kind));
        }
        assertNull(EngineerLoot.rule(OVER,HOUSE,"dispenser"));
        assertEquals("unsupported",NaturalBuildings.packedKind("test:hopper"));
        assertEquals(-1,EngineerLoot.slots("unsupported"));
    }
    @Test void compactAndOrdinaryBoxesKeepOneBudgetAndNoDuplicateDebitAcrossRestart(){
        var list=new ArrayList<Member>();
        int i=0;
        for(var kind:List.of("hopper","dropper","chest","trapped","barrel","crate","reinforced")){
            String root=EngineerLoot.crate(kind)?EngineerLoot.ROOT:HOUSE;
            var pos=new BlockPos((i++-3)*16,65,-4);
            list.add(new Member(new Site(OVER,"b:"+pos.asLong(),kind,root,i),0));
        }
        for(var mode:Mode.values()){
            var ledger=new ExteriorLedger();
            var g=ledger.enroll(VILLAGE,list,mode,"0abcdef012345678");
            int spent=0;
            var budget=g.limits;
            for(int k=0;k<list.size();k++){
                var e=g.entries.get(k);
                var decision=open(ledger,e,List.of(GOLD));
                ledger.finish(e,decision.plan().kept36());
                spent+=decision.plan().kept36();
                ledger=restart(ledger);g=ledger.pools.get(VILLAGE);
                assertEquals(budget,g.limits);
                assertFalse(ledger.get(e.site.key()).ready(e.site,e.ticket));
                var reloaded=ledger;
                assertThrows(IllegalArgumentException.class,()->reloaded.enroll(VILLAGE,list,mode));
                assertTrue(spent+g.entries.stream().filter(r->r.ready(r.site,r.ticket))
                        .mapToInt(r->r.share.base36()).sum()<=budget.cap36());
            }
        }
    }
    @Test void nativeOnlyRootsDoNotConsumeAnySharesAndAreFilteredAndDeduplicated(){
        var d=run();var all=List.of(NativeSource.values());
        assertEquals(7,all.size());
        assertEquals(NativeSource.TRAIL_RARE,NativeSource.of("minecraft:brushable_block","minecraft:archaeology/trail_ruins_rare"));
        assertEquals(NativeSource.TEMPLE,NativeSource.of("minecraft:dispenser",V+"jungle_temple_dispenser"));
        assertNull(NativeSource.of("minecraft:dropper",V+"jungle_temple_dispenser"));
        assertNull(NativeSource.of("minecraft:brushable_block",HOUSE));
        d.capture(1,List.of(),0,all);d.capture(1,List.of(),10,all);
        var restored=BuildingDiscovery.restore(d.checkpoint());
        var side=restored.report().getAsJsonObject("batch").getAsJsonObject("nativeOnly");
        for(var source:all)assertEquals(1,side.get(source.name()).getAsInt());
        assertEquals(0,count(restored,"sites"));assertEquals(0,count(restored,"groups"));
        var ocean=new BuildingDiscovery(OVER,Mode.SURVEY,"ocean");
        ocean.capture(2,List.of(),0,all);
        assertEquals(Set.of("OCEAN_COLD","OCEAN_WARM"),
            ocean.report().getAsJsonObject("batch").getAsJsonObject("nativeOnly").keySet());
        var bad=ocean.checkpoint();bad.putInt("Native_WELL",2);
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(bad));
    }
}
