package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FieldStockTest {
    private static final String HOUSE=FieldEdition.CHERRY.get(0);
    private static final String TABLE="dungeons_arise:chests/small_prairie_house/small_prairie_house_normal";
    private static final GemBudget.Rules RULES=new GemBudget.Rules(15,true);
    private static PortalRecord start(int tier,String job){
        var p=new PortalRecord(new UUID(11,tier),PortalKind.EXPLORATION,tier,
                new PortalRecord.Site("minecraft:overworld",1,64,1),58);
        var spec=new DungeonSpec("expedition_bridge:field_test",DungeonSpec.Provider.WDA,HOUSE,Set.of(tier),
                1,new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.GRASS),2);
        p.selectContent(new DungeonCatalog.Choice(tier,spec,null,job));
        p.reserve(HOUSE,new PortalRecord.Destination(TechSupplies.DIMENSION,18,new BlockBounds(-10,0,-10,180,120,20),
                new PortalRecord.Site(TechSupplies.DIMENSION,1,64,1)));
        p.generationStarted();
        return p;
    }
    private static Site crate(int x){return new Site(x,70,4,EngineerLoot.ROOT);}
    private static GemLedger.Account career(PortalRecord p){
        var a=new GemLedger.Account(p,RULES);
        for(int i=0;i<6;i++)assertTrue(a.stamp(p,new Site(i,70,3,TABLE),3,new CompoundTag()));
        assertFalse(a.stamp(p,crate(0),9,new CompoundTag()));
        a.beginField(p);
        for(int i=0;i<2;i++)assertTrue(a.stamp(p,crate(i),9,new CompoundTag()));
        assertFalse(a.stamp(p,crate(2),9,new CompoundTag()));
        return a;
    }
    @Test void bothCratesUseOriginalSizeOnlyPayDeliveredAndPersist() throws Exception {
        for(String job:FieldEdition.JOBS){
            var p=start(1,job);
            var a=career(p);
            a.memorial("grave_nino_4416");
            var l=new GemLedger();
            assertTrue(l.register(a));
            p.generationComplete();
            assertEquals(1080,a.totalUnits());
            assertEquals(1080-549-108,a.remainingUnits());
            assertNull(l.open(p,crate(0),8,p.id(),0));
            assertNull(l.open(p,crate(2),9,p.id(),0));
            var first=l.open(p,crate(0),9,p.id(),0);
            assertTrue(first.career());
            var stick=FieldStock.career("immersiveengineering:stick_treated",Offer.PASS);
            var plan=first.hold(List.of(new Line(stick,64)));
            assertTrue(plan.held().units()>18);
            first.finish(false,stick.charge(1));
            assertEquals(1080-549-108-18,a.remainingUnits());
            var root=GemLedgerTest.round(l.save(new CompoundTag()));
            assertEquals(9,root.getInt("Version"));
            var restored=GemLedger.load(root);
            var snapshot=restored.snapshot(p);
            var field=snapshot.getAsJsonObject("field");
            assertEquals(1,field.get("opened").getAsInt());
            assertEquals(675,field.get("total36").getAsInt());
            assertEquals(405,snapshot.get("remaining36").getAsInt());
            assertTrue(restored.open(p,crate(0),9,p.id(),0).suppressReplay(new ArrayList<>()));
            assertTrue(restored.pending(p,crate(1),9,p.id()));
            assertFalse(restored.pending(p,crate(0),9,p.id()));
        }
    }
    @Test void invalidStockAndMissingSitesCannotBecomeFreshAccounts(){
        var p=start(1,"engineer");
        var l=new GemLedger();
        var a=career(p);
        assertFalse(a.permits("grave_the_gentleman_frog"));
        a.memorial("grave_nino_4416");
        assertThrows(IllegalStateException.class,()->a.memorial("grave_nino_4416"));
        assertTrue(l.register(a));
        for(String key:List.of("FieldV1","Sites","Paid","Graves","House","FieldCount")){
            var root=l.save(new CompoundTag());
            var row=root.getList("Accounts",Tag.TAG_COMPOUND).getCompound(0);
            switch(key){
                case "FieldV1" -> row.remove(key);
                case "FieldCount" -> root.putInt(key,0);
                case "Sites" -> row.getList(key,Tag.TAG_COMPOUND).remove(7);
                default -> row.getCompound("FieldV1").remove(key);
            }
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(root),key);
        }
    }
    @Test void signedCratesNeedCareerAndKeepExistingValueAndBan(){
        var p=start(3,FieldEdition.VERSION);
        var a=new GemLedger.Account(p,RULES);
        a.beginField(p);
        assertFalse(a.stamp(p,crate(0),9,new CompoundTag()));
        String id="immersiveengineering:blueprint";
        assertSame(Offer.BLOCK,FieldStock.career(id,Offer.BLOCK));
        assertEquals(288,FieldStock.career(id,Offer.PASS).price());
        assertEquals(410,FieldStock.career(id,new Offer(Group.BULK,410,0,0,false)).price());
    }
    @Test void memorialOnlyAndGrowthProfileShareOneRestartSafeLedger() throws Exception {
        var p=start(3,FieldEdition.VERSION);
        var a=new GemLedger.Account(p,RULES);
        a.beginField(p);
        a.enableFloor();
        assertFalse(a.permits("grave_tem_187"));
        assertTrue(a.permits("grave_fubuki_banzai"));
        a.memorial("grave_fubuki_banzai");
        assertFalse(a.permits("grave_somfunambulist"));
        var ledger=new GemLedger();
        assertTrue(ledger.register(a));
        p.generationComplete();
        var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
        var report=restored.snapshot(p);
        assertEquals(3,report.get("looseDiamonds").getAsInt());
        assertEquals(3240-2145,report.get("remaining36").getAsInt());
    }
    @Test void materialAllocationSeesHouseBeforeCratesAreSigned() throws Exception {
        var p=start(1,"electrician");
        var a=new GemLedger.Account(p,RULES);
        a.beginField(p);
        assertEquals(108,a.prepare(p,new StructureMaterials.Rules(true,30),List.of(),List.of()).reserved36());
        assertFalse(a.stamp(p,new Site(2,70,3,TABLE),3,new CompoundTag()));
        assertTrue(a.stamp(p,crate(0),9,new CompoundTag()));
        var ledger=new GemLedger();
        assertThrows(IllegalArgumentException.class,()->ledger.register(a));
        assertTrue(a.stamp(p,crate(1),9,new CompoundTag()));
        assertTrue(ledger.register(a));
        p.generationComplete();
        var restored=GemLedger.load(GemLedgerTest.round(ledger.save(new CompoundTag())));
        assertEquals(972,restored.snapshot(p).get("remaining36").getAsInt());
        assertTrue(restored.pending(p,crate(0),9,p.id()));
    }
    @Test void constrainedPhysicalStockCannotRaiseDiamondOrApexCeilings(){
        var excluded=new TreeSet<String>();
        FieldTemplates.ALL.forEach((id,s)->{if(!s.house())excluded.add(id);});
        for(int tier=1;tier<=5;tier++)for(long seed=0;seed<128;seed++){
            int cap=tier==1?1620:GemBudget.units(GemLedgerTest.PALACE,tier);
            var stock=new FieldStock(tier==1?FieldEdition.CHERRY.get(2):GemLedgerTest.PALACE,tier,
                    tier==1?FieldTemplates.house("engineer",seed).id():"",seed);
            var limits=BuildingBudget.limits(cap,tier,15);
            for(var site:FieldTemplates.graves(tier))if(stock.permits(site.name(),Usage.ZERO,0,limits))
                excluded.remove(site.name());
        }
        assertEquals(Set.of("grave_mike_and_rory","grave_the_gentleman_frog","grave_tem_187"),excluded);
    }
    @Test void lateDebitsCannotStripOrDoubleChargeWholePlots() throws Exception {
        var p=start(3,FieldEdition.VERSION);
        var a=new GemLedger.Account(p,RULES);
        a.beginField(p);
        assertTrue(a.permits("grave_somfunambulist"));
        assertTrue(a.permits("grave_feral"));
        a.memorial("grave_feral");
        a.memorial("grave_somfunambulist");
        var ledger=new GemLedger();
        assertTrue(ledger.register(a));
        assertFalse(a.permits("grave_feral"));
        p.generationComplete();
        var root=GemLedgerTest.round(ledger.save(new CompoundTag()));
        var restored=GemLedger.load(root);
        assertEquals(3240-1035-1278,restored.snapshot(p).get("remaining36").getAsInt());
        var n=root.getList("Accounts",Tag.TAG_COMPOUND).getCompound(0).getCompound("FieldV1");
        n.getList("Graves",Tag.TAG_STRING).add(StringTag.valueOf("grave_feral"));
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(root));
    }
}
