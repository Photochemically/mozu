package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.MachineStamp.Bank.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class MachineStampTest {
    private static CompoundTag proof(MachineStamp.Bank bank,int index,int bundle){
        return new MachineStamp(bank,new BeltStamp("0123456789abcdef",2,OVER,58,index,bundle,30,
                new RewardReceipts.Ref(1,0),3)).save();
    }
    private static ListTag list(CompoundTag... n){
        var out=new ListTag();for(var tag:n)out.add(tag);return out;
    }
    @Test void twoBanksMayBothUseSlotZeroWithoutSharingOneTicket(){
        var rows=list(proof(MILL_IN,0,2),proof(MILL_OUT,0,3));
        var allowed=Set.of(MILL_IN,MILL_OUT);
        assertEquals(2,MachineStamp.read(rows,allowed).size());
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(rows,Set.of(CRUSH)));
        rows.set(1,proof(MILL_OUT,0,2));
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(rows,allowed));
        rows.set(1,proof(MILL_IN,0,4));
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(rows,allowed));
    }
    @Test void machineTicketRejectsForeignFieldsBanksAndOutOfRangeSlots(){
        var n=proof(SAW,2,1);
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(list(n),Set.of(CRUSH)));
        n.putString("Other","ignored?");
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(list(n),Set.of(SAW)));
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(list(proof(SAW,64,1)),Set.of(SAW)));
        assertThrows(IllegalArgumentException.class,()->MachineStamp.read(new ListTag(),Set.of(SAW)));
    }
    @Test void inventoryRequiresExactNativeSlotCountItemAndTag(){
        var stack=GroundTrailTest.product("minecraft:wheat");var n=new CompoundTag();
        var inv=new CompoundTag();inv.putInt("Size",3);
        var stored=stack.copy();stored.putInt("Slot",2);
        var items=list(stored);inv.put("Items",items);n.put("OutputInventory",inv);
        assertTrue(MILL_OUT.matches(n,3,2,stack));
        assertFalse(MILL_OUT.matches(n,3,1,stack));
        assertFalse(MILL_IN.matches(n,3,2,stack));
        assertFalse(MILL_OUT.matches(n,2,2,stack));
        assertFalse(MILL_OUT.matches(n,3,2,GroundTrailTest.product("minecraft:clay")));
        stored.putInt("Count",2);assertFalse(MILL_OUT.matches(n,3,2,stack));
        stored.put("Count",stack.get("Count").copy());items.add(stored.copy());
        assertFalse(MILL_OUT.matches(n,3,2,stack));
        items.remove(1);stored.put("tag",new CompoundTag());assertFalse(MILL_OUT.matches(n,3,2,stack));
    }
    @Test void machineRecoveryCannotMasqueradeAsBeltOrPlayerPayment(){
        assertEquals(MILL_IN.resume(),MILL_OUT.resume());
        assertEquals(BASIN_IN.resume(),BASIN_OUT.resume());
        assertEquals(BASIN_OUT.resume(),BASIN_SIDE.resume());
        var paths=Set.of(MILL_OUT.resume(),SAW.resume(),TUNNEL.resume(),CRUSH.resume(),BASIN_OUT.resume());
        assertEquals(5,paths.size());assertFalse(paths.contains(RewardReceipts.Action.REJOIN));
        for(var action:paths)assertTrue(action.reattaches());
        assertFalse(RewardReceipts.Action.COLLECT.reattaches());
    }
    @Test void basinSideIsAnOrderedListNotAnInputOrOutputSlot(){
        var n=new CompoundTag();var a=GroundTrailTest.product("minecraft:blue_dye");
        var b=GroundTrailTest.product("minecraft:white_dye");
        n.put("Overflow",list(a,b));
        assertTrue(BASIN_SIDE.matches(n,2,1,b));
        assertFalse(BASIN_SIDE.matches(n,1,0,a));
        assertFalse(BASIN_SIDE.matches(n,2,0,b));
        assertFalse(BASIN_OUT.matches(n,2,1,b));
        var slot=a.copy();slot.putInt("Slot",0);
        var items=new CompoundTag();items.putInt("Size",9);items.put("Items",list(slot));n.put("InputItems",items);
        assertTrue(BASIN_IN.matches(n,9,0,a));assertFalse(BASIN_OUT.matches(n,9,0,a));
        n.put("OutputItems",items);assertTrue(BASIN_OUT.matches(n,9,0,a));
        assertEquals(3,MachineStamp.read(list(proof(BASIN_IN,0,1),proof(BASIN_OUT,0,2),proof(BASIN_SIDE,0,3)),
                Set.of(BASIN_IN,BASIN_OUT,BASIN_SIDE)).size());
    }
    @Test void tunnelHasOneRawStackInsteadOfAForgeSlot(){
        var n=new CompoundTag();var stack=GroundTrailTest.product("minecraft:clay");
        n.put("StackToDistribute",stack.copy());
        assertTrue(TUNNEL.matches(n,1,0,stack));
        assertFalse(TUNNEL.matches(n,2,0,stack));
        assertFalse(CRUSH.matches(n,1,0,stack));
        n.getCompound("StackToDistribute").putByte("Count",(byte)3);
        assertFalse(TUNNEL.matches(n,1,0,stack));
    }
}
