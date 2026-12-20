package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.GemBudget.Decision;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSettlementTest {
    static final GemBudget.Rules SHARED=new GemBudget.Rules(15,true);
    static final Offer NUGGET=quote(3,"minecraft:iron_nugget",0,false,null);
    static final Offer BOOK=quote(3,"minecraft:book",0,false,null);
    static final String TREASURE=ROOT.replace("_barrels","_treasure");

    @Test void mixedDoubleChestAcrossChunksBillsEachHalfOnceInEitherOrder() throws IOException {
        var normal=new TechSupplies.Site(15,70,3,ROOT.replace("_barrels","_normal"));
        var treasure=new TechSupplies.Site(16,70,3,TREASURE);
        for(boolean automaticFirst:List.of(true,false)) {
            var p=stage(3);
            var l=new GemLedger();
            var a=new GemLedger.Account(p,SHARED);
            var left=new CompoundTag();var right=new CompoundTag();
            assertTrue(a.stamp(p,normal,0,left));
            assertTrue(a.stamp(p,treasure,0,right));
            assertFalse(a.stamp(p,normal,0,new CompoundTag()));
            assertTrue(l.register(a));
            p.generationComplete();
            assertNull(GemLedger.marker(left,treasure,p));
            assertNull(GemLedger.marker(right,normal,p));
            assertNull(l.open(p,new TechSupplies.Site(15,70,3,TREASURE),0,ID,4));
            var first=automaticFirst?normal:treasure;
            var second=automaticFirst?treasure:normal;
            var fill=l.open(p,first,0,ID,automaticFirst?0:4);
            assertEquals(automaticFirst?Decision.NONE:Decision.HOLD,fill.decision);
            var rows=List.of(new Line(BOOK,3));
            fill.finish(!automaticFirst,fill.hold(rows).held());
            var restored=GemLedger.load(round(l.save(new CompoundTag())));
            var replay=restored.open(p,first,0,ID,4);
            assertEquals(Decision.REPLAY,replay.decision);
            assertEquals(0,replay.hold(rows).kept()[0]);
            var other=restored.open(p,second,0,ID,automaticFirst?4:0);
            assertEquals(automaticFirst?Decision.HOLD:Decision.NONE,other.decision);
            other.finish(automaticFirst,other.hold(rows).held());
            assertEquals(GemBudget.units(TOWERS,3)-10*UNIT,other.account.remainingUnits());
            assertEquals(Decision.REPLAY,restored.open(p,second,0,ID,4).decision);
        }
    }

    static GemLedger.Account issueShared(GemLedger ledger,PortalRecord portal,int count) {
        var a=new GemLedger.Account(portal,SHARED);
        for(int i=0;i<count;i++)assertTrue(a.stamp(portal,site(i),17,new CompoundTag()));
        assertTrue(ledger.register(a));
        assertFalse(a.stamp(portal,site(count),17,new CompoundTag()));
        portal.generationComplete();
        return a;
    }

    @Test void newPilotStandaloneLegacyOnlyOrExplicitlyCombined() throws IOException {
        var json=JsonParser.parseString(Files.readString(Path.of("../loot-budget/settlement/pilot-pack/data/expedition_bridge/expedition_tech/settlement.json")));
        assertNull(TechSupplyPilot.budget(null,null));
        assertEquals(RULES,TechSupplyPilot.budget(json,null));
        assertEquals(SHARED,TechSupplyPilot.budget(json,json));
        assertEquals(SHARED,TechSupplyPilot.budget(null,json));
        var conflict=json.deepCopy().getAsJsonObject();
        conflict.addProperty("share_percent",20);
        assertThrows(IllegalArgumentException.class,()->TechSupplyPilot.budget(json,conflict));
        assertEquals(2970,GemBudget.units(TOWERS,2));
        assertEquals(720*UNIT,GemBudget.units(PALACE,5));
    }

    @Test void unpricedItemsAndQualityBoundaries() {
        assertSame(Offer.PASS,quote(3,"minecraft:filled_map",4,true,null));
        assertSame(Offer.PASS,quote(3,"mod:quest",0,false,null));
        assertSame(Offer.PASS,quote(4,"minecraft:chainmail_chestplate",0,false,null));
        assertSame(Offer.PASS,quote(4,"minecraft:iron_sword",0,false,"other:relic"));
        assertSame(Offer.BLOCK,quote(2,"silentgear:crimson_steel_dust",0,false,"other:relic"));
        assertSame(Offer.BLOCK,quote(2,"minecraft:enchanted_book",2,true,null));
        assertSame(Offer.BLOCK,quote(1,"minecraft:iron_sword",0,false,"apotheosis:common"));
        assertSame(Offer.BLOCK,quote(5,"minecraft:iron_sword",0,false,"apotheosis:ancient"));
        assertEquals(80*UNIT,quote(5,"minecraft:diamond_chestplate",5,false,"apotheosis:mythic").price());
        assertEquals(20*UNIT,quote(3,"minecraft:iron_sword",3,false,"apotheosis:rare").price());
        assertEquals(8*UNIT,quote(3,"minecraft:enchanted_book",3,true,null).price());
        assertEquals(1,quote(3,"minecraft:enchanted_book",1,false,null).charge(1).books());
        assertEquals(0,BOOK.charge(5).books());
    }

    @Test void finalNbtQualityIsReadWithoutEditingTags() {
        var book=new CompoundTag();var spells=new ListTag();
        var mending=new CompoundTag();mending.putString("id","minecraft:mending");mending.putShort("lvl",(short)1);
        var power=new CompoundTag();power.putString("id","minecraft:power");power.putShort("lvl",(short)4);
        spells.add(mending);spells.add(power);book.put("StoredEnchantments",spells);
        var before=book.copy();
        assertSame(Offer.BLOCK,GoodsFill.quote(2,"minecraft:enchanted_book",book,"minecraft:mending"::equals));
        assertEquals(11*UNIT,GoodsFill.quote(3,"minecraft:enchanted_book",book,"minecraft:mending"::equals).price());
        assertEquals(before,book);
        var tag=new CompoundTag();tag.put("Enchantments",spells);
        var affix=new CompoundTag();tag.put("affix_data",affix);
        assertEquals(13*UNIT,GoodsFill.quote(3,"minecraft:iron_sword",tag,k->false).price());
        affix.putString("rarity","apotheosis:epic");
        assertSame(Offer.BLOCK,GoodsFill.quote(3,"minecraft:iron_sword",tag,k->false));
        assertEquals(31*UNIT,GoodsFill.quote(4,"minecraft:iron_sword",tag,k->false).price());
        tag.put("BlockEntityTag",new CompoundTag());
        assertSame(Offer.PASS,GoodsFill.quote(3,"minecraft:iron_sword",tag,k->false));
    }

    @Test void shareBorrowingOnlyForOtherwiseEmptySites() {
        var cap=limits(TOWERS,1,0);
        var iron=new Line(quote(1,"minecraft:iron_ingot",0,false,null),9);
        assertArrayEquals(new int[]{1},plan(List.of(iron),cap,Usage.ZERO,0,1,80).kept());
        assertArrayEquals(new int[]{0,1},plan(List.of(iron,new Line(Offer.PASS,1)),cap,Usage.ZERO,0,1,80).kept());
        var spent=BOOK.charge(42);
        assertArrayEquals(new int[]{0},plan(List.of(iron),cap,spent,0,1,80).kept());
    }

    @Test void noBypassThroughGrowthDustApexSalvageOrSecondary() {
        var dust=quote(3,"silentgear:crimson_steel_dust",0,false,null);
        var apex=quote(3,"minecraft:netherite_scrap",0,false,null);
        var gear=quote(3,"minecraft:diamond_chestplate",0,false,null);
        var loose=quote(3,"minecraft:diamond",0,false,null);
        var book=quote(3,"minecraft:enchanted_book",1,false,null);
        var lines=List.of(new Line(dust,8),new Line(apex,8),new Line(gear,2),new Line(loose,9),new Line(book,8));
        for(int tier=1;tier<=2;tier++) {
            var h=plan(lines,limits(PALACE,tier,15),Usage.ZERO,0,1,0).held();
            assertEquals(0,h.apex()+h.gear()+h.growth());
            assertEquals(tier-1,h.loose());
            assertEquals(tier,h.books());
        }
        var p=plan(lines,limits(PALACE,3,15),Usage.ZERO,0,1,0);
        assertArrayEquals(new int[]{1,1,1,1,3},p.kept());
        assertEquals(9,p.held().potential());
        var side=quote(3,"minecraft:golden_apple",0,false,null);
        var extras=plan(List.of(new Line(side,64)),limits(TOWERS,3,15),Usage.ZERO,0,1,0);
        assertEquals(5,extras.kept()[0]);
        assertEquals(20*UNIT,extras.held().secondary());
    }

    @Test void oneTimeGroupDrawAndUnopenedWeight() {
        var roots=List.of(TREASURE,ROOT,ROOT);
        assertEquals(gates(roots,3,17),gates(roots,3,17));
        for(int i=0;i<300;i++)assertEquals(0,gates(roots,2,i)&3);
        assertEquals(1,weight(ROOT));assertEquals(3,weight(TREASURE));
        var lines=List.of(new Line(BOOK,64));
        var cap=limits(TOWERS,1,0);
        int normal=plan(lines,cap,Usage.ZERO,0,weight(ROOT),20).kept()[0];
        int priority=plan(lines,cap,Usage.ZERO,0,weight(TREASURE),20).kept()[0];
        assertTrue(priority>normal && normal>=1);
        assertEquals(45,plan(lines,cap,Usage.ZERO,0,1,0).kept()[0]);
        assertEquals(41,plan(lines,cap,Usage.ZERO,4,1,0).kept()[0]);
    }

    @Test void countedSlotsAreBoundedByOriginalOffersAndRespectTags() {
        var rows=List.of(new GoodsFill.Portion<>("book",BOOK,2),new GoodsFill.Portion<>("book",BOOK,4),
                new GoodsFill.Portion<>("gear/1",NUGGET,4));
        var slots=List.of(new GoodsFill.Slot<>("book",1),new GoodsFill.Slot<>("book",3),
                new GoodsFill.Slot<>("gear/2",4),new GoodsFill.Slot<>("gear/1",33));
        assertEquals(BOOK.charge(4).plus(NUGGET.charge(4)),GoodsFill.delivered(rows,slots,String::equals));
        assertEquals(Usage.ZERO,GoodsFill.delivered(rows,List.of(),String::equals));
    }

    @Test void orderAndPartialArrivalPreserveSharedBalance() throws IOException {
        var ledger=new GemLedger();var p=stage(2);
        var a=issueShared(ledger,p,4);
        assertNull(ledger.open(p,site(0),18,ID,6));
        var first=ledger.open(p,site(0),17,ID,6);
        var second=ledger.open(p,site(1),17,ID,6);
        assertEquals(Decision.OVER_BUDGET,ledger.open(p,site(2),17,ID,4).decision);
        var rows=List.of(new Line(NUGGET,20));
        assertEquals(20,first.hold(rows).kept()[0]);
        assertThrows(IllegalStateException.class,()->first.hold(rows));
        var next=second.hold(rows);
        assertEquals(2970-12*UNIT-40*16,a.remainingUnits());
        assertEquals(6,second.finish(true,next.held()));
        assertEquals(0,first.finish(false,NUGGET.charge(3)));
        assertEquals(0,second.finish(false,Usage.ZERO));
        int left=2970-6*UNIT-23*16;
        assertEquals(left,a.remainingUnits());
        var restored=GemLedger.load(round(ledger.save(new CompoundTag())));
        var replay=restored.open(p,site(0),17,ID,6);
        assertEquals(Decision.REPLAY,replay.decision);
        assertArrayEquals(new int[]{0,2},replay.hold(List.of(new Line(NUGGET,1),new Line(Offer.PASS,2))).kept());
        assertEquals(0,replay.finish(true));
        assertEquals(left,replay.account.remainingUnits());
        var last=restored.open(p,site(3),17,ID,6);
        assertEquals(6,last.finish(true,last.hold(rows).held()));
        assertEquals(left-6*UNIT-20*16,last.account.remainingUnits());
    }

    @Test void fullBoxAndRejectedGemCannotCreditOtherBoxOrRepeat() {
        var l=new GemLedger();var p=stage(1);var a=issueShared(l,p,3);
        var r=l.open(p,site(0),17,ID,6);
        assertEquals(Decision.OVER_TIER,r.decision);
        var plan=r.hold(List.of(new Line(BOOK,6)));
        assertEquals(6,plan.kept()[0]);
        assertEquals(39*UNIT,a.remainingUnits());
        assertThrows(IllegalArgumentException.class,()->r.finish(false,BOOK.charge(7)));
        r.finish(false,Usage.ZERO);
        assertEquals(45*UNIT,a.remainingUnits());
        assertEquals(Decision.REPLAY,l.open(p,site(0),17,ID,0).decision);
        var unverified=l.open(p,site(1),17,ID,-1);
        assertEquals(Decision.UNVERIFIED,unverified.decision);
        unverified.finish(false,unverified.hold(List.of(new Line(BOOK,5))).held());
        assertEquals(40*UNIT,a.remainingUnits());
        var last=l.open(p,site(2),17,ID,4);
        assertEquals(36,last.hold(List.of(new Line(BOOK,64))).kept()[0]);
        assertEquals(0,a.remainingUnits());
        last.finish(false,Usage.ZERO);
        assertEquals(40*UNIT,a.remainingUnits());
    }

    @Test void oldGemOnlyAndNewBuildingShareFileButNeverAnAccount() throws IOException {
        var l=new GemLedger();var old=stage(1);
        issue(l,old,2);
        var saved=l.save(new CompoundTag());
        assertEquals(1,saved.getInt("Version"));
        var mixed=GemLedger.load(round(saved));
        var q=build(new UUID(32,76),2,44,PortalKind.UNSTABLE);
        issueShared(mixed,q,3);
        var none=mixed.open(q,site(0),17,q.id(),0);
        assertEquals(Decision.NONE,none.decision);
        assertEquals(BOOK.charge(5),none.hold(List.of(new Line(BOOK,5))).held());
        // Persist while the first fill is still pending. Reload cannot forgive or reserve again.
        var data=round(mixed.save(new CompoundTag()));
        assertEquals(2,data.getInt("Version"));
        var restored=GemLedger.load(data);
        var oldClaim=restored.open(old,site(0),17,ID,4);
        assertFalse(oldClaim.settlesGoods());
        assertEquals(4,oldClaim.finish(true));
        var replay=restored.open(q,site(0),17,q.id(),4);
        assertEquals(Decision.REPLAY,replay.decision);
        assertEquals(2970-5*UNIT,replay.account.remainingUnits());
        var more=restored.open(q,site(1),17,q.id(),0);
        assertEquals(none.account.remainingUnits(),more.account.remainingUnits());
        assertEquals(mixed.open(q,site(1),17,q.id(),0).hold(List.of(new Line(BOOK,64))).held(),
                more.hold(List.of(new Line(BOOK,64))).held());
    }

    @Test void rejectMissingModeBadMasksIncorrectOrUnspentGoods() {
        var l=new GemLedger();var p=stage(1);
        issueShared(l,p,2);
        var data=l.save(new CompoundTag());
        var a=data.getList("Accounts",Tag.TAG_COMPOUND).getCompound(0);
        a.remove("Mode");assertThrows(IllegalArgumentException.class,()->GemLedger.load(data));
        a.putInt("Mode",1);a.putInt("Gates",16);
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(data));
        a.putInt("Gates",0);
        var site=a.getList("Sites",Tag.TAG_COMPOUND).getCompound(0);
        site.remove("Goods");assertThrows(IllegalArgumentException.class,()->GemLedger.load(data));
        site.putIntArray("Goods",BOOK.charge(1).fields());
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(data));
        site.putBoolean("Used",true);site.putInt("Paid",4);
        site.putIntArray("Goods",BOOK.charge(42).fields());
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(data));
        site.putIntArray("Goods",BOOK.charge(41).fields());
        assertEquals(0,GemLedger.load(data).open(p,site(1),17,ID,4).account.remainingUnits());
        assertThrows(IllegalArgumentException.class,()->Usage.from(new int[]{-1,0,0,0,0,0,0,0,0}));
    }
}
