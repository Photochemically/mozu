package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.Weaves.*;
import static dev.expedition.exchange.Weaves.Effect.*;
import static org.junit.jupiter.api.Assertions.*;

class SilentPartsTest {
    private static final Job PLAIN=new Job(64,false,false,80,100);
    static JsonObject table() throws Exception{return CatalogTest.read("gear_specialties","weaves");}
    static Weaves rules() throws Exception{return Weaves.read(table());}
    static Layout equipped(boolean tool,String... tokens){
        Layout piece=new Layout(tool,Map.of());
        for(var token:tokens)piece=piece.swap(Part.read(token));
        return piece;
    }
    static Layout tool(String... tokens){return equipped(true,tokens);}
    static Layout armor(String... tokens){return equipped(false,tokens);}
    static CompoundTag stack(String... ids) {
        var tag=new CompoundTag();
        var list=new ListTag();
        for(String id:ids) {
            var row=new CompoundTag();row.putString("ID",id);list.add(row);
        }
        tag.put("Materials",list);
        return tag;
    }

    @Test void pinnedRulesAreReachableAndMonotonic() throws Exception {
        var w=rules();
        var seen=EnumSet.noneOf(Material.class);
        var effects=EnumSet.noneOf(Effect.class);
        assertEquals(30,w.rules().size());
        for(var r:w.rules()) {
            effects.add(r.effect());
            Layout base=equipped(r.effect().tool);
            for(var part:r.parts()) {
                seen.add(part.mat());
                base=base.swap(part);
            }
            Job job=new Job(r.effect()==DEEP?-1:r.effect()==HIGH?96:64,r.effect()==WET,r.effect()==AWAY,
                    r.effect()==LOW?25:26,100);
            assertTrue(base.matches(r));
            assertEquals(r.rate(),r.effect().tool?w.chance(base,job):w.reduction(base,r.effect()),r.label());
            if(r.parts().size()==2)for(var part:r.parts()) {
                Layout only=equipped(r.effect().tool).swap(part);
                assertTrue((r.effect().tool?w.chance(only,job):w.reduction(only,r.effect()))<r.rate());
            }
        }
        assertEquals(EnumSet.allOf(Material.class),seen);
        assertEquals(EnumSet.allOf(Effect.class),effects);
    }

    @Test void checkDetectsMissingNativeMaterialOncePerId() throws Exception {
        var w=rules();
        var queried=EnumSet.noneOf(Material.class);
        assertEquals(30,w.countAvailable(queried::add));
        assertEquals(18,queried.size());
        assertEquals(27,w.countAvailable(m->m!=Material.rose_tip));
        assertEquals(0,w.countAvailable(m->false));
        assertEquals(0,Weaves.EMPTY.countAvailable(m->true));
    }

    @Test void ambientAndSpecialtyRatesNeverSum() throws Exception {
        var w=rules();
        var tool=tool("grip/hemp_fabric","binding/electrum_binding","tip/rose_tip","coating/azure_electrum_finish");
        assertEquals(12,w.chance(tool("grip/hemp_fabric","binding/electrum_binding"),PLAIN));
        assertEquals(14,w.chance(tool,PLAIN));
        var deep=tool.swap(Part.read("binding/steelwoven_fiber"));
        assertEquals(14,w.chance(deep,new Job(0,false,false,26,100)));
        assertEquals(20,w.chance(deep,new Job(-1,true,true,20,100)));
        assertEquals(14,w.chance(tool,new Job(-1,true,true,20,100)));
    }

    @Test void jobBoundariesAndWrongEnvironments() throws Exception {
        var w=rules();
        var high=tool("binding/astral_fiber","coating/azure_electrum_finish");
        assertEquals(0,w.chance(high,new Job(95,false,false,26,100)));
        assertEquals(20,w.chance(high,new Job(96,false,false,26,100)));
        var wet=tool("grip/monster_hide","binding/stable_fabric");
        assertEquals(0,w.chance(wet,PLAIN));
        assertEquals(20,w.chance(wet,new Job(64,true,false,99,100)));
        assertEquals(10,w.chance(wet,new Job(64,false,true,99,100)));
        var rift=tool("tip/rift_tip","coating/sigil_coating");
        assertEquals(0,w.chance(rift,PLAIN));
        assertEquals(20,w.chance(rift,new Job(64,false,true,99,100)));
        var low=tool("rod/mutant_bone","coating/etherium_finish");
        for(int n:new int[]{0,1,25,26,100,Integer.MAX_VALUE})
            assertEquals(n>0 && n<=25?20:0,w.chance(low,new Job(64,false,false,n,100)));
    }

    @Test void exhaustEveryRollAndPositiveWearBoundary() {
        for(int rate=0;rate<=MAX_WORK;rate++)for(int amount:new int[]{-1,0,1,2,7,Integer.MAX_VALUE}) {
            int saved=0;
            for(int roll=0;roll<100;roll++) {
                int diff=amount-Weaves.wear(amount,rate,roll);
                assertTrue(diff==0 || diff==1);
                saved+=diff;
            }
            assertEquals(amount>0?rate:0,saved);
        }
        assertEquals(1,Weaves.wear(1,MAX_WORK+1,0));
        assertEquals(1,Weaves.wear(1,20,-1));
    }

