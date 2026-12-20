package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.Usage;
import dev.expedition.bridge.domain.StructureMaterials.*;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.TierCatalogTest.portal;
import static dev.expedition.bridge.domain.StructureMaterials.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class StructureMaterialTest {
    static final String NEST="dungeons_arise:mechanical_nest";
    static final Rules ACTIVE=new Rules(true,30), SURVEY=new Rules(false,30);
    static Source block(int x,Kind kind){return new Source(new Point(x,70,3),kind);}
    static int num(JsonObject o,String k){return o.get(k).getAsInt();}
    static JsonElement profile(String mode) throws IOException {
        var path="../loot-budget/materials/"+mode+"-pack/data/expedition_bridge/expedition_tech/";
        var tiers=JsonParser.parseString(Files.readString(Path.of(path+"tiers.json")));
        assertEquals(SHARED,TechSupplyPilot.budget(null,null,tiers));
        return JsonParser.parseString(Files.readString(Path.of(path+"material_"+mode+".json")));
    }
    @Test void optInRequiresExactlyOneExplicitProfileAndExtendedLedger() throws IOException {
        var survey=profile("survey");var settle=profile("settle");
        assertNull(TechSupplyPilot.materialPolicy(null,null));
        assertNull(new TechSupplyPilot.Profiles(null,null,SHARED,true).materials());
        assertEquals(ACTIVE,TechSupplyPilot.materialPolicy(null,settle));
        assertEquals(SURVEY,TechSupplyPilot.materialPolicy(survey,null));
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.materialPolicy(survey,settle));
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.materialPolicy(settle,null));
        assertThrows(IllegalArgumentException.class,()->new TechSupplyPilot.Profiles(null,null,SHARED,false,ACTIVE));
        var bad=settle.getAsJsonObject();bad.addProperty("max_percent",51);
        assertThrows(IllegalArgumentException.class,()->Rules.read(bad));
        bad.addProperty("max_percent",30);bad.addProperty("override","air");
        assertThrows(IllegalArgumentException.class,()->Rules.read(bad));
    }
    @Test void depositsUseProcessedUnitsAndCannotSplitAcrossRareCaps() {
        assertEquals(360,ANCIENT_DEBRIS.value.units());assertEquals(1,ANCIENT_DEBRIS.value.apex());
        assertEquals(12960,NETHERITE_BLOCK.value.units());assertEquals(9,NETHERITE_BLOCK.value.apex());
        assertEquals(9,DIAMOND_BLOCK.value.loose());assertEquals(4,DEEPSLATE_DIAMOND_ORE.value.potential());
        assertEquals(IRON_BLOCK.value,RAW_IRON_BLOCK.value);assertEquals(GOLD_BLOCK.value,RAW_GOLD_BLOCK.value);
        var rows=List.of(block(1,ANCIENT_DEBRIS),block(2,ANCIENT_DEBRIS),block(3,NETHERITE_BLOCK));
        for(int tier=1;tier<=5;tier++) {
            var plan=StructureMaterials.plan(ACTIVE,rows,tier,BuildingBudget.limits(PALACE,tier,15),0);
            assertEquals(tier<3?0:1,plan.debit().apex());
            if(tier<3)assertTrue(plan.rows().stream().allMatch(r->r.result()==Result.TIER));
            else assertTrue(plan.rows().stream().filter(r->!r.replace()).allMatch(r->r.source().pos().x()==1));
        }
    }
    @Test void physicalApexNeverInheritsRareTableProbabilityCorrection() {
        var root="dungeons_arise:chests/shiraz_palace/shiraz_palace_treasure";
        for(int tier=1;tier<=5;tier++)for(int seed=0;seed<128;seed++) {
            int normal=BuildingBudget.gates(List.of(root),tier,seed);
            int mask=BuildingBudget.gates(List.of(root),tier,seed,true);
            assertEquals(normal&~2,mask&~2);
            assertEquals(BuildingBudget.gates(List.of(),tier,seed)&2,mask&2);
            assertEquals(0,mask & ~normal);
        }
    }
    @Test void syntheticStressAllAuditedBlocksFiveTiersEveryGateMask() throws IOException {
        var data=JsonParser.parseString(Files.readString(Path.of("../loot-static-sources-review/results.json"))).getAsJsonObject();
        var groups=new TreeMap<String,List<Source>>();
        int x=0;
        for(var entry:data.getAsJsonArray("recoverableBlocks")) {
            var o=entry.getAsJsonObject();String id=o.get("block").getAsString();
            var k=Arrays.stream(Kind.values()).filter(kind->kind.id.equals(id)).findFirst().orElseThrow();
            var target="dungeons_arise:"+o.get("folder").getAsString();
            groups.computeIfAbsent(target,key->new ArrayList<>()).add(block(x++,k));
        }
        assertEquals(100,x);assertEquals(8,groups.size());
        for(var group:groups.entrySet())for(int tier=1;tier<=5;tier++)for(int mask=0;mask<16;mask++) {
            int cap=group.getKey().equals(PALACE)?GemBudget.units(PALACE,tier):TierCatalog.units(group.getKey(),tier,23);
            var limits=BuildingBudget.limits(cap,tier,mask);
            var list=group.getValue();
            var plan=StructureMaterials.plan(ACTIVE,list,tier,limits,0);
            Collections.reverse(list);
            assertEquals(plan,StructureMaterials.plan(ACTIVE,list,tier,limits,0));
            assertTrue(plan.debit().fits(limits));
            assertTrue(plan.debit().units()<=cap*30/100);
            assertEquals(list.size(),plan.rows().size());
            if(tier<3)assertEquals(0,plan.debit().apex());
            assertEquals(Usage.ZERO,StructureMaterials.plan(ACTIVE,list,tier,limits,cap).debit());
        }
    }
    @Test void surveyWithNoChestsDoesNotChargeOrReplaceOrChangeRareGates() throws IOException {
        var p=portal(NEST,2);
        var ledger=new GemLedger();var account=new GemLedger.Account(p,SHARED);
        var frame=new Evidence(new Point(1,70,1),Origin.FRAME,"minecraft:netherite_hoe",1,-1,UUID.randomUUID());
        var stand=new Evidence(new Point(2,70,1),Origin.HEAD,"minecraft:diamond_helmet",1,-1,UUID.randomUUID());
        var receipt=account.prepare(p,SURVEY,List.of(block(1,ANCIENT_DEBRIS)),List.of(frame,stand));
        assertTrue(receipt.plan().rows().stream().noneMatch(Row::replace));
        assertEquals(Usage.ZERO,receipt.plan().debit());
        assertTrue(ledger.register(account));p.generationComplete();
        var n=round(ledger.save(new CompoundTag()));
        assertEquals(4,n.getInt("Version"));
        assertEquals(BuildingBudget.gates(List.of(),2,p.seed()),n.getList("Accounts",10).getCompound(0).getInt("Gates"));
        var snapshot=GemLedger.load(n).snapshot(p);
        assertEquals(ledger.snapshot(p),snapshot);
        assertEquals(0,num(snapshot,"structure36"));assertEquals(num(snapshot,"cap36"),num(snapshot,"remaining36"));
        var details=snapshot.getAsJsonObject("structureMaterials");
        assertEquals(2,num(details,"readOnlyCount"));assertEquals(1,num(details,"blockCount"));
        assertEquals(0,num(details,"replaced"));
    }
    @Test void actualKeptDiamondsReduceFirstFillAndSurviveRefundReplayAndReload() throws IOException {
        var p=portal(PALACE,5);var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        var s=new TechSupplies.Site(8,70,3,"dungeons_arise:chests/shiraz_palace/shiraz_palace_normal");
        assertTrue(a.stamp(p,s,13,new CompoundTag()));
        var blocks=List.of(block(1,DIAMOND_BLOCK),block(2,DIAMOND_BLOCK),block(3,DEEPSLATE_DIAMOND_ORE));
        var receipt=a.prepare(p,ACTIVE,blocks,List.of());
        assertEquals(DIAMOND_BLOCK.value,receipt.plan().debit());
        assertFalse(a.stamp(p,new TechSupplies.Site(9,70,3,s.table()),0,new CompoundTag()));
        assertTrue(ledger.register(a));assertFalse(ledger.register(a));p.generationComplete();
        var fill=ledger.open(p,s,13,ID,4);
        var diamond=new BuildingBudget.Line(BuildingBudget.quote(5,"minecraft:diamond",0,false,null),5);
        var iron=new BuildingBudget.Line(BuildingBudget.quote(5,"minecraft:iron_ingot",0,false,null),64);
        var held=fill.hold(List.of(diamond,iron));
        assertEquals(0,held.kept()[0]);assertTrue(held.kept()[1]>1);
        fill.finish(true,iron.offer().charge(1));
        var copy=GemLedger.load(round(ledger.save(new CompoundTag())));
        assertEquals(GemBudget.Decision.REPLAY,copy.open(p,s,13,ID,4).decision);
        var out=copy.snapshot(p);assertEquals(ledger.snapshot(p),out);
        assertEquals(9,num(out,"looseDiamonds"));assertEquals(3240,num(out,"structure36"));assertEquals(144,num(out,"goods36"));
        assertEquals(num(out,"cap36"),num(out,"goods36")+num(out,"structure36")+num(out,"supply36")
                +36*num(out,"gemDebits")+num(out,"remaining36"));
    }
    @Test void existingLedgerAndEmptySurveyCanCoexistWithoutRewritingOldAccounts() throws IOException {
        var old=stage(3);var ledger=new GemLedger();issue(ledger,old,1);
        var before=ledger.snapshot(old);assertEquals(1,ledger.save(new CompoundTag()).getInt("Version"));
        var p=build(UUID.randomUUID(),4,32,PortalKind.EXPLORATION,NEST);
        var a=new GemLedger.Account(p,SHARED);
        a.prepare(p,SURVEY,List.of(),List.of());assertTrue(ledger.register(a));p.generationComplete();
        var copy=GemLedger.load(round(ledger.save(new CompoundTag())));
        assertEquals(before,copy.snapshot(old));assertFalse(copy.snapshot(old).has("structure36"));
        assertEquals(0,num(copy.snapshot(p).getAsJsonObject("structureMaterials"),"blockCount"));
    }
    @Test void invalidDuplicateEscapedAndWrongOwnerSourcesFailBeforeRegistration() {
        var p=portal(PALACE,4);var a=new GemLedger.Account(p,SHARED);
        var one=block(1,GOLD_BLOCK);
        assertThrows(IllegalArgumentException.class,()->a.prepare(p,ACTIVE,List.of(one,one),List.of()));
        assertThrows(IllegalArgumentException.class,()->a.prepare(p,ACTIVE,List.of(block(999,GOLD_BLOCK)),List.of()));
        assertThrows(IllegalStateException.class,()->a.prepare(portal(NEST,4),ACTIVE,List.of(one),List.of()));
        var e=new Evidence(one.pos(),Origin.FRAME,"minecraft:ancient_debris",1,-1,UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->a.prepare(p,ACTIVE,List.of(one),List.of(e,e)));
        assertFalse(new GemLedger().register(a));
    }
    @Test void missingReceiptChangedDispositionOrCorruptDebitCannotResetBalance() {
        var p=portal(PALACE,4);var a=new GemLedger.Account(p,SHARED);var ledger=new GemLedger();
        a.prepare(p,ACTIVE,List.of(block(1,GOLD_BLOCK)),List.of());assertTrue(ledger.register(a));
        var n=ledger.save(new CompoundTag());var entry=n.getList("Accounts",10).getCompound(0);
        var saved=entry.getCompound("Materials").copy();
        entry.remove("Materials");assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        entry.put("Materials",saved.copy());entry.getCompound("Materials").putIntArray("Debit",Usage.ZERO.fields());
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        entry.put("Materials",saved.copy());entry.getCompound("Materials").getList("Blocks",10).getCompound(0).putString("Result","BUDGET");
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        entry.put("Materials",saved.copy());entry.getCompound("Materials").remove("Blocks");
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
    }
    @Test void hoppersOnlyObservePlainDiamondSlotsWithoutMutatingNbt() {
        var saved=new CompoundTag();var items=new ListTag();
        var diamond=new CompoundTag();diamond.putString("id","minecraft:diamond");
        diamond.putByte("Count",(byte)1);diamond.putByte("Slot",(byte)3);items.add(diamond);
        var other=diamond.copy();other.putString("id","minecraft:redstone");items.add(other);saved.put("Items",items);
        var copy=saved.copy();var out=new ArrayList<Evidence>();var pos=new Point(2,7,8);
        MaterialCapture.hopper(pos,saved,out);
        assertEquals(List.of(new Evidence(pos,Origin.HOPPER,"minecraft:diamond",1,3,null)),out);
        assertEquals(copy,saved);
        saved.putString("LootTable","minecraft:test");MaterialCapture.hopper(pos,saved,out);assertEquals(1,out.size());
    }
    @Test void overlappingPiecesAndLateRouteWritesKeepOnlyConfirmedSourcesOnce() {
        var index=new MaterialCapture.Index<Kind>();
        var cursor=new BlockPos.MutableBlockPos(-1,64,0);
        var west=ChunkPos.asLong(cursor);
        index.wrote(cursor,GOLD_BLOCK);index.wrote(cursor,ANCIENT_DEBRIS);
        cursor.set(-2,64,0);
        index.wrote(cursor,IRON_BLOCK);index.wrote(cursor,null);
        cursor.set(-3,64,0);
        index.wrote(cursor,DIAMOND_BLOCK);
        assertThrows(IllegalStateException.class,()->index.placed(west+1));
        index.placed(west);
        cursor.set(0,64,0);
        long east=ChunkPos.asLong(cursor);
        index.wrote(cursor,GOLD_BLOCK);index.placed(east);
        cursor.set(33,64,0);
        var seen=new HashMap<BlockPos,Kind>();
        index.consume(east,p->GOLD_BLOCK,seen::put);
        assertFalse(index.complete());
        index.consume(west,p->p.getX()==-1?ANCIENT_DEBRIS:null,seen::put);
        index.consume(west,p->fail(),(p,k)->fail());
        assertEquals(Map.of(new BlockPos(-1,64,0),ANCIENT_DEBRIS,new BlockPos(0,64,0),GOLD_BLOCK),seen);
        assertTrue(index.complete());
    }
    @Test void v4SharesFileWithAllOlderModesAndCannotBeSilentlyDowngraded() throws IOException {
        var ledger=new GemLedger();
        issue(ledger,stage(3),1);
        var second=build(new UUID(11,22),2,30,PortalKind.EXPLORATION);
        var a=new GemLedger.Account(second,SHARED);
        assertTrue(a.stamp(second,site(6),10,new CompoundTag()));assertTrue(ledger.register(a));
        var third=build(new UUID(12,22),4,31,PortalKind.EXPLORATION,NEST);
        var b=new GemLedger.Account(third,SHARED);
        assertTrue(b.stamp(third,new TechSupplies.Site(6,70,3,
                "dungeons_arise:chests/mechanical_nest/mechanical_nest_normal"),10,new CompoundTag()));
        assertTrue(ledger.register(b));
        var fourth=build(new UUID(13,22),5,32,PortalKind.EXPLORATION,NEST);
        var c=new GemLedger.Account(fourth,SHARED);
        c.prepare(fourth,ACTIVE,List.of(block(10,RAW_IRON_BLOCK)),List.of());
        assertTrue(ledger.register(c));
        var saved=round(ledger.save(new CompoundTag()));
        var restored=GemLedger.load(saved).save(new CompoundTag());
        assertEquals(4,restored.getList("Accounts",10).size());
        for(var account:saved.getList("Accounts",10))assertTrue(restored.getList("Accounts",10).contains(account));
        saved.putInt("Version",3);assertThrows(IllegalArgumentException.class,()->GemLedger.load(saved));
    }
    @Test void checksAreBoundedAndDoNotOverwriteChangedSitesOrAssumeSuccessfulWrites() {
        var kept=new Row(block(0,GOLD_BLOCK),Result.KEEP);
        var change=new Row(block(1,ANCIENT_DEBRIS),Result.TIER);
        var batch=new ArrayDeque<>(Collections.nCopies(33,kept));batch.add(change);
        MaterialCapture.drain(batch,p->GOLD_BLOCK,(p,k)->fail(),(p,k)->fail());assertEquals(2,batch.size());
        assertThrows(IllegalStateException.class,()->MaterialCapture.drain(batch,p->GOLD_BLOCK,(p,k)->fail(),(p,k)->fail()));
        assertEquals(change,batch.getFirst());
        assertThrows(IllegalStateException.class,()->MaterialCapture.drain(batch,p->ANCIENT_DEBRIS,(p,k)->false,(p,k)->fail()));
        assertThrows(IllegalStateException.class,()->MaterialCapture.drain(batch,p->ANCIENT_DEBRIS,(p,k)->true,(p,k)->false));
        MaterialCapture.drain(batch,p->ANCIENT_DEBRIS,(p,k)->true,(p,k)->true);
        assertTrue(batch.isEmpty());
    }
}
