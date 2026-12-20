package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.StructureMaterials.*;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingSettlementTest.SHARED;
import static dev.expedition.bridge.content.wda.GemLedgerTest.*;
import static dev.expedition.bridge.content.wda.TierCatalogTest.portal;
import static dev.expedition.bridge.content.wda.StructureMaterialTest.*;
import static dev.expedition.bridge.content.wda.DisplayRewardsTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ReviewedSourcesTest {
    private static final String POTION="minecraft:potion", HEAL="minecraft:strong_healing", REGEN="minecraft:strong_regeneration";
    private static Evidence bottle(int x,String key){
        return new Evidence(new Point(x,70,3),Origin.FRAME,POTION,1,-1,new UUID(45,x),key);
    }
    private static CompoundTag tag(String key){
        var n=new CompoundTag();n.putString("Potion",key);return n;
    }
    @Test void bottleIdentitySurvivesDeliveryAndRejectsExtraEffectsOrWrongSlot() {
        var original=bottle(2,HEAL);
        assertTrue(DisplayPlacement.matches(original,POTION,tag(HEAL)));
        assertFalse(DisplayPlacement.matches(original,POTION,tag(REGEN)));
        assertFalse(DisplayPlacement.matches(original,POTION,null));
        assertTrue(DisplayPlacement.matches(original,"minecraft:glass_bottle",null));
        assertFalse(DisplayPlacement.matches(original,"minecraft:glass_bottle",tag(HEAL)));
        var extra=tag(HEAL);extra.put("CustomPotionEffects",new ListTag());
        assertThrows(IllegalStateException.class,()->DisplayPlacement.matches(original,POTION,extra));
        assertEquals("",DisplayPlacement.potionKey(Origin.FRAME,POTION,tag("minecraft:water")));
        assertEquals("",DisplayPlacement.potionKey(Origin.FRAME,"minecraft:splash_potion",tag(HEAL)));
        assertThrows(IllegalArgumentException.class,()->bottle(2,"minecraft:healing"));
        assertThrows(IllegalArgumentException.class,()->frame(2,"potion"));
        assertThrows(IllegalArgumentException.class,()->item(3,Origin.CHEST,"hopper"));
        assertThrows(IllegalArgumentException.class,()->frame(3,"chainmail_boots"));
    }

    @Test void eachDeliveredBottleHasOnlyOnePriceAndInventoryAndStandRemainSeparate() {
        var list=List.of(HOPPER,bottle(2,HEAL),bottle(3,REGEN));
        var full=settle(5,list);
        assertEquals(252,full.debit().units());
        var small=DisplayRewards.plan(list,2,max(2),126);
        assertEquals(126,small.debit().units());
        assertEquals("keep",small.rows().get(0).reason());
        assertEquals("minecraft:glass_bottle",small.rows().get(1).delivered());
        assertEquals(18,small.rows().get(1).cost().units());
        assertEquals(Usage.ZERO,DisplayRewards.plan(list,1,max(1),0).debit());
        var installed=settle(4,List.of(HOPPER,frame(3,"hopper")));
        assertEquals(792,installed.debit().units());
        assertEquals(1,num(installed.snapshot(),"readOnlyCount"));
        var chain=item(4,Origin.HEAD,"chainmail_helmet");
        assertEquals("minecraft:air",DisplayRewards.plan(List.of(chain),1,max(1),107).rows().get(0).delivered());
        assertEquals(108,DisplayRewards.plan(List.of(chain),1,max(1),108).debit().units());
        assertEquals(Offer.PASS,BuildingBudget.quote(5,chain.item(),0,false,null,true));
    }

    @Test void v6KeepsOriginalPotionSignatureAndActualChargesAcrossFirstFillReplay() throws IOException {
        var p=portal(NEST,4);var ledger=new GemLedger();var a=new GemLedger.Account(p,SHARED);
        var site=new TechSupplies.Site(9,70,3,NORMAL);
        assertTrue(a.stamp(p,site,12,new CompoundTag()));
        a.prepare(p,ACTIVE,List.of(block(8,Kind.IRON_BLOCK)),List.of(bottle(1,HEAL),bottle(3,REGEN),HOPPER));
        assertTrue(ledger.register(a));p.generationComplete();
        var n=round(ledger.save(new CompoundTag()));assertEquals(6,n.getInt("Version"));
        var original=ledger.snapshot(p);
        var copy=GemLedger.load(n);
        assertEquals(original,copy.snapshot(p));
        var claim=copy.open(p,site,12,ID,4);
        claim.hold(List.of(new Line(BuildingBudget.quote(4,"minecraft:iron_ingot",0,false,null),12)));
        claim.finish(false,Usage.ZERO);
        var last=GemLedger.load(round(copy.save(new CompoundTag())));
        assertEquals(GemBudget.Decision.REPLAY,last.open(p,site,12,ID,4).decision);
        assertEquals(original.get("structureMaterials"),last.snapshot(p).get("structureMaterials"));
        assertEquals(num(original,"remaining36"),num(last.snapshot(p),"remaining36"));
        var account=n.getList("Accounts",10).getCompound(0);
        assertEquals(5,account.getInt("Mode"));
        n.putInt("Version",5);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        n.putInt("Version",6);account.putInt("Mode",4);assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        account.putInt("Mode",5);
        var data=account.getCompound("Materials");
        data.getList("Observed",10).getCompound(0).putString("Potion",REGEN);
        assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
    }

    @Test void oldAndNewReceiptsCoexistWithoutChangingOldRows() throws IOException {
        var l=new GemLedger();var p=portal(NEST,3);var a=new GemLedger.Account(p,SHARED);
        a.prepare(p,ACTIVE,List.of(),List.of(frame(1,"book")));assertTrue(l.register(a));p.generationComplete();
        var old=round(l.save(new CompoundTag()));assertEquals(5,old.getInt("Version"));
        var before=l.snapshot(p);
        var b=build(new UUID(71,73),2,28,PortalKind.EXPLORATION,BATH);
        var account=new GemLedger.Account(b,SHARED);
        var survey=account.prepare(b,SURVEY,List.of(),List.of(bottle(1,REGEN)));
        assertEquals(Usage.ZERO,survey.debit());
        assertTrue(l.register(account));b.generationComplete();
        var n=round(l.save(new CompoundTag()));
        assertEquals(6,n.getInt("Version"));
        assertTrue(n.getList("Accounts",10).contains(old.getList("Accounts",10).getCompound(0)));
        var copy=GemLedger.load(n);
        assertEquals(before,copy.snapshot(p));
        assertEquals(l.snapshot(b),copy.snapshot(b));
    }

    @Test void newFallbackCannotDisplaceAnExistingPremiumEvenOnRepeatedPieces() {
        var prior=frame(1,"netherite_hoe");
        var one=item(2,Origin.HEAD,"turtle_helmet");
        var two=item(3,Origin.HEAD,"turtle_helmet");
        int budget=DisplayRewards.price(prior).offer().price();
        var original=DisplayRewards.plan(List.of(prior),5,max(5),budget);
        var both=DisplayRewards.plan(List.of(one,prior,two),5,max(5),budget);
        assertEquals("keep",original.rows().get(0).reason());
        assertEquals(original.rows(),both.rows().subList(0,1));
        assertEquals(original.debit(),both.debit());
        assertEquals(2,both.rows().stream().filter(DisplayRewards.Decision::changed).count());
        assertEquals(both,DisplayRewards.plan(List.of(two,one,prior),5,max(5),budget));
    }

    @Test void pairOwnershipIsUniqueAndWorksAcrossChunkEdges() {
        var a=new Point(15,60,7);var b=new Point(16,60,7);
        var c=new Point(17,60,7);var d=new Point(15,61,7);
        assertEquals(Set.of(a),MaterialCapture.pairedPower(Set.of(a),Set.of(b)));
        assertTrue(MaterialCapture.pairedPower(Set.of(a,c),Set.of(b)).isEmpty());
        assertTrue(MaterialCapture.pairedPower(Set.of(a),Set.of(b,d)).isEmpty());
        assertTrue(MaterialCapture.pairedPower(Set.of(a),Set.of(c)).isEmpty());
        assertTrue(MaterialCapture.pairedPower(Set.of(),Set.of(b)).isEmpty());
        assertEquals(Set.of(c),MaterialCapture.pairedPower(Set.of(a,c),Set.of(new Point(18,60,7))));
    }

    private static List<Source> roof(){
        var rows=new ArrayList<Source>();
        for(int i=0;i<184;i++)rows.add(new Source(new Point(i%23,95,i/23),Kind.REDSTONE_BLOCK));
        return rows;
    }
    @Test void roofPowerSharesRealBalanceWithChestsAndHasARegisteredNonResourceFallback() throws IOException {
        int[] kept={0,1,2,3,5};
        assertEquals(972,Kind.REDSTONE_BLOCK.value.units());
        assertEquals("expedition_bridge:temple_power",Kind.REDSTONE_BLOCK.replacement);
        for(int tier=1;tier<=5;tier++) {
            var p=portal(InfestedLayout.TARGET,tier);var l=new GemLedger();var a=new GemLedger.Account(p,SHARED);
            var r=a.prepare(p,ACTIVE,roof(),List.of());
            int expected=kept[tier-1];
            assertEquals(expected,num(r.snapshot(),"powerKept"));
            assertEquals(184-expected,num(r.snapshot(),"powerReplaced"));
            assertEquals(expected*972,r.debit().units());
            assertEquals(expected*972,num(r.snapshot(),"power36"));
            assertTrue(l.register(a));p.generationComplete();
            var n=round(l.save(new CompoundTag()));
            assertEquals(6,n.getInt("Version"));
            var copy=GemLedger.load(n);
            assertEquals(l.snapshot(p),copy.snapshot(p));
            var snapshot=copy.snapshot(p);
            assertEquals(num(snapshot,"cap36")-expected*972,num(snapshot,"remaining36"));
            var ac=n.getList("Accounts",10).getCompound(0);
            ac.getCompound("Materials").getList("Blocks",10).getCompound(0).putString("Result","OBSERVED");
            assertThrows(IllegalArgumentException.class,()->GemLedger.load(n));
        }
    }

    @Test void untouchedSurveyAndNoSettlementOutsideTemple() {
        var p=portal(NEST,3);var a=new GemLedger.Account(p,SHARED);
        assertThrows(IllegalArgumentException.class,()->a.prepare(p,ACTIVE,roof(),List.of()));
        var t=portal(InfestedLayout.TARGET,3);
        var r=new GemLedger.Account(t,SHARED).prepare(t,SURVEY,roof(),List.of());
        assertEquals(Usage.ZERO,r.debit());
        assertEquals(184,num(r.snapshot(),"lampPairs"));
        assertEquals(0,num(r.snapshot(),"powerReplaced"));
        assertEquals(0,num(r.snapshot(),"powerKept"));
        assertTrue(r.plan().rows().stream().noneMatch(Row::replace));
    }

    @Test void depositsAndDisplaysTakePrecedenceAndSupplyReservationsCannotBeOverspent() {
        var rows=roof();
        rows.add(block(15,Kind.IRON_BLOCK));
        var limits=BuildingBudget.limits(150*36,4,15);
        var r=MaterialReceipt.allocate(ACTIVE,rows,List.of(frame(1,"amethyst_cluster")),4,limits,0,true);
        assertEquals(Kind.IRON_BLOCK,r.plan().rows().get(0).source().kind());
        assertEquals(36*36+270,r.debit().units());
        assertEquals(0,num(r.snapshot(),"powerKept"));
        var held=MaterialReceipt.allocate(ACTIVE,rows,List.of(frame(1,"amethyst_cluster")),4,limits,limits.units()-9,true);
        assertEquals(9,held.debit().units());
        assertEquals("minecraft:purple_dye",held.displays().rows().get(0).delivered());
        assertEquals(held,MaterialReceipt.load(held.save(),4,limits,0));
    }

    private static JsonObject fixture(String path) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("../"+path))).getAsJsonObject();
    }
    private static String str(JsonObject o,String k){return o.get(k).getAsString();}
    private static Point at(JsonObject o){
        var p=o.getAsJsonArray("pos");
        return new Point((int)Math.floor(p.get(0).getAsDouble()),(int)Math.floor(p.get(1).getAsDouble()),
                (int)Math.floor(p.get(2).getAsDouble()));
    }
    private static Evidence source(JsonObject s,String slot,String item,String potion){
        return new Evidence(at(s),Origin.valueOf(slot.toUpperCase(Locale.ROOT)),item,1,-1,new UUID(5,num(s,"index")),potion);
    }
    private static String file(JsonObject o){
        return str(o,"folder")+"/"+str(o,"template").replace(".nbt","");
    }

    @Test void allReviewedSlotsCompeteWithOldDisplaysAndPhysicalSourcesPerPiece() throws IOException {
        var data=fixture("loot-budget/contents/results.json");
        var catalog=data.getAsJsonArray("catalog");
        var legacy=fixture("loot-budget/displays/sites.json").getAsJsonArray("slots");
        var deposits=fixture("loot-static-sources-review/results.json").getAsJsonArray("recoverableBlocks");
        var examples=new TreeMap<String,List<Evidence>>();
        var ids=new TreeSet<String>();
        int total=0,slots=0,skipped=0;
        for(var p:data.getAsJsonArray("pieces")) {
            var piece=p.getAsJsonObject();
            for(var raw:piece.getAsJsonArray("slots")) {
                var s=raw.getAsJsonObject();
                var quote=catalog.get(num(s,"code")).getAsJsonObject();
                if(!str(quote,"source").equals("display"))continue;
                var id=str(quote,"id");
                var potion=id.equals(POTION)?"minecraft:"+str(quote,"variant"):"";
                if(!str(quote,"track").equals("review-display")) {
                    assertFalse(DisplayRewards.tracks(Origin.valueOf(str(s,"slot").toUpperCase(Locale.ROOT)),id,potion));
                    skipped++;continue;
                }
                var e=source(s,str(s,"slot"),id,potion);
                assertTrue(DisplayRewards.reviewed(e));
                int price=DisplayRewards.price(e).offer().price();
                assertEquals(num(quote,"review36"),price);
                total+=price;slots++;ids.add(id);
                examples.computeIfAbsent(str(piece,"template"),k->new ArrayList<>()).add(e);
            }
        }
        assertEquals(12,examples.size());assertEquals(10,ids.size());assertEquals(28,slots);
        assertEquals(169*36,total);assertEquals(102,skipped);
        var blocks=new HashMap<String,List<Source>>();
        for(var raw:legacy) {
            var s=raw.getAsJsonObject();var list=examples.get(file(s));
            if(list!=null)list.add(source(s,str(s,"origin"),str(s,"item"),""));
        }
        for(var raw:deposits) {
            var b=raw.getAsJsonObject();
            if(examples.containsKey(file(b)))blocks.computeIfAbsent(file(b),k->new ArrayList<>())
                    .add(new Source(at(b),Kind.valueOf(str(b,"block").substring(10).toUpperCase(Locale.ROOT))));
        }
        var report=new JsonArray();
        for(int sites:List.of(1,7,17,41))for(int tier=1;tier<=5;tier++)for(int mask:List.of(0,15)) {
            int kept=0,replaced=0,empty=0,priorKept=0,nowKept=0,priorBlocks=0,nowBlocks=0;
            for(var entry:examples.entrySet()) {
                var items=entry.getValue();
                var old=items.stream().filter(e->!DisplayRewards.reviewed(e)).toList();
                var sourceBlocks=blocks.getOrDefault(entry.getKey(),List.of());
                String target="dungeons_arise:"+entry.getKey().split("/")[0];
                var limits=BuildingBudget.limits(TierCatalog.units(target,tier,sites),tier,mask);
                var before=MaterialReceipt.allocate(ACTIVE,sourceBlocks,old,tier,limits,0,!old.isEmpty());
                var after=MaterialReceipt.allocate(ACTIVE,sourceBlocks,items,tier,limits,0,true);
                assertEquals(after,MaterialReceipt.load(after.save(),tier,limits,0));
                assertTrue(after.debit().fits(limits) && after.debit().units()<=after.plan().ceiling());
                assertEquals(before.displays().rows(),after.displays().rows().stream()
                        .filter(d->!DisplayRewards.reviewed(d.source())).toList());
                priorKept+=before.displays().rows().stream().filter(d->!d.changed()).count();
                priorBlocks+=before.plan().rows().stream().filter(r->r.result()==Result.KEEP).count();
                nowBlocks+=after.plan().rows().stream().filter(r->r.result()==Result.KEEP).count();
                for(var d:after.displays().rows()) {
                    if(!DisplayRewards.reviewed(d.source())){if(!d.changed())nowKept++;continue;}
                    if(!d.changed())kept++;
                    else if(d.delivered().equals("minecraft:air"))empty++;
                    else replaced++;
                }
            }
            assertEquals(28,kept+replaced+empty);
            var row=new JsonObject();
            row.addProperty("sites",sites);row.addProperty("tier",tier);row.addProperty("mask",mask);
            row.addProperty("kept",kept);row.addProperty("substituted",replaced);row.addProperty("empty",empty);
            row.addProperty("oldKeptBefore",priorKept);row.addProperty("oldKeptAfter",nowKept);
            row.addProperty("blocksKeptBefore",priorBlocks);row.addProperty("blocksKeptAfter",nowBlocks);
            report.add(row);
        }
        var dir=Files.createDirectories(Path.of("build/reports"));
        Files.writeString(dir.resolve("b4-reviewed-slots.json"),report.toString()+"\n");
    }
}
