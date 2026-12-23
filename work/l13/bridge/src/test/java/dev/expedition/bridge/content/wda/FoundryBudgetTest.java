package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static org.junit.jupiter.api.Assertions.*;

class FoundryBudgetTest {
    static final String ROOT=FoundryBudget.ROOT, GROUP="vanilla/dungeons_arise:foundry/4/-8";
    static final List<String> TYPES=List.of("treasure","chains","lava_pit","normal","passage_normal","passage_exterior");
    static Member member(int i){
        return new Member(new Site("minecraft:overworld","b:"+i,"chest",ROOT+TYPES.get(i%6),i),0);
    }
    static Row line(String id,int n){
        String name="minecraft:"+id;
        return new Row(name,n,FoundryBudget.floor(name),Source.BASE,-1,0);
    }
    @Test void exactStartTableHostAndBuildingAreMandatory(){
        for(String suffix:TYPES){
            String table=ROOT+suffix;
            var r=ExteriorStructure.vanilla(table);
            assertEquals(5,r.grade());
            assertTrue(ExteriorStructure.matches(r,FoundryBudget.START));
            assertTrue(ExteriorStructure.observedStart("foundry",FoundryBudget.START));
            assertFalse(ExteriorStructure.matches(r,"minecraft:bastion_remnant"));
            assertNull(ExteriorBudget.find("minecraft:the_nether",table,false));
            assertNull(ExteriorBudget.find("minecraft:overworld",table,true));
            assertNull(ExteriorStructure.vanilla(table+"_copy"));
        }
        var ledger=new ExteriorLedger();
        assertThrows(IllegalArgumentException.class,()->ledger.arm(member(0).site(),Mode.SETTLE));
        assertThrows(IllegalArgumentException.class,()->ledger.enroll("vanilla/minecraft:bastion_remnant/4/-8",List.of(member(1)),Mode.SETTLE));
    }
    @Test void realPoolSaturatesOnceAcrossReverseOpensAndRestarts(){
        for(boolean reverse:List.of(false,true)){
            var ledger=new ExteriorLedger();
            var members=new ArrayList<Member>();
            for(int i=0;i<24;i++)members.add(member(i));
            var pool=ledger.enroll(GROUP,members,Mode.SETTLE,null,Map.of(),FoundryBudget.Stock.EMPTY);
            assertEquals(480*36,pool.limits.cap36());
            var held=pool.entries.stream().map(e->e.foundry).toList();
            assertEquals(4,held.stream().mapToInt(FoundryBudget.Quota::fragments).sum());
            assertEquals(9,held.stream().mapToInt(FoundryBudget.Quota::diamonds).sum());
            int paid=0,metal=0,stones=0;
            for(int i=0;i<24;i++){
                if(i%7==2){
                    ledger=restart(ledger);pool=ledger.pools.get(GROUP);
                    assertEquals(held,pool.entries.stream().map(e->e.foundry).toList());
                }
                var e=pool.entries.get(reverse?23-i:i);
                var room=pool.available(e);
                var rows=List.of(line("diamond_block",3),line("diamond",64),line("ancient_debris",64),
                        line("netherite_scrap",16),line("netherite_ingot",10),line("gold_nugget",36));
                var r=ExteriorStructure.foundry(e.risk,room.total(),room.dynamic(),rows,e.foundry,Set.of());
                int[] k=r.plan().keep();
                stones+=9*k[0]+k[1];metal+=k[2]+k[3]+4*k[4];paid+=r.plan().kept36();
                assertTrue(ledger.hold(e.site,e.ticket,room,r,0,true));
                ledger.finish(e,r.plan().kept36(),0);
            }
            assertTrue(metal>0&&metal<=4);assertTrue(stones>0&&stones<=9);
            assertTrue(paid<=480*36);
            assertEquals(24,restart(ledger).pools.get(GROUP).entries.size());
        }
    }
    @Test void onlyActualPiecesAreChargedAndRepeatPiecesCountTwice(){
        String head="dungeons_arise:foundry/foundry_";
        String passage=head+"passage_5_straight_debris";
        var stock=FoundryStock.count(List.of(passage,passage,head+"corridor_4_door"));
        assertEquals(new FoundryBudget.Stock(12,2,8),stock);
        assertNull(FoundryStock.count(List.of("other:foundry")));
        var ledger=new ExteriorLedger();
        var group=List.of(member(0),member(1),member(2),member(3));
        assertThrows(IllegalArgumentException.class,()->ledger.enroll(GROUP,group,Mode.SETTLE));
        var p=ledger.enroll(GROUP,group,Mode.SETTLE,null,Map.of(),stock);
        int nominal=ExteriorStructure.limits(p.entries.stream().map(e->e.risk).toList()).cap36();
        assertEquals(Math.max(0,nominal-stock.units()),p.limits.cap36());
        var loaded=restart(ledger).pools.get(GROUP);
        assertEquals(p.limits,loaded.limits);
        for(var e:loaded.entries){
            assertEquals(stock,e.foundryStock);
            assertEquals(0,e.foundry.fragments());
        }
        var data=ledger.save(new net.minecraft.nbt.CompoundTag());
        data.getList("Entries",10).getCompound(0).remove("FoundryStockV1");
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(data));
    }
    @Test void dynamicAndCompressedRowsCannotBypassTheNativeAllocation(){
        var risk=ExteriorStructure.vanilla(ROOT+"treasure");
        var list=List.of(new Row("minecraft:diamond",1,0,Source.EXTRA,0,360),line("diamond",6),
                line("netherite_block",1),line("netherite_ingot",2),line("ancient_debris",4));
        var r=ExteriorStructure.foundry(risk,risk.limit36(),risk.dynamic36(),list,new FoundryBudget.Quota(4,6),Set.of());
        assertArrayEquals(new int[]{0,6,0,1,0},r.plan().keep());
        assertEquals(1,r.refused());
        assertThrows(IllegalArgumentException.class,()->ExteriorStructure.foundry(risk,360,0,
                List.of(new Row("minecraft:diamond",2,0,Source.BASE,-1,0)),new FoundryBudget.Quota(1,1),Set.of()));
    }
}
