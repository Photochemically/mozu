package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.ai.attributes.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.ArmorSets.Family.*;
import static dev.expedition.exchange.ArmorSets.Slot.*;

class ArmorSetsTest {
    private static JsonObject table() throws Exception { return CatalogTest.read("armor_sets","suits"); }
    private static ArmorSets rules() throws Exception { return ArmorSets.read(table()); }
    private static Piece piece(Family f,Slot s,boolean marked) {return new Piece(new Part(f,s),marked);}
    private static Outfit outfit(Family head,Family chest,Family legs,Family feet,int mask) {
        var map=new EnumMap<Slot,Piece>(Slot.class);
        int index=0;
        for(Family f:new Family[]{head,chest,legs,feet}) {
            Slot slot=Slot.values()[index];
            if(f!=null)map.put(slot,piece(f,slot,(mask & (1<<index))!=0));
            index++;
        }
        return new Outfit(map);
    }

    @Test void configUsesExactFamiliesAndOnlyTheTwoRealDivingSlots() throws Exception {
        var a=rules();
        assertEquals(24,a.parts().size());
        assertEquals(7,a.parts().values().stream().map(Part::family).distinct().count());
        for(var f:Family.values())for(var s:Slot.values()) {
            var actual=a.parts().get(f.prefix+"_"+s.suffix);
            if(f.diving() && (s==CHEST||s==LEGS))assertNull(actual);
            else assertEquals(new Part(f,s),actual);
        }
        assertThrows(UnsupportedOperationException.class,()->a.parts().clear());
        var one=table();
        while(one.getAsJsonArray("sets").size()>1)one.getAsJsonArray("sets").remove(1);
        assertEquals(4,ArmorSets.read(one).parts().size());
    }

    @Test void badTablesDisableOnlyThisModuleAndNeverRetainPreviousBonuses() throws Exception {
        var data=ArmorWorkshopTest.files();
        var good=table();
        data.put("suits",good);
        var before=Catalog.load(data::get,data::containsKey,(n,e)->fail(e));
        assertEquals(24,before.sets().parts().size());
        for(var change:List.of("unknown","extra","wrong","duplicate","empty","syntax")) {
            var copy=good.deepCopy();
            var rows=copy.getAsJsonArray("sets");
            var row=rows.get(0).getAsJsonObject();
            switch(change) {
                case "unknown" -> row.addProperty("family","minecraft:iron");
                case "extra" -> row.addProperty("amp",4);
                case "wrong" -> row.addProperty("pair",50);
                case "duplicate" -> rows.add(row.deepCopy());
                case "empty" -> copy.add("sets",new JsonArray());
                case "syntax" -> copy=null;
            }
            data.put("suits",copy);
            var after=Catalog.load(data::get,data::containsKey,(n,e)->assertEquals("suits",n));
            assertEquals(List.of("suits"),after.invalid());
            assertEquals(ArmorSets.EMPTY,after.sets());
            assertEquals(before.catalog(),after.catalog());
            assertEquals(before.tempering(),after.tempering());
            assertEquals(before.service(),after.service());
        }
        data.remove("suits");
        var off=Catalog.load(data::get,data::containsKey,(n,e)->fail(e));
        assertEquals(ArmorSets.EMPTY,off.sets());
        assertTrue(off.invalid().isEmpty());
    }

    @Test void countIsBySlotAndNeverByNamespaceOrNameAlone() throws Exception {
        var a=rules();
        var id="create:copper_diving_helmet";
        assertNotNull(a.piece(id,HEAD,1,99,100,null));
        assertNull(a.piece(id,FEET,1,0,100,null));
        assertNull(a.piece(id,HEAD,2,0,100,null));
        assertNull(a.piece(id,HEAD,1,-1,100,null));
        assertNull(a.piece(id,HEAD,1,100,100,null));
        assertNull(a.piece(id,HEAD,1,0,0,null));
        assertNull(a.piece("foreign:copper_diving_helmet",HEAD,1,0,100,null));
        assertNull(a.piece("create:copper_backtank",CHEST,1,0,100,null));
        assertNull(a.piece("minecraft:netherite_boots",FEET,1,0,100,null));
        assertThrows(IllegalArgumentException.class,()->new Outfit(Map.of(HEAD,piece(STEEL,FEET,true))));
    }

