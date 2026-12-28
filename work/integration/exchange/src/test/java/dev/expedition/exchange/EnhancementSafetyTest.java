package dev.expedition.exchange;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.EnhancementSafety.*;
import static org.junit.jupiter.api.Assertions.*;

class EnhancementSafetyTest {
    private static CompoundTag item(String name,int count) {
        var tag=new CompoundTag();
        tag.putString("id",name);
        tag.putByte("Count",(byte)count);
        return tag;
    }

    private static CompoundTag gear() {
        var gear=new CompoundTag();
        var affix=new CompoundTag();
        var gems=new ListTag();
        var real=item("apotheosis:gem",1);
        var data=new CompoundTag();
        data.putString("type","example:blue");
        real.put("tag",data);
        gems.add(item("minecraft:air",0));
        gems.add(real);
        affix.put("gems",gems);
        affix.putInt("sockets",2);
        affix.putString("rarity","apotheosis:rare");
        affix.put("affixes",new CompoundTag());
        gear.put("affix_data",affix);
        gear.putInt("Damage",3);
        gear.putInt("RepairCost",7);
        gear.putString("SGear_Data","material:ungraded");
        var enchants=new ListTag();
        var effect=new CompoundTag();
        effect.putString("id","minecraft:unbreaking");
        effect.putShort("lvl",(short)2);
        enchants.add(effect);
        gear.put("Enchantments",enchants);
        return gear;
    }

    @Test void ordinaryLootEmptySocketsAndWithdrawnGearRemainSalvageable() {
        assertEquals(State.EMPTY,gems(null));
        var affix=new CompoundTag();
        affix.putInt("sockets",2);
        assertEquals(State.EMPTY,gems(affix));
        var list=new ListTag();
        affix.put("gems",list);
        assertEquals(State.EMPTY,gems(affix));
        list.add(new CompoundTag());
        list.add(item("minecraft:air",0));
        assertEquals(State.EMPTY,gems(affix));
        list.add(item("apotheosis:gem",1));
        assertEquals(State.INLAID,gems(affix));
        list.clear();
        assertEquals(State.EMPTY,gems(affix));
    }

    @Test void malformedOrExcessiveDataDoesNotSilentlyDiscardGems() {
        var affix=new CompoundTag();
        assertEquals(State.INVALID,gems(StringTag.valueOf("bad")));
        affix.putInt("gems",3);
        assertEquals(State.INVALID,gems(affix));
        for(var entry:List.of(item("minecraft:air",1),item("test:gem",0),item("test:gem",2),item("",1))) {
            var list=new ListTag();
            list.add(entry);
            affix.put("gems",list);
            assertEquals(State.INVALID,gems(affix));
        }
        var list=new ListTag();
        list.add(StringTag.valueOf("bad"));
        affix.put("gems",list);
        assertEquals(State.INVALID,gems(affix));
        list.clear();
        for(int i=0;i<257;i++) list.add(new CompoundTag());
        assertEquals(State.INVALID,gems(affix));
    }

    @Test void nativeRerollMayChangeRarityAndAffixesAndAddSocketsWithoutChangingTheOriginal() {
        var before=gear();
        var saved=before.copy();
        var after=before.copy();
        var affix=after.getCompound("affix_data");
        affix.putString("name","new");
        affix.putString("rarity","apotheosis:epic");
        affix.getCompound("affixes").putFloat("test:durable",0.5F);
        affix.putInt("sockets",3);
        var output=after.copy();
        assertTrue(preserves(before,after));
        assertEquals(saved,before);
        assertEquals(output,after);
        var plain=new CompoundTag();
        affix.remove("gems");
        plain.put("affix_data",affix);
        assertTrue(preserves(null,plain));
    }

    @Test void rejectSocketOrGemLossMutationAndInjection() {
        var before=gear();
        var after=before.copy();
        var affix=after.getCompound("affix_data");
        affix.putInt("sockets",1);
        assertFalse(preserves(before,after));
        affix.putInt("sockets",2);
        affix.getList("gems",10).getCompound(1).getCompound("tag").putString("type","other");
        assertFalse(preserves(before,after));
        affix.remove("gems");
        assertFalse(preserves(before,after));
        assertFalse(preserves(after,before));
        assertFalse(preserves(before,null));
    }

    @Test void reforgingCannotRepairOrLoseEnchantmentsGradesOrWorkCost() {
        var before=gear();
        for(String key:before.getAllKeys()) {
            var changed=before.copy();
            changed.remove(key);
            assertFalse(preserves(before,changed),key);
        }
        var changed=before.copy();
        changed.putInt("Damage",0);
        assertFalse(preserves(before,changed));
        changed=before.copy();
        changed.putString("SGear_Data","replacement");
        assertFalse(preserves(before,changed));
        changed=before.copy();
        changed.getList("Enchantments",10).getCompound(0).putShort("lvl",(short)3);
        assertFalse(preserves(before,changed));
    }

    @Test void readOnlyComparisonDistinguishesRerolledAffixesAndStableGems() {
        var before=gear();
        var after=before.copy();
        var affix=after.getCompound("affix_data");
        affix.getCompound("affixes").putFloat("other",1);
        affix.putInt("sockets",3);
        String id="minecraft:iron_boots";
        var diff=GearCheck.Sample.read(id,1,100,before).diff(GearCheck.Sample.read(id,1,100,after));
        assertTrue(diff.contains("孔位 2 → 3")&&diff.contains("宝石记录相同")&&diff.contains("词缀有变化"));
        assertFalse(diff.contains("example:blue"));
    }

    @Test void changingEventSocketsAreCheckedEvenIfStoredNumbersAndGemsStayEqual() {
        var initial=gear();
        assertTrue(usableSockets(initial,2,2));
        assertTrue(usableSockets(initial,2,3));
        assertFalse(usableSockets(initial,3,2));
        assertFalse(usableSockets(initial,1,1)); // occupied second slot is out of range
        assertFalse(usableSockets(initial,-1,2));
        assertTrue(usableSockets(null,0,0));
        initial.getCompound("affix_data").getList("gems",10).set(1,item("minecraft:air",0));
        assertTrue(usableSockets(initial,1,1));
    }

    @Test void changedLiveGearCannotBeExchangedForAStalePreview() {
        var source=gear();
        var choice=source.copy();
        assertTrue(preserves(source,choice));
        source.putInt("Damage",5);
        assertFalse(preserves(source,choice));
        source=gear();
        source.getCompound("affix_data").getList("gems",10).clear();
        assertFalse(preserves(source,choice));
    }

    @Test void simulationOrInsufficientSpaceCannotRollOrConsume() {
        var rolls=new AtomicInteger();
        for(int i=0;i<25;i++)
            assertEquals(List.of(2),Dismantling.outputs(true,()->List.of(2),()->fail(),()->List.of(rolls.incrementAndGet())));
        assertTrue(Dismantling.outputs(false,()->fail(),()->false,()->List.of(rolls.incrementAndGet())).isEmpty());
        assertEquals(0,rolls.get());
        assertEquals(64,Dismantling.remaining(64,false));
    }

    @Test void actualInsertionUsesExactlyOneNativeRollAndLeavesTheRestOfTheStack() {
        var rolls=new AtomicInteger();
        assertEquals(List.of(1),Dismantling.outputs(false,()->fail(),()->true,()->List.of(rolls.incrementAndGet())));
        assertEquals(1,rolls.get());
        assertEquals(63,Dismantling.remaining(64,true));
        assertEquals(0,Dismantling.remaining(1,true));
        assertEquals(0,Dismantling.remaining(0,true));
    }
}