    @Test void noCrossPieceOrWrongHazardAmplification() throws Exception {
        var w=rules();
        var lining=armor("lining/crimson_steel_finish");
        var finish=armor("coating/tyrian_steel_finish");
        assertEquals(10,Math.max(w.reduction(lining,HEAT),w.reduction(finish,HEAT)));
        var fused=lining.swap(Part.read("coating/tyrian_steel_finish"));
        assertEquals(18,w.reduction(fused,HEAT));
        assertEquals(0,w.reduction(fused,DEBRIS));
        assertEquals(0,w.reduction(fused,WORK));
        assertEquals(8.2f,Weaves.damage(10,18),0.0001f);
        assertEquals(10,Weaves.damage(10,MAX_GUARD+1));
        assertEquals(0,Weaves.damage(0,18));
        assertEquals(15,Weaves.damage(20,25));
        assertTrue(Float.isFinite(Weaves.damage(Float.MAX_VALUE,25)));
        assertEquals(0,w.chance(armor("main/dark_metal"),new Job(-1,false,false,20,100)));
        assertEquals(0,w.reduction(tool("main/dark_metal"),COLD));
    }

    @Test void realListShapeValidatesMaterialMultiplicityWithoutRewritingTags() {
        var tag=stack("expedition:dark_metal");
        var row=tag.getList("Materials",Tag.TAG_COMPOUND).getCompound(0);
        row.putByte("Count",(byte)2);
        var snapshot=tag.copy();
        assertEquals(new SilentParts.Pure(Material.dark_metal,2),SilentParts.pure(Slot.rod,tag));
        assertEquals(snapshot,tag);
        assertEquals(2,SilentParts.pure(Slot.main,stack("expedition:dark_metal","expedition:dark_metal")).count());
        for(int n:new int[]{0,-1,3,127}) {
            row.putByte("Count",(byte)n);
            assertNull(SilentParts.pure(Slot.rod,tag));
        }
        row.putInt("Count",1);
        assertNull(SilentParts.pure(Slot.rod,tag));
    }

    @Test void blendsStaleReferencesWrongTypesAndForgedSlotsDoNotQualify() {
        assertNull(SilentParts.pure(Slot.rod,stack("expedition:mutant_bone","expedition:dark_metal")));
        assertNull(SilentParts.pure(Slot.main,stack("expedition:dark_metal","removed:material")));
        assertNull(SilentParts.pure(Slot.grip,stack("other:monster_hide")));
        assertNull(SilentParts.pure(Slot.binding,stack("expedition:monster_hide")));
        assertNull(SilentParts.pure(Slot.tip,stack("expedition:rose_tip","expedition:rose_tip")));
        assertNull(SilentParts.pure(Slot.main,null));
        assertNull(SilentParts.pure(Slot.main,new CompoundTag()));
        assertNull(Slot.from("unknown:grip"));
        assertEquals(Slot.lining,Slot.from("silentgear:lining"));
        assertFalse(SilentParts.accepts("silentgear:elytra"));
        assertFalse(SilentParts.accepts("other:pickaxe"));
        assertEquals(3,SilentParts.TOOLS.size());
        assertThrows(IllegalArgumentException.class,()->tool("lining/dark_plate"));
        assertThrows(IllegalArgumentException.class,()->armor("tip/rift_tip"));
    }

    @Test void malformedAndOversizeAssembliesFailClosed() {
        var root=new CompoundTag();var gear=new CompoundTag();var construction=new CompoundTag();var parts=new ListTag();
        root.put("SGear_Data",gear);gear.put("Construction",construction);construction.put("Parts",parts);
        assertEquals(0,SilentParts.size(root));
        for(int n=1;n<=25;n++){
            parts.add(new CompoundTag());assertEquals(n<=24?n:0,SilentParts.size(root));
        }
        parts.remove(0);root.putByteArray("padding",new byte[65536]);
        assertEquals(0,SilentParts.size(root));
    }

    @Test void oneOrTwoPartBagAdvicePrefersCurrentJobAndDoesNotCountLooseMains() throws Exception {
        var layout=tool("tip/rose_tip");
        var stock=Set.of(Part.read("grip/hemp_fabric"),Part.read("binding/electrum_binding"),
                Part.read("binding/steelwoven_fiber"));
        var picks=PartGuide.options(rules(),layout,PLAIN,stock);
        assertEquals(12,picks.get(0).rule().rate());
        assertEquals(2,picks.get(0).needed().size());
        assertTrue(picks.get(0).here());
        assertFalse(picks.get(picks.size()-1).here());
        assertEquals(1,layout.slots().size());
        var deep=new Job(-1,false,false,80,100);
        var first=PartGuide.options(rules(),layout,deep,stock).get(0);
        assertEquals(20,first.rule().rate());
        assertEquals(1,first.needed().size());
        assertEquals(0,PartGuide.options(rules(),layout,PLAIN,Set.of()).size());
        assertEquals(0,PartGuide.options(rules(),armor(),PLAIN,stock).size());
    }