    @Test void noBonusForOneOrMismatchedDivingAndNoExtraAtThree() {
        var odd=outfit(COPPER,STEEL,REALITY,NETHERITE,15).resolve();
        for(var f:Family.values())assertEquals(0,odd.power(f));
        assertFalse(odd.linked());
        for(var f:Family.values()) {
            if(f.diving())continue;
            assertEquals(f.pair,outfit(f,f,f,null,15).resolve().power(f));
            var full=outfit(f,f,f,f,15).resolve();
            assertEquals(f.pair*2,full.power(f));
            assertFalse(full.mixed());
        }
        assertEquals(1,outfit(THREAD,ETHERIUM,THREAD,ETHERIUM,15).resolve().power(ETHERIUM));
        assertFalse(outfit(STEEL,FARADAY,STEEL,FARADAY,15).resolve().linked());
    }

    @Test void allTwelveCrossPairsAndEverySlotAndEnchantmentPermutation() {
        int cases=0,links=0;
        for(var tech:List.of(STEEL,FARADAY,COPPER,NETHERITE))for(var mystic:List.of(THREAD,REALITY,ETHERIUM))
            for(int slots=0;slots<16;slots++) {
                if(Integer.bitCount(slots)!=2 || (tech.diving() && slots!=9))continue;
                for(int ench=0;ench<16;ench++) {
                    var look=outfit((slots&1)==0?mystic:tech,(slots&2)==0?mystic:tech,
                        (slots&4)==0?mystic:tech,(slots&8)==0?mystic:tech,ench).resolve();
                    boolean both=(tech==FARADAY?(ench&slots)==slots:(ench&slots)!=0) && (ench&~slots)!=0;
                    assertTrue(look.mixed());
                    assertEquals(both,look.linked());
                    assertEquals(tech.pair*(both?3:2)/2,look.power(tech));
                    assertEquals(mystic.pair,look.power(mystic));
                    for(var f:Family.values())if(f!=tech && f!=mystic)assertEquals(0,look.power(f));
                    if(both)links++;
                    cases++;
                }
            }
        assertEquals(672,cases);
        assertEquals(270,links);
    }

    @Test void bothFaradayPiecesNeedHalfLifeEvenWithAnInjectedBook() throws Exception {
        var a=rules();
        var head=a.piece("immersiveengineering:armor_faraday_helmet",HEAD,1,5,11,null);
        var boots=a.piece("immersiveengineering:armor_faraday_boots",FEET,1,6,13,null);
        var mix=outfit(null,THREAD,THREAD,null,2).replace(HEAD,head).replace(FEET,boots);
        assertEquals(75,mix.resolve().power(FARADAY));
        var fake=ArmorTags.apply(null,new Tempering.Mark("minecraft:unbreaking",3),null);
        for(int durability:List.of(11,13,15,16)){
            var bad=a.piece("immersiveengineering:armor_faraday_helmet",HEAD,1,durability/2+1,durability,fake);
            var worn=mix.replace(HEAD,bad).resolve();
            assertEquals(50,worn.power(FARADAY));
            assertTrue(SuitGuide.advice(worn).contains("半耐久"));
            assertTrue(mix.replace(HEAD,a.piece("immersiveengineering:armor_faraday_helmet",HEAD,1,
                durability/2,durability,null)).resolve().linked());
        }
    }

    @Test void actualAnvilEnchantmentsCountWithoutMutatingAnyTag() throws Exception {
        CompoundTag original=new CompoundTag();
        original.putInt("Damage",1);
        original.putString("displayName","耐久");
        assertFalse(ArmorSets.reinforced(original));
        var next=ArmorTags.apply(original,new Tempering.Mark("minecraft:unbreaking",1),1);
        var copy=next.copy();
        assertTrue(ArmorSets.reinforced(next));
        assertTrue(rules().piece("dimdoors:world_thread_boots",FEET,1,1,40,next).ready());
        assertEquals(copy,next);
        assertFalse(original.contains("Enchantments"));
        var ench=next.getList("Enchantments",Tag.TAG_COMPOUND);
        ench.add(ench.get(0).copy());
        assertFalse(ArmorSets.reinforced(next));
        ench.remove(1);
        ench.getCompound(0).putShort("lvl",(short)0);
        assertFalse(ArmorSets.reinforced(next));
        assertFalse(ArmorSets.reinforced(ArmorTags.apply(null,new Tempering.Mark("minecraft:protection",1),1)));
        var book=new CompoundTag();
        book.put("StoredEnchantments",copy.get("Enchantments"));
        assertFalse(ArmorSets.reinforced(book));
    }

