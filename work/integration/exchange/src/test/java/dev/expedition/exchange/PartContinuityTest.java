package dev.expedition.exchange;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.PartContinuity.retain;

class PartContinuityTest {
    private static CompoundTag gear(String... ids) {
        var gear=new CompoundTag();
        var list=new ListTag();
        for(var id:ids) {
            var row=new CompoundTag();
            row.putString("id","minecraft:"+id);
            row.putShort("lvl",(short)2);
            list.add(row);
        }
        gear.put("Enchantments",list);
        return gear;
    }
    private static CompoundTag entry(CompoundTag data,int i) {
        return data.getList("Enchantments",10).getCompound(i);
    }

    @Test void restoreMissingExtensionDataByIdentityWithoutReplacingTheNewPart() {
        var before=gear("unbreaking","protection");
        var after=gear("protection","unbreaking");
        var extra=new CompoundTag();
        extra.putString("origin","table");
        entry(before,0).put("extension",extra);
        entry(after,1).putString("new","kept");
        after.putString("SGear_Data","new parts");
        var original=before.copy();
        assertTrue(retain(before,after));
        assertEquals(original,before);
        assertEquals("new parts",after.getString("SGear_Data"));
        assertEquals("kept",entry(after,1).getString("new"));
        assertFalse(entry(after,0).contains("extension"));
        assertEquals(extra,entry(after,1).getCompound("extension"));
        extra.putString("origin","changed");
        assertEquals("table",entry(after,1).getCompound("extension").getString("origin"));
    }

    @Test void repeatedNativeRewritesKeepOnlyOrdinaryExtensionsAndNeverRestoreLostLevels() {
        var first=gear("unbreaking","protection");
        entry(first,0).putString("source","table");
        entry(first,1).putString("SGearTrait","test:old#1");
        entry(first,1).putString("temporary","old");
        var without=gear("unbreaking");
        PartContinuity.rebuild(first,without.getList("Enchantments",10));
        assertEquals("table",entry(without,0).getString("source"));
        var again=gear("protection","unbreaking");
        entry(again,0).putString("SGearTrait","test:new#2");
        PartContinuity.rebuild(without,again.getList("Enchantments",10));
        assertEquals("table",entry(again,1).getString("source"));
        assertFalse(entry(again,0).contains("temporary"));
        var empty=new ListTag();
        PartContinuity.rebuild(again,empty);
        assertTrue(empty.isEmpty());
        var changed=gear("unbreaking");
        entry(changed,0).putInt("lvl",3);
        PartContinuity.rebuild(again,changed.getList("Enchantments",10));
        assertFalse(entry(changed,0).contains("source"));
        assertEquals(3,entry(changed,0).getInt("lvl"));
    }

    @Test void removedTraitNeverBecomesPermanentOrDisplacesPaidEnchant() {
        var before=gear("unbreaking","protection");
        entry(before,1).putString("SGearTrait","test:old#1");
        var after=gear("unbreaking","mending");
        entry(after,1).putString("SGearTrait","test:new#2");
        assertTrue(retain(before,after));
        assertEquals("minecraft:mending",entry(after,1).getString("id"));
        entry(after,0).putString("SGearTrait","test:new#1");
        assertFalse(retain(before,after));
        var onlyTrait=gear("protection");
        entry(onlyTrait,0).putString("SGearTrait","test:old#1");
        assertTrue(retain(onlyTrait,new CompoundTag()));
    }

    @Test void rejectPaidLossLevelChangesConflictsAndDuplicatesWithoutPartialMutation() {
        var before=gear("unbreaking","protection");
        entry(before,0).putInt("extra",4);
        entry(before,1).putInt("extra",7);
        assertFalse(retain(before,null));
        assertFalse(retain(before,gear("unbreaking")));
        assertFalse(retain(before,gear("unbreaking","protection","unbreaking")));
        var conflict=gear("unbreaking","protection");
        entry(conflict,1).putInt("extra",8);
        assertFalse(retain(before,conflict));
        assertFalse(entry(conflict,0).contains("extra"));
        for(int value:new int[]{1,3}){
            var different=before.copy();
            entry(different,1).putInt("lvl",value);
            assertFalse(retain(before,different));
        }
    }

    @Test void traitCannotBecomePermanentOrDuplicateARealEnchant() {
        var before=gear("unbreaking");
        entry(before,0).putString("SGearTrait","test:old#2");
        assertFalse(retain(before,gear("unbreaking")));
        var duplicate=gear("unbreaking","unbreaking");
        entry(duplicate,1).putString("SGearTrait","test:other#1");
        assertFalse(retain(gear("unbreaking"),duplicate));
        assertFalse(retain(duplicate,gear("unbreaking")));
    }

    @Test void malformedSourceOrTruncatedLevelDoesNotBypassRetention() {
        var before=gear("unbreaking");
        for(String marker:new String[]{"#2","test:old","test:old#0","test:old#-1","a#b#3","a#999999999999"}) {
            entry(before,0).putString("SGearTrait",marker);
            assertFalse(retain(before,new CompoundTag()),marker);
        }
        var fractional=gear("unbreaking");
        entry(fractional,0).putDouble("lvl",2.25);
        assertFalse(retain(fractional,gear("unbreaking")));
    }

    @Test void lostOrChangedSocketOrGemInvalidatesOutput() {
        var before=gear("protection");
        var affix=new CompoundTag();
        affix.putInt("sockets",2);
        var gems=new ListTag();
        gems.add(StringTag.valueOf("test:gem"));
        affix.put("gems",gems);
        before.put("affix_data",affix);
        var out=before.copy();
        assertTrue(retain(before,out));
        out.getCompound("affix_data").putInt("sockets",1);
        assertFalse(retain(before,out));
        out=before.copy();
        out.getCompound("affix_data").getList("gems",8).clear();
        assertFalse(retain(before,out));
        out.remove("affix_data");
        assertFalse(retain(before,out));
    }

    @Test void invalidOrOversizedInputCannotBeRepairedIntoValidEnchantments() {
        var before=gear("protection");
        entry(before,0).putInt("SGearTrait",1);
        assertFalse(retain(before,before.copy()));
        before.putString("Enchantments","broken");
        assertFalse(retain(before,before.copy()));
        before=gear("protection");
        entry(before,0).putByteArray("large",new byte[GearCheck.MAX_BYTES]);
        assertFalse(retain(before,before.copy()));
    }

    @Test void onlyKnownRepairKitsWithStorageAreProtected() {
        for(String tier:new String[]{"very_crude","crude","sturdy","crimson","azure"}){
            String id="silentgear:"+tier+"_repair_kit";
            var tag=new CompoundTag();
            assertFalse(KitStorage.occupied(id,null));
            assertFalse(KitStorage.occupied(id,tag));
            tag.put("Storage",new CompoundTag());
            assertFalse(KitStorage.occupied(id,tag));
            tag.getCompound("Storage").putFloat("test:metal",0.25f);
            assertTrue(KitStorage.occupied(id,tag));
            assertFalse(KitStorage.occupied("example:"+tier+"_repair_kit",tag));
            tag.putString("Storage","bad");
            assertTrue(KitStorage.occupied(id,tag));
        }
    }
}