    @Test void changesAndLostBenefitsAreVisibleWithoutModifyingOldLayout() throws Exception {
        var initial=armor("lining/sturdy_lining","coating/azure_electrum_finish");
        var changed=initial.swap(Part.read("lining/enduring_lining"));
        assertTrue(PartGuide.outcome(rules(),initial,PLAIN).contains("溺水 22%"));
        assertFalse(PartGuide.outcome(rules(),changed,PLAIN).contains("溺水"));
        assertTrue(PartGuide.outcome(rules(),changed,PLAIN).contains("魔法 8%"));
        assertEquals("魔法护甲 1.50 · 修理效率 0.75",PartGuide.stats(new SilentParts.View(initial,1.5f,.75f)));
        assertTrue(PartGuide.label(initial).contains("坚固板"));
        assertEquals(16,PartGuide.options(rules(),changed,PLAIN,Set.of(Part.read("coating/etherium_finish"))).get(0).rule().rate());
    }

    @Test void wearingIsStrongestPerHazardAndReplacementShowsLossAsWellAsGain() throws Exception {
        var w=rules();
        var base=armor("lining/sturdy_lining");
        var better=base.swap(Part.read("coating/azure_electrum_finish"));
        var fire=armor("lining/crimson_steel_finish");
        var worn=new Worn(Map.of(0,base,3,better));
        assertEquals("溺水 22%",worn.description(w));
        assertEquals(22,worn.protection(w,DROWN));
        assertEquals(22,worn.replace(0,better).protection(w,DROWN));
        assertEquals(12,worn.replace(3,null).protection(w,DROWN));
        var delta=worn.compare(w,worn.replace(3,fire));
        assertTrue(delta.contains("溺水 22% → 12%"));
        assertTrue(delta.contains("0% → 10%"));
        assertEquals("整身专长不变",worn.compare(w,worn.replace(0,better)));
        assertEquals(0,worn.protection(w,HEAT));
        assertThrows(IllegalArgumentException.class,()->worn.replace(2,tool()));
        assertThrows(IllegalArgumentException.class,()->worn.replace(4,fire));
    }

    @Test void oneSwapThatActivatesTwoRulesOnlyAppearsOnce() throws Exception {
        var plain=tool("tip/rose_tip");
        var picks=PartGuide.options(rules(),plain,new Job(-2,false,false,99,100),
                Set.of(Part.read("binding/steelwoven_fiber")));
        assertEquals(1,picks.size());
        assertEquals(20,picks.get(0).rule().rate());
    }

    @Test void samplingWindowIsPerObjectEvenForEqualStacks() {
        Object item=new String("similar");
        var log=new GearCheck.WorkLog(item);
        log.record(new String("similar"),true);
        assertEquals("",log.message());
        log.record(item,false);log.record(item,true);log.record(null,true);
        assertTrue(log.message().contains("判定 2 次，基础损耗少计 1 点"));
    }

    @Test void badDataCannotLeakLastRulesOrDisableOtherFeatures() throws Exception {
        var suits=CatalogTest.read("armor_sets","suits");var good=table();
        var errors=new ArrayList<String>();
        java.util.function.Function<JsonObject,Catalog.Load> load=doc->Catalog.load(
                k->"weaves".equals(k)?doc:"suits".equals(k)?suits:null,k->false,(k,e)->errors.add(k));
        assertEquals(30,load.apply(good).weaves().rules().size());
        assertEquals(Weaves.EMPTY,load.apply(null).weaves());
        for(String row:List.of(
            "{effect:WORK,parts:['grip/hemp_fabric'],rate:21}",
            "{effect:WORK,parts:['grip/hemp_fabric'],rate:'7'}",
            "{effect:DEEP,parts:['grip/hemp_fabric'],rate:2.5}",
            "{effect:COLD,parts:['grip/hemp_fabric'],rate:5}",
            "{effect:HEAT,parts:['lining/monster_hide'],rate:26}",
            "{effect:HEAT,parts:['lining/monster_hide','lining/sturdy_lining'],rate:8}",
            "{effect:HIGH,parts:['tip/stable_fabric'],rate:4}",
            "{effect:WORK,parts:[],rate:4}",
            "{effect:OTHER,parts:['rod/dark_metal'],rate:1}")) {
            var broken=good.deepCopy();
            broken.getAsJsonArray("rules").add(JsonParser.parseString(row));
            var result=load.apply(broken);
            assertEquals(List.of("weaves"),result.invalid());
            assertEquals(24,result.sets().parts().size());
            assertEquals(Weaves.EMPTY,result.weaves());
        }
        var duplicate=good.deepCopy();
        duplicate.getAsJsonArray("rules").add(JsonParser.parseString("{effect:WORK,parts:['binding/electrum_binding','grip/hemp_fabric'],rate:12}"));
        assertEquals(Weaves.EMPTY,load.apply(duplicate).weaves());
        assertEquals(10,errors.size());
        assertEquals(30,load.apply(good).weaves().rules().size());
    }
}
