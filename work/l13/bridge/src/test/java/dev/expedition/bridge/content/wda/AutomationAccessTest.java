package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.HopperTrace.*;

class AutomationAccessTest {
    static final BlockBounds AREA=new BlockBounds(-10,-10,-10,10,10,10);
    static final BlockPos ORIGIN=BlockPos.ZERO;
    static final Node H=new Node("minecraft:hopper",Direction.EAST,false,1,false,-1);
    static final Node AIR=new Node("minecraft:air",null,false,-1,false,-1);
    @Test void deferredOperationsAreCountedByPathWithoutRewritingPriorReports() {
        var r=new dev.expedition.bridge.diagnostics.WdaBuildReport(ID,"dungeons_arise:bandit_towers",0,0);
        var before=r.snapshot(1).getAsJsonObject("deferredInventoryCalls");
        for(var reason:dev.expedition.bridge.diagnostics.WdaBuildReport.Delay.values())
            for(int i=0;i<=reason.ordinal();i++)r.deferred(reason);
        var after=r.snapshot(2).getAsJsonObject("deferredInventoryCalls");
        assertEquals(0,count(before,"hopper_tick"));
        assertEquals(1,count(after,"open"));assertEquals(2,count(after,"hopper_tick"));
        assertEquals(3,count(after,"hopper_pickup"));assertEquals(4,count(after,"insert"));
        assertEquals(5,count(after,"extract"));
    }
    static int count(JsonObject o,String key){return o.get(key).getAsInt();}
    @Test void halfBoxIdentityAndAccessSurviveAnAutomaticThenPlayerOpening() throws Exception {
        var p=build(ID,3,2,PortalKind.EXPLORATION);var a=new GemLedger.Account(p,SHARED);
        var pair=new TechSupplies.Site(2,70,3,"dungeons_arise:chests/bandit_towers/bandit_towers_normal");
        assertTrue(a.stamp(p,site(1),23,new CompoundTag()));assertTrue(a.stamp(p,pair,7,new CompoundTag()));
        a.expectPeer(site(1),new GemLedger.Position(pair));a.expectPeer(pair,new GemLedger.Position(site(1)));
        var l=new GemLedger();assertTrue(l.register(a));p.generationComplete();
        var pending=l.snapshot(p).getAsJsonObject("access");
        assertEquals(1,count(pending,"signedPairs"));assertEquals(2,pending.getAsJsonArray("pendingExamples").size());
        assertFalse(l.pending(p,site(1),7,ID));
        assertTrue(l.pending(p,site(1),23,ID));
        assertNull(l.open(p,site(1),7,ID,0));
        var first=l.open(p,site(1),23,ID,0);
        assertFalse(l.pending(p,site(1),23,ID));
        assertTrue(l.pending(p,pair,7,ID));
        first.accessed(false);first.accessed(true);
        var goods=first.hold(List.of(new BuildingBudget.Line(BuildingBudget.quote(3,"minecraft:iron_ingot",0,false,null),12)));
        assertTrue(goods.held().units()>0);first.finish(false,goods.held());
        var copy=GemLedger.load(round(l.save(new CompoundTag())));
        var before=copy.snapshot(p);var access=before.getAsJsonObject("access");
        assertEquals(1,count(access,"oneUsed"));assertEquals(1,count(access,"noPlayer"));
        var duplicate=copy.open(p,site(1),23,ID,6);duplicate.accessed(true);
        assertEquals(GemBudget.Decision.REPLAY,duplicate.decision);assertEquals(before,copy.snapshot(p));
        var second=copy.open(p,pair,7,ID,4);second.accessed(true);
        second.finish(true,second.hold(List.of()).held());
        var both=GemLedger.load(round(copy.save(new CompoundTag()))).snapshot(p);
        assertEquals(1,count(both.getAsJsonObject("access"),"bothUsed"));
        assertEquals(1,count(both.getAsJsonObject("access"),"player"));
        assertEquals(1,count(both.getAsJsonObject("access"),"noPlayer"));
        assertEquals(4,count(both,"gemDebits"));assertEquals(goods.held().units(),count(both,"goods36"));
    }
    @Test void unpairedNeighbourAndLegacyFillsStayUnconfirmed() throws Exception {
        var p=build(ID,3,2,PortalKind.EXPLORATION);var a=new GemLedger.Account(p,SHARED);
        assertTrue(a.stamp(p,site(1),0,new CompoundTag()));
        assertThrows(IllegalArgumentException.class,()->a.expectPeer(site(1),new GemLedger.Position(site(3))));
        a.expectPeer(site(1),new GemLedger.Position(site(2)));
        var l=new GemLedger();assertTrue(l.register(a));p.generationComplete();
        var n=round(l.save(new CompoundTag()));var site=n.getList("Accounts",10).getCompound(0).getList("Sites",10).getCompound(0);
        site.putString("Access","PLAYER");assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        site.remove("Access");site.putIntArray("Peer",new int[]{50,70,3});
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        l.open(p,site(1),0,ID,0).finish(false);
        var data=GemLedger.load(round(l.save(new CompoundTag()))).snapshot(p).getAsJsonObject("access");
        assertEquals(1,count(data,"unknown"));assertEquals(1,count(data,"unpairedHalves"));
        assertEquals(0,count(data,"signedPairs"));
    }
    @Test void hopperInventoryMetadataDoesNotUnpackAnUnresolvedTable() {
        var saved=new CompoundTag();var items=new ListTag();var stack=new CompoundTag();
        stack.putString("id","minecraft:diamond");stack.putByte("Count",(byte)1);items.add(stack);saved.put("Items",items);
        assertEquals(1,diamonds(saved));saved.putString("LootTable",ROOT);assertEquals(-1,diamonds(saved));
    }
    @Test void poweredWindmillReportsItsReaderAndDestinationWithoutAssumingTransfer() {
        var fixture=Map.of(ORIGIN,H,ORIGIN.east(),H,ORIGIN.north(),new Node("minecraft:comparator",Direction.SOUTH,false,-1,false,1),
            ORIGIN.east(2),new Node("minecraft:dispenser",null,false,0,false,-1));
        var data=trace(ORIGIN,AREA,p->fixture.getOrDefault(p,AIR));
        assertEquals("target",data.get("stop").getAsString());
        var path=data.getAsJsonArray("path");assertEquals(3,path.size());
        var first=path.get(0).getAsJsonObject();assertFalse(first.get("enabled").getAsBoolean());
        assertEquals(1,count(first.getAsJsonArray("readers").get(0).getAsJsonObject(),"signal"));
        assertEquals("minecraft:dispenser",path.get(2).getAsJsonObject().get("id").getAsString());
    }
    @Test void airshipComparatorDoesNotReadTheDiamondHopper() {
        var fixture=Map.of(ORIGIN,new Node("minecraft:hopper",Direction.DOWN,true,1,false,-1),
                ORIGIN.below(),new Node("minecraft:smooth_quartz",null,false,-1,false,-1),ORIGIN.west(),H,
                ORIGIN.west(2),new Node("minecraft:comparator",Direction.EAST,false,-1,false,0));
        var row=trace(ORIGIN,AREA,p->fixture.getOrDefault(p,AIR)).getAsJsonArray("path").get(0).getAsJsonObject();
        assertEquals(0,row.getAsJsonArray("readers").size());assertEquals(1,row.getAsJsonArray("inputs").size());
    }
    @Test void noCrossPocketReadsAndNoInfiniteLoops() {
        assertEquals("outside",trace(ORIGIN.east(11),AREA,p->fail("outside")).get("stop").getAsString());
        assertEquals("unloaded",trace(ORIGIN,AREA,p->null).get("stop").getAsString());
        assertEquals("limit",trace(ORIGIN,AREA,p->H).get("stop").getAsString());
        var west=new Node("minecraft:hopper",Direction.WEST,true,0,false,-1);
        assertEquals("cycle",trace(ORIGIN,AREA,p->p.equals(ORIGIN)?H:west).get("stop").getAsString());
    }
}
