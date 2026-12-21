package dev.expedition.bridge.content.wda;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.*;

class HandlerPathTest {
    static final class View implements IItemHandlerModifiable {
        final int n; final int offset;
        View(int n,int offset){this.n=n;this.offset=offset;}
        public int getSlots(){return n;}
        public int getSlotLimit(int slot){return offset+slot;}
        public boolean isItemValid(int slot,ItemStack s){throw new AssertionError();}
        public ItemStack getStackInSlot(int slot){throw new AssertionError();}
        public ItemStack insertItem(int slot,ItemStack s,boolean simulate){throw new AssertionError();}
        public ItemStack extractItem(int slot,int count,boolean simulate){throw new AssertionError();}
        public void setStackInSlot(int slot,ItemStack stack){throw new AssertionError();}
    }
    @Test void nestedBoundariesAgreeWithForgeWithoutReadingItems(){
        var left=new View(27,100);var empty=new View(0,200);var right=new View(27,300);
        var parts=new IItemHandlerModifiable[]{left,empty,right};
        var joined=new CombinedInvWrapper(parts);
        var restricted=new RangedWrapper(joined,21,33);
        for(int i=0;i<restricted.getSlots();i++){
            var step=HandlerPath.range(joined,21,33,i);
            assertSame(joined,step.handler());
            var end=HandlerPath.combined(parts,new int[]{27,27,54},54,step.index());
            assertSame(i<6?left:right,end.handler());
            assertEquals(restricted.getSlotLimit(i),end.handler().getSlotLimit(end.index()));
        }
    }
    @Test void signedViewProofCannotMoveBetweenKinds(){
        var ledger=new ExteriorLedger();
        var e=OpeningGrantTest.begin(ledger,ExteriorLedger.Mode.SETTLE);
        e.menuPath="recipe.range.combined.inv";
        assertEquals(e.menuPath,BuildingPoolTest.restart(ledger).get(e.site.key()).menuPath);
        for(String path:new String[]{"handler.engineer","handler.range","slot.inv","recipe"+".range".repeat(9)+".inv"}){
            e.menuPath=path;
            assertThrows(IllegalArgumentException.class,()->BuildingPoolTest.restart(ledger));
        }
        assertTrue(HandlerPath.valid("handler.engineer",true,false));
        assertFalse(HandlerPath.valid("handler.pair",true,false));
        assertFalse(HandlerPath.valid("pair",false,false));
    }
    @Test void onlyExactModPathsCanReachPhysicalSlots(){
        assertEquals("version",HandlerPath.link("com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper"));
        assertEquals("equal",HandlerPath.link("com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper"));
        assertEquals("create",HandlerPath.link("com.simibubi.create.foundation.item.ItemHandlerWrapper"));
        assertEquals("band",HandlerPath.link("blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler"));
        assertNull(HandlerPath.link("custom.ItemHandlerWrapper"));
        assertNull(HandlerPath.link("com.simibubi.create.foundation.item.ItemHandlerWrapper$Copy"));
        for(String ok:new String[]{"handler.band.version.create.mounted","handler.equal.inv","recipe.create.mountedpair"})
            assertTrue(HandlerPath.valid(ok,false,true));
        assertTrue(HandlerPath.valid("gui",true,false));
        assertFalse(HandlerPath.valid("gui",false,true));
        assertFalse(HandlerPath.valid("recipe.create.mountedpair",true,false));
        assertFalse(HandlerPath.valid("handler.create.gui",false,true));
        assertFalse(HandlerPath.valid("recipe"+".version".repeat(9)+".inv",false,true));
    }
    @Test void invalidViewsNeverAliasSlotZero(){
        var h=new View(27,0);var parts=new IItemHandler[]{h};
        assertNull(HandlerPath.range(h,-1,1,0));
        assertNull(HandlerPath.range(h,22,27,5));
        assertNull(HandlerPath.range(h,1,Integer.MAX_VALUE,Integer.MAX_VALUE));
        assertNull(HandlerPath.range(null,0,1,0));
        assertNull(HandlerPath.combined(parts,new int[]{27},27,-1));
        assertNull(HandlerPath.combined(parts,new int[]{27},27,27));
        assertNull(HandlerPath.combined(parts,new int[]{28},27,0));
        assertNull(HandlerPath.combined(parts,new int[]{27,27},27,0));
        assertNull(HandlerPath.combined(new IItemHandler[]{h,h,h},new int[]{27,1,54},54,0));
    }
}
