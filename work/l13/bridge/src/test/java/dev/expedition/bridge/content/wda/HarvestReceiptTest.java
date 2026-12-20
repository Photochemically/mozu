package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.HarvestBudget.Kind;
import dev.expedition.bridge.domain.StructureMaterials.Rules;
import dev.expedition.bridge.content.wda.HarvestPlacement.Check;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.TierCatalogTest.portal;
import static dev.expedition.bridge.content.wda.StructureMaterialTest.*;
import static dev.expedition.bridge.content.wda.DisplayRewardsTest.*;
import static dev.expedition.bridge.domain.HarvestBudget.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class HarvestReceiptTest {
    static final Rules LIVE=new Rules(true,30,15), OBSERVE=new Rules(false,30,15);
    static long pos(int x){return BlockPos.asLong(x,70,3);}
    static long[] shelves(int n) {
        var a=new long[n];
        for(int i=0;i<n;i++)a[i]=BlockPos.asLong(-9+i%180,5+i/180,-3);
        return a;
    }
    static HarvestReceipt receipt(Map<Kind,long[]> input,Rules r) {
        return HarvestReceipt.allocate(r,input,720*36,200*36,x->true);
    }
    @Test void replayIsCanonicalBoundedAndDoesNotRetainMutableInputs() throws Exception {
        var ids=shelves(4347);
        var a=receipt(Map.of(BOOKSHELF,ids),LIVE);
        var tag=a.save();
        var stream=new ByteArrayOutputStream();
        NbtIo.write(tag,new DataOutputStream(stream));
        assertTrue(stream.size()<ids.length*8+256);
        assertEquals(36,num(a.snapshot(),"kept"));
        assertEquals(4311,num(a.snapshot(),"replaced"));
        assertTrue(a.snapshot().toString().length()<900);
        Arrays.sort(ids);
        assertEquals(tag,receipt(Map.of(BOOKSHELF,ids),LIVE).save());
        ids[0]=0;
        tag.getCompound("Sources").getCompound("BOOKSHELF").getLongArray("Positions")[0]=0;
        assertNotEquals(tag,a.save());
        assertEquals(a.save(),receipt(HarvestReceipt.read(round(a.save())),LIVE).save());
        assertThrows(IllegalArgumentException.class,()->receipt(Map.of(BOOKSHELF,shelves(65537)),LIVE));
        assertThrows(IllegalArgumentException.class,()->receipt(Map.of(BOOKSHELF,new long[0]),LIVE));
        assertThrows(IllegalArgumentException.class,()->receipt(Map.of(BOOKSHELF,shelves(1)),ACTIVE));
    }

    @Test void rejectsDuplicatesAndOverlapsIncludingSignedChestsAndHoppers() {
        assertThrows(IllegalArgumentException.class,()->receipt(Map.of(BOOKSHELF,shelves(30),COAL_BLOCK,shelves(3)),LIVE));
        var p=portal(NEST,5);var a=new GemLedger.Account(p,SHARED);
        assertTrue(a.stamp(p,new TechSupplies.Site(9,70,3,NORMAL),12,new CompoundTag()));
        for(long id:new long[]{pos(9),pos(8),pos(-11),pos(181),BlockPos.asLong(4,71,3),pos(3)}) {
            assertThrows(IllegalArgumentException.class,()->a.prepare(p,LIVE,
                    List.of(block(8,StructureMaterials.Kind.IRON_BLOCK)),List.of(HOPPER),
                    Map.of(COAL_ORE,new long[]{pos(3),id})));
        }
        assertNotNull(a.prepare(p,LIVE,List.of(),List.of(),Map.of(COAL_ORE,new long[]{pos(-10),pos(180)})));
    }

    @Test void unpricedFunctionalSourcesAreObservedEvenAtFullBudget() throws Exception {
        var stage=new HarvestPlacement();
        int x=1;
        for(var k:Kind.values())if(k.watch())stage.accept(new BlockPos(x++,70,2),k);
        var r=receipt(stage.positions(),LIVE);
        assertEquals(14,num(r.snapshot(),"observed"));assertEquals(0,num(r.snapshot(),"debit36"));
        assertEquals(r.save(),receipt(HarvestReceipt.read(round(r.save())),LIVE).save());
        for(var row:r.snapshot().getAsJsonArray("groups")) {
            assertTrue(row.getAsJsonObject().get("surveyOnly").getAsBoolean());
            assertFalse(row.getAsJsonObject().has("unit36"));
            assertFalse(row.getAsJsonObject().has("replacement"));
        }
        stage.plan(r,true);assertTrue(stage.done());
        assertThrows(IllegalArgumentException.class,()->new HarvestBudget.Share(HAY_BLOCK,2,1,true));
        assertThrows(IllegalArgumentException.class,()->new HarvestBudget.Share(BOOKSHELF,2,1,false));
    }
    @Test void surveyDoesNotDebitOrQueueAnyWrites() {
        var work=new HarvestPlacement();
        for(long id:shelves(1449))work.accept(BlockPos.of(id),BOOKSHELF);
        var r=receipt(work.positions(),OBSERVE);work.plan(r,false);
        assertTrue(work.done());assertEquals(0,work.remaining());
        assertEquals(0,num(r.snapshot(),"debit36"));assertEquals(1449,num(r.snapshot(),"observed"));
        assertThrows(IllegalStateException.class,()->work.plan(r,false));
        assertThrows(IllegalArgumentException.class,()->work.accept(new BlockPos(1,1,1),BOOKSHELF));
        var next=new HarvestPlacement();
        assertThrows(IllegalStateException.class,()->next.plan(r,false));
        for(long id:shelves(1449))next.accept(BlockPos.of(id),BOOKSHELF);
        next.plan(receipt(next.positions(),LIVE),true);
        assertFalse(next.done());assertEquals(1449,next.remaining());
    }

    @Test void finalStateCheckLimitsWorkAndFailsBeforeAdvancingTheCursor() {
        var tasks=new ArrayDeque<Check>();
        for(int i=0;i<200;i++)tasks.add(new Check(pos(i),BOOKSHELF,i==0));
        HarvestPlacement.drain(tasks,500,()->true,p->BOOKSHELF,c->fail("kept"),c->fail("kept"));
        assertEquals(199,tasks.size());
        HarvestPlacement.drain(tasks,500,()->false,p->BOOKSHELF,c->true,c->true);
        assertEquals(71,tasks.size());
        HarvestPlacement.drain(tasks,3,()->false,p->BOOKSHELF,c->true,c->true);
        for(int failure:new int[]{1,2,3}) {
            assertThrows(IllegalStateException.class,()->HarvestPlacement.drain(tasks,100,()->false,
                    p->failure==1?COAL_BLOCK:BOOKSHELF,c->failure!=2,c->failure!=3));
            assertEquals(68,tasks.size());
        }
        tasks.addFirst(new Check(pos(7),COAL_ORE,true));
        assertThrows(IllegalStateException.class,()->HarvestPlacement.drain(tasks,1,()->false,p->null,c->true,c->true));
    }
    @Test void progressIncludesThePhysicalPassWithoutChangingOtherBuilds() {
        assertEquals(970,BuildProgress.index(10,10).permille());
        assertEquals(970,BuildProgress.inventory(10,10,0,0).permille());
        assertEquals(920,BuildProgress.inventory(5,10,0,0).permille());
        for(int n=0;n<=30;n++)assertEquals(940+n,BuildProgress.inventory(10,10,n,30).permille());
        var index=new MaterialCapture.Index<String>(HarvestBudget.MAX_SOURCES);
        var chunk=new net.minecraft.world.level.ChunkPos(0,0);
        for(int i=0;i<5000;i++)index.wrote(new BlockPos(i%16,i/256,(i/16)%16),"book");
        index.wrote(BlockPos.ZERO,null);
        index.placed(chunk.toLong());
        var kept=new HashSet<BlockPos>();
        index.consume(chunk.toLong(),p->p.getY()==1?"removed":"book",(p,v)->kept.add(p));
        assertEquals(5000-256-1,kept.size());assertTrue(index.complete());
    }

    static CompoundTag ledger(PortalRecord p,Rules rules) throws IOException {
        var l=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        assertTrue(a.stamp(p,new TechSupplies.Site(9,70,3,NORMAL),12,new CompoundTag()));
        var data=Map.of(BOOKSHELF,shelves(1449),WAXED_COPPER_BLOCK,new long[]{pos(5),pos(6)},
                COAL_ORE,new long[]{pos(-1),pos(0),pos(2)},GLOWSTONE,new long[]{pos(11)});
        a.prepare(p,rules,List.of(block(8,StructureMaterials.Kind.IRON_BLOCK)),
                List.of(HOPPER,frame(1,"book")),data);
        assertTrue(l.register(a));p.generationComplete();
        return round(l.save(new CompoundTag()));
    }
    @Test void mode7RejectsCoordinateDamageDowngradesAndDoubleCounting() throws IOException {
        var root=ledger(portal(NEST,5),LIVE);
        assertEquals(7,root.getInt("Version"));
        for(int i=0;i<=9;i++) {
            var copy=root.copy();var account=copy.getList("Accounts",10).getCompound(0);
            var materials=account.getCompound("Materials");
            assertEquals(6,account.getInt("Mode"));assertEquals(4,materials.getInt("Schema"));
            var h=materials.getCompound("Harvest");
            var coal=h.getCompound("Sources").getCompound("COAL_ORE");
            switch(i) {
                case 0 -> copy.putInt("Version",6);
                case 1 -> account.putInt("Mode",5);
                case 2 -> materials.remove("Harvest");
                case 3 -> coal.putInt("Kept",9);
                case 4 -> coal.getLongArray("Positions")[2]=pos(3);
                case 5 -> coal.getLongArray("Positions")[2]=pos(-1);
                case 6 -> coal.putInt("Unit36",1);
                case 7 -> h.putInt("Debit36",-1);
                case 8 -> h.putInt("Share",31);
                case 9 -> h.put("Sources",new CompoundTag());
            }
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(copy),"case "+i);
        }
    }
    @Test void sharedBalanceSurvivesFirstOpenReplayAndProducesOfflineFixture() throws Exception {
        var fixture=new JsonObject();
        for(var rules:List.of(OBSERVE,LIVE)) {
            var p=portal(NEST,5);var root=ledger(p,rules);var l=GemLedger.load(root);
            var before=l.snapshot(p);
            var m=before.getAsJsonObject("structureMaterials");
            var dense=m.getAsJsonObject("harvest");
            assertEquals(1456,num(m,"allBlockCount"));
            assertEquals(1455,num(dense,"positions"));
            assertEquals(num(before,"structure36"),num(m,"block36")+num(m,"display36"));
            assertEquals(num(m,"debit36"),num(before,"structure36"));
            assertTrue(num(m,"debit36")<=num(m,"ceiling36"));
            assertTrue(num(dense,"debit36")<=num(dense,"ceiling36"));
            if(!rules.settle()) {
                assertEquals(0,num(m,"debit36"));assertEquals(1455,num(dense,"observed"));
                fixture.add("survey",before);continue;
            }
            assertTrue(num(m,"display36")>0);assertTrue(num(dense,"debit36")>0);
            var site=new TechSupplies.Site(9,70,3,NORMAL);
            var claim=l.open(p,site,12,ID,6);
            assertEquals(GemBudget.Decision.HOLD,claim.decision);
            var goods=claim.hold(List.of(new BuildingBudget.Line(BuildingBudget.quote(5,"minecraft:iron_ingot",0,false,null),12)));
            assertTrue(goods.held().units()>0);
            assertEquals(6,claim.finish(true,goods.held()));
            var loaded=GemLedger.load(round(l.save(new CompoundTag())));
            var after=loaded.snapshot(p);
            assertEquals(m,after.get("structureMaterials"));
            assertEquals(num(after,"cap36"),num(after,"remaining36")+num(after,"goods36")
                    +num(after,"structure36")+num(after,"supply36")+36*num(after,"gemDebits"));
            assertEquals(6,num(after,"gemDebits"));
            assertTrue(num(after,"goods36")>0);
            assertEquals(GemBudget.Decision.REPLAY,loaded.open(p,site,12,ID,6).decision);
            assertEquals(after,loaded.snapshot(p));
            fixture.add("settle",before);fixture.add("replay",after);
        }
        Files.createDirectories(Path.of("build/reports"));
        Files.writeString(Path.of("build/reports/b4-harvest-fixture.json"),fixture.toString());
    }
}
