package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.StructureMaterials.*;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.TierCatalogTest.portal;
import static dev.expedition.bridge.content.wda.StructureMaterialTest.*;
import static org.junit.jupiter.api.Assertions.*;

class DisplayRewardsTest {
    static final String BATH="dungeons_arise:bathhouse";
    static final String NORMAL="dungeons_arise:chests/mechanical_nest/mechanical_nest_normal";
    static final Evidence HOPPER=new Evidence(new Point(4,71,3),Origin.HOPPER,"minecraft:diamond",1,2,null);
    static Evidence item(int x,Origin origin,String id) {
        return new Evidence(new Point(x,70,3),origin,"minecraft:"+id,1,-1,new UUID(45,x));
    }
    static Evidence frame(int x,String id){return item(x,Origin.FRAME,id);}
    static Usage max(int tier){return BuildingBudget.limits(PALACE,tier,15);}
    static MaterialReceipt settle(int tier,List<Evidence> observations) {
        return MaterialReceipt.allocate(ACTIVE,List.of(),observations,tier,max(tier),0,true);
    }
    @Test void fourPremiumTypesDowngradeAndChargeActualSubstitutesAtLowTiers() {
        var rows=List.of(frame(1,"ancient_debris"),frame(2,"netherite_hoe"),
                frame(3,"enchanted_golden_apple"),item(4,Origin.HEAD,"diamond_helmet"),HOPPER);
        for(int tier:List.of(1,2)) {
            var r=settle(tier,rows);
            assertEquals(4,r.displays().rows().size());
            assertEquals(Set.of("minecraft:brown_concrete","minecraft:wooden_hoe","minecraft:apple","minecraft:leather_helmet"),
                    r.displays().rows().stream().map(DisplayRewards.Decision::delivered).collect(java.util.stream.Collectors.toSet()));
            assertTrue(r.displays().rows().stream().allMatch(d->d.reason().equals("tier")));
            assertEquals(8*36,r.debit().units());
            assertEquals(0,r.debit().apex()+r.debit().gear()+r.debit().artifact()+r.debit().potential());
            assertEquals(1,num(r.snapshot(),"readOnlyCount"));
        }
    }
    @Test void sameApexAndStructureShareAppliesToFramesAndBlocks() {
        var sources=List.of(block(4,Kind.ANCIENT_DEBRIS),block(5,Kind.DIAMOND_BLOCK));
        var r=MaterialReceipt.allocate(ACTIVE,sources,List.of(frame(1,"ancient_debris"),frame(3,"netherite_hoe")),
                5,max(5),0,true);
        assertEquals(1,r.debit().apex());assertEquals(1,r.displays().debit().apex());
        assertEquals(0,r.plan().debit().apex());assertTrue(r.plan().rows().stream().filter(row->row.source().kind().apex()).allMatch(Row::replace));
        var small=MaterialReceipt.allocate(ACTIVE,List.of(block(5,Kind.GOLD_BLOCK)),List.of(frame(3,"gold_block")),
                5,BuildingBudget.limits(240*36,5,15),0,true);
        assertEquals(54*36,small.debit().units());assertTrue(small.plan().rows().get(0).replace());
    }
    @Test void gatesArePerBuildingAndIncludeArtifactGearAndApexWithoutRerollingOthers() {
        var groups=DisplayRewards.groups(List.of(frame(1,"ancient_debris"),frame(2,"enchanted_golden_apple"),
                item(3,Origin.HEAD,"diamond_helmet"),HOPPER));
        assertEquals(EnumSet.of(Group.APEX,Group.GEAR,Group.ARTIFACT),groups);
        for(int tier=1;tier<=5;tier++)for(int seed=0;seed<200;seed++) {
            var roots=List.of(NORMAL,NORMAL);
            var mask=BuildingBudget.gates(roots,tier,seed,groups);
            int rare=14;
            assertEquals(BuildingBudget.gates(List.of(),tier,seed)&rare,mask&rare);
            assertEquals(BuildingBudget.gates(roots,tier,seed)&1,mask&1);
        }
    }
    @Test void lostOpportunityAndInsufficientFundsNeverDeliverAnUnpaidPremium() {
        var frame=frame(2,"enchanted_golden_apple");
        var off=DisplayRewards.plan(List.of(frame),5,BuildingBudget.limits(PALACE,5,0),36);
        assertEquals("limit",off.rows().get(0).reason());assertEquals(36,off.debit().units());
        var empty=DisplayRewards.plan(List.of(frame),5,max(5),0);
        assertEquals("minecraft:air",empty.rows().get(0).delivered());assertEquals(Usage.ZERO,empty.debit());
        var yes=DisplayRewards.plan(List.of(frame),5,max(5),1080);
        assertEquals("keep",yes.rows().get(0).reason());assertEquals(1,yes.debit().artifact());
        assertEquals(1080,yes.debit().units());
    }
    @Test void reserveCheaperAlternativesInsteadOfSpendingTheLastPointTwice() {
        var displays=List.of(frame(1,"ancient_debris"),frame(2,"netherite_hoe"));
        var r=DisplayRewards.plan(displays,5,max(5),10*36);
        assertEquals(2*36,r.debit().units());
        assertTrue(r.rows().stream().noneMatch(d->d.delivered().equals("minecraft:air")));
        var full=DisplayRewards.plan(displays,5,max(5),11*36);
        assertEquals(11*36,full.debit().units());assertEquals(1,full.debit().apex());
    }
    @Test void displaySnapshotAccountsForEmptySlotsWithoutChangingTheOriginalObservation() {
        var limits=max(3);
        var list=List.of(frame(1,"netherite_hoe"),HOPPER);
        var receipt=MaterialReceipt.allocate(ACTIVE,List.of(),list,3,limits,limits.units(),true);
        var out=receipt.snapshot();
        assertEquals(1,num(out,"emptySlots"));assertEquals(1,num(out,"changedSlots"));
        assertEquals(1,num(out,"readOnlyCount"));assertEquals(0,num(out,"display36"));
        var row=out.getAsJsonArray("sources").get(0).getAsJsonObject();
        assertEquals("minecraft:netherite_hoe",row.get("id").getAsString());
        assertEquals("minecraft:air",row.get("delivered").getAsString());
        assertEquals(receipt,MaterialReceipt.load(receipt.save(),3,limits,0));
    }
    @Test void multipleEquipmentSlotsOnOneStandAreDistinctButCannotBeSpoofed() {
        var head=item(1,Origin.HEAD,"diamond_helmet");
        var chest=item(1,Origin.CHEST,"leather_chestplate");
        var legs=item(1,Origin.LEGS,"iron_leggings");
        var r=settle(5,List.of(head,chest,legs));
        assertEquals(3,r.displays().rows().size());
        assertEquals(5,r.debit().potential());assertEquals(1,r.debit().gear());
        assertEquals(r.displays(),settle(5,List.of(legs,head,chest)).displays());
        assertThrows(IllegalArgumentException.class,()->settle(5,List.of(head,head)));
        assertThrows(IllegalArgumentException.class,()->settle(5,List.of(head,frame(1,"gold_block"))));
        assertThrows(IllegalArgumentException.class,()->settle(5,List.of(head,
                new Evidence(new Point(2,70,3),Origin.CHEST,chest.item(),1,-1,head.entity()))));
        assertThrows(IllegalArgumentException.class,()->frame(1,"diamond_helmet"));
    }
    @Test void compressedV5PersistsBeforeFillAndNeverRefundsDisplaysOnFailedOrRepeatedFill() throws IOException {
        var p=portal(NEST,2);var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        var site=new TechSupplies.Site(9,70,3,NORMAL);
        assertTrue(a.stamp(p,site,12,new CompoundTag()));
        a.prepare(p,ACTIVE,List.of(block(7,Kind.IRON_BLOCK)),List.of(frame(2,"netherite_hoe"),HOPPER));
        assertTrue(ledger.register(a));p.generationComplete();
        var original=ledger.snapshot(p);
        assertEquals(36,num(original,"structure36"));assertEquals(0,num(original,"goods36"));
        var n=round(ledger.save(new CompoundTag()));assertEquals(5,n.getInt("Version"));
        var copy=GemLedger.load(n);assertEquals(original,copy.snapshot(p));
        var claim=copy.open(p,site,12,ID,4);
        claim.hold(List.of(new Line(BuildingBudget.quote(2,"minecraft:iron_ingot",0,false,null),12)));
        claim.finish(false,Usage.ZERO);
        var last=GemLedger.load(round(copy.save(new CompoundTag())));
        assertEquals(GemBudget.Decision.REPLAY,last.open(p,site,12,ID,4).decision);
        var out=last.snapshot(p);
        assertEquals(num(original,"remaining36"),num(out,"remaining36"));
        assertEquals(original.get("structureMaterials"),out.get("structureMaterials"));
        assertEquals(num(out,"cap36"),num(out,"structure36")+num(out,"remaining36"));
    }
    @Test void actualApexDisplayConsumesOnlyOpportunityEvenWhenTheChestWouldOtherwiseFit() throws IOException {
        long seed=java.util.stream.LongStream.range(0,1024)
                .filter(s->(BuildingBudget.gates(List.of(NORMAL),5,s,true)&2)!=0).findFirst().orElseThrow();
        for(boolean survey:List.of(true,false)) {
            var p=build(ID,5,18,PortalKind.EXPLORATION,NEST,seed);
            var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
            var site=new TechSupplies.Site(9,70,3,NORMAL);
            assertTrue(a.stamp(p,site,12,new CompoundTag()));
            a.prepare(p,survey?SURVEY:ACTIVE,List.of(),List.of(frame(1,"ancient_debris")));
            assertTrue(ledger.register(a));p.generationComplete();
            var first=GemLedger.load(round(ledger.save(new CompoundTag())));
            var fill=first.open(p,site,12,ID,0);
            var offer=BuildingBudget.quote(5,"minecraft:ancient_debris",0,false,null,true);
            var hold=fill.hold(List.of(new Line(offer,1)));
            assertEquals(survey?1:0,hold.kept()[0]);
            fill.finish(false,hold.held());
            var out=GemLedger.load(round(first.save(new CompoundTag()))).snapshot(p);
            assertEquals(1,num(out,"apex"));
            assertEquals(survey?0:360,num(out,"structure36"));
            // A depleted nest may still fund the established three-nugget fallback.
            assertEquals(survey?0:3,hold.nuggets());
            assertEquals(survey?360:72,num(out,"goods36"));
        }
    }
    @Test void mixedV4AndV5AccountsKeepSeparateDebitsAndReceipts() throws IOException {
        var ledger=new GemLedger();
        var p=portal(NEST,5);var a=new GemLedger.Account(p,SHARED);
        a.prepare(p,ACTIVE,List.of(block(1,Kind.GOLD_BLOCK)),List.of(HOPPER));
        assertTrue(ledger.register(a));p.generationComplete();
        var old=ledger.snapshot(p);
        var second=build(new UUID(19,100),2,31,PortalKind.EXPLORATION,BATH);
        var b=new GemLedger.Account(second,SHARED);
        b.prepare(second,ACTIVE,List.of(),List.of(item(1,Origin.HEAD,"diamond_helmet")));
        assertTrue(ledger.register(b));second.generationComplete();
        var saved=round(ledger.save(new CompoundTag()));
        assertEquals(5,saved.getInt("Version"));
        var loaded=GemLedger.load(saved);
        assertEquals(old,loaded.snapshot(p));assertEquals(54*36,num(old,"structure36"));
        assertEquals(5*36,num(loaded.snapshot(second),"structure36"));
    }
    @Test void surveyAndHistoricalV4ObservationsNeverBecomeRewardsAfterReload() throws IOException {
        var list=List.of(frame(1,"netherite_hoe"),HOPPER);
        var p=portal(NEST,2);var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        var r=a.prepare(p,SURVEY,List.of(),list);assertTrue(ledger.register(a));p.generationComplete();
        assertEquals(Usage.ZERO,r.debit());assertEquals(0,num(r.snapshot(),"settledSlots"));
        var n=round(ledger.save(new CompoundTag()));var account=n.getList("Accounts",10).getCompound(0);
        n.putInt("Version",4);account.putInt("Mode",3);
        var materials=account.getCompound("Materials");
        materials.putInt("Schema",1);materials.putBoolean("Settle",true);
        materials.remove("DisplayDebit");materials.remove("Displays");
        var prior=GemLedger.load(n);
        assertEquals(n,prior.save(new CompoundTag()));
        assertEquals(0,num(prior.snapshot(p),"structure36"));
        assertEquals(2,num(prior.snapshot(p).getAsJsonObject("structureMaterials"),"readOnlyCount"));
    }
    @Test void forgedDisplayDecisionsAndV5DowngradeAreRejected() {
        var p=portal(NEST,2);var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        a.prepare(p,ACTIVE,List.of(),List.of(frame(1,"netherite_hoe")));ledger.register(a);
        var n=ledger.save(new CompoundTag());
        var acc=n.getList("Accounts",10).getCompound(0);
        n.putInt("Version",4);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        n.putInt("Version",5);acc.putInt("Mode",3);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        acc.putInt("Mode",4);
        var receipt=acc.getCompound("Materials");
        receipt.getList("Displays",10).getCompound(0).putString("Item","minecraft:netherite_hoe");
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        receipt.remove("Displays");assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
    }
    @Test void unreviewedNbtAndMulticountStacksCannotBePublished() {
        assertTrue(DisplayPlacement.plain(null));var tag=new CompoundTag();tag.putInt("Damage",0);
        assertTrue(DisplayPlacement.plain(tag));
        tag.putInt("Damage",1);assertFalse(DisplayPlacement.plain(tag));
        tag.putInt("Damage",0);tag.putString("Custom","test");assertFalse(DisplayPlacement.plain(tag));
        var e=frame(1,"gold_block");
        assertThrows(IllegalArgumentException.class,()->settle(5,List.of(new Evidence(e.pos(),e.origin(),e.item(),2,-1,e.entity()))));
        var pending=new DisplayPlacement();
        assertThrows(IllegalStateException.class,()->pending.plan(settle(2,List.of(e)).displays()));
        assertFalse(pending.done());
    }
    @Test void allRealDisplaySlotsAcrossFiveTiersAndGateMasksRespectCapsAndRoundTrip() throws IOException {
        var rows=JsonParser.parseString(Files.readString(Path.of("../loot-budget/displays/sites.json")))
                .getAsJsonObject().getAsJsonArray("slots");
        assertEquals(60,rows.size());
        var templates=new TreeMap<String,List<Evidence>>();
        for(var raw:rows) {
            var r=raw.getAsJsonObject();var origin=Origin.valueOf(r.get("origin").getAsString().toUpperCase(Locale.ROOT));
            int index=num(r,"index");
            var source=new Evidence(new Point(index,70,3),origin,r.get("item").getAsString(),1,-1,new UUID(3,index));
            assertEquals(num(r,"cost36"),DisplayRewards.price(source).offer().price());
            templates.computeIfAbsent(r.get("template").getAsString(),k->new ArrayList<>()).add(source);
        }
        for(var list:templates.values())for(int tier=1;tier<=5;tier++)for(int mask=0;mask<16;mask++) {
            var limits=BuildingBudget.limits(45*36,tier,mask);
            var r=MaterialReceipt.allocate(ACTIVE,List.of(),list,tier,limits,0,true);
            assertEquals(list.size(),r.displays().rows().size());
            assertTrue(r.debit().fits(limits));assertTrue(r.debit().units()<=r.plan().ceiling());
            assertEquals(r,MaterialReceipt.load(r.save(),tier,limits,0));
            if(tier<=2)assertEquals(0,r.debit().gear()+r.debit().artifact()+r.debit().apex());
        }
    }
}