    @Test void swapAdviceExplainsNativeAndMixedLossWithoutChangingOriginal() {
        for(var f:List.of(FARADAY,ETHERIUM)){
            var outfit=outfit(f,f,f,f,0);
            var preview=outfit.replace(LEGS,piece(REALITY,LEGS,true));
            assertTrue(SuitGuide.loss(outfit.resolve(),preview.resolve()).contains(f==ETHERIUM?"护盾":"低压防护"));
            assertEquals(4,outfit.resolve().count(f));
            assertEquals(3,preview.resolve().count(f));
        }
        var mixed=outfit(STEEL,THREAD,THREAD,STEEL,3);
        var both=mixed.resolve();
        var plain=mixed.replace(CHEST,piece(THREAD,CHEST,false)).resolve();
        assertTrue(SuitGuide.summary(both).contains("15%"));
        assertTrue(SuitGuide.advice(plain).contains("世界纤维"));
        assertTrue(SuitGuide.loss(both,plain).contains("联动中断"));
        assertEquals(0,mixed.replace(FEET,null).resolve().power(STEEL));
        assertEquals(15,both.power(STEEL));
    }

    @Test void eventMathCannotHealOrReplaceNativeImmunity() {
        var mix=outfit(NETHERITE,REALITY,REALITY,NETHERITE,3).resolve();
        assertEquals(7.6f,mix.heatDamage(10),0.0001f);
        assertEquals(8.4f,outfit(NETHERITE,null,null,NETHERITE,0).resolve().heatDamage(10),0.0001f);
        assertEquals(0,mix.heatDamage(0));
        assertEquals(0,mix.fallDistance(1));
        assertEquals(6,mix.fallDistance(8));
        assertEquals(4,outfit(REALITY,REALITY,REALITY,REALITY,0).resolve().fallDistance(8));
        assertEquals(8,outfit(null,null,null,null,0).resolve().fallDistance(8));
        assertEquals(10,outfit(COPPER,REALITY,REALITY,COPPER,15).resolve().heatDamage(10));
        assertTrue(Float.isNaN(mix.heatDamage(Float.NaN)));
    }

    // Exercise real vanilla modifier storage, not a mock: no stacking, save leakage or foreign removal.
    @Test void liveAttributeInstancesSurviveRefreshReloadAndCollision() {
        var stats=new EnumMap<Family,AttributeInstance>(Family.class);
        var writes=new AtomicInteger();
        for(var f:Family.values())stats.put(f,new AttributeInstance(
                new RangedAttribute("test",1,0,128),ignored->writes.incrementAndGet()));
        var other=new AttributeModifier(UUID.randomUUID(),"outside",.1,AttributeModifier.Operation.ADDITION);
        stats.get(STEEL).addPermanentModifier(other);
        var steel=outfit(STEEL,THREAD,THREAD,STEEL,15).resolve();
        var empty=outfit(null,null,null,null,0).resolve();
        assertFalse(SuitEffects.reconcile(steel,stats::get,false));
        assertEquals(1,writes.get());
        assertTrue(SuitEffects.reconcile(steel,stats::get,true));
        assertEquals(1.25,stats.get(STEEL).getValue(),1e-8);
        assertEquals(1.04,stats.get(THREAD).getValue(),1e-8);
        int count=writes.get();
        for(int n=0;n<64;n++)assertTrue(SuitEffects.reconcile(steel,stats::get,true));
        assertTrue(SuitEffects.reconcile(steel,stats::get,false));
        assertEquals(count,writes.get());
        var id=stats.get(THREAD).getModifiers().iterator().next().getId();
        assertTrue(SuitEffects.reconcile(outfit(COPPER,ETHERIUM,ETHERIUM,COPPER,3).resolve(),stats::get,true));
        assertEquals(1.24,stats.get(COPPER).getValue(),1e-8);
        assertEquals(2,stats.get(ETHERIUM).getValue());
        assertEquals(1,stats.get(THREAD).getValue());
        assertTrue(SuitEffects.reconcile(outfit(FARADAY,FARADAY,FARADAY,FARADAY,15).resolve(),stats::get,true));
        assertEquals(2,stats.get(FARADAY).getValue());
        assertTrue(SuitEffects.reconcile(empty,stats::get,true));
        assertTrue(stats.get(STEEL).hasModifier(other));
        assertEquals(1.1,stats.get(STEEL).getValue(),1e-8);
        var foreign=new AttributeModifier(id,"external",.5,AttributeModifier.Operation.ADDITION);
        stats.get(THREAD).addTransientModifier(foreign);
        assertFalse(SuitEffects.reconcile(steel,stats::get,true));
        assertSame(foreign,stats.get(THREAD).getModifier(id));
        assertFalse(SuitEffects.reconcile(steel,f->null,true));
    }
}
