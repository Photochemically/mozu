package dev.expedition.exchange;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.GearCheck.Sample;

class GearCheckTest {
    static final String ID="silentgear:boots";
    @Test void serviceOnlyTracksApprovedIndustrialItemsAndDistinguishesDamageFromPriorWork() {
        var tag=new CompoundTag();
        tag.putInt("Damage",87);
        tag.putInt("RepairCost",3);
        String id="create:copper_diving_boots";
        var before=Sample.read(id,7,128,tag);
        tag.putInt("Damage",11);
        String diff=before.diff(Sample.read(id,7,128,tag));
        assertTrue(diff.contains("损耗 87 → 11") && diff.contains("费用 3 → 3"));
        assertNull(Sample.read("create:copper_backtank",7,128,tag));
        assertNull(Sample.read("immersiveengineering:drill",7,128,tag));
    }

    @Test void missingDoesNotCountAsEvidenceOrWriteTags() {
        var sample=Sample.read(ID,3,100,null);
        var empty=new CompoundTag();
        String text=sample.diff(Sample.read(ID,6,92,empty));
        assertTrue(empty.isEmpty());
        assertTrue(text.contains("3 → 6") && text.contains("100 → 92"));
        assertFalse(text.contains("记录相同"));
    }
    @Test void changedGemAndEnchantmentAreVisibleEvenWhenSocketCountIsUnchanged() {
        var data=new CompoundTag();
        var affix=new CompoundTag();
        affix.putInt("sockets",2);
        var gems=new ListTag();
        gems.add(StringTag.valueOf("first"));
        affix.put("gems",gems);
        data.put("affix_data",affix);
        var ench=new ListTag();
        var effect=new CompoundTag();
        effect.putInt("lvl",1);
        ench.add(effect);
        data.put("Enchantments",ench);
        var before=Sample.read(ID,5,80,data);
        assertTrue(before.diff(Sample.read(ID,5,80,data.copy())).contains("记录相同"));
        gems.add(StringTag.valueOf("second"));
        assertTrue(before.diff(Sample.read(ID,5,80,data)).contains("附魔记录相同"));
        effect.putInt("lvl",2);
        String delta=before.diff(Sample.read(ID,5,80,data));
        assertTrue(delta.contains("附魔有变化") && delta.contains("宝石）有变化"));
        assertFalse(delta.contains("second"));
    }
    @Test void noComparingDifferentItemsOrRetainingUnknownOrOversizedData() {
        var data=new CompoundTag();
        assertNull(Sample.read("minecraft:iron_boots",4,100,data));
        assertNull(Sample.read(ID,4,0,data));
        var good=Sample.read(ID,4,100,data);
        assertThrows(IllegalArgumentException.class,()->good.diff(Sample.read("silentgear:helmet",4,100,data)));
        data.putString("affix_data","malformed");
        assertNull(Sample.read(ID,4,100,data));
        var big=new CompoundTag();
        big.putByteArray("blob",new byte[GearCheck.MAX_BYTES]);
        data.put("affix_data",big);
        assertNull(Sample.read(ID,4,100,data));
    }
}
