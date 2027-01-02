package dev.expedition.exchange;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.GearOutcome.*;
import static dev.expedition.exchange.TemperReceipt.*;

class TemperReceiptTest {
    private static final String id=Tempering.STEEL+"helmet";
    private static final Experience xp=new Experience(false,false,20);
    private static final Tempering.Quote q=new Tempering.Rule(Tempering.FIBER,"minecraft:unbreaking",3,1,3).quote(0,0,0);
    private static CompoundTag result(){
        var source=new CompoundTag();
        source.putInt("Damage",8);
        source.putString("other_mod","kept");
        return ArmorTags.apply(source,q.mark(),q.newPrior());
    }
    private static final Expected plan=new Expected(Tempering.FIBER,q,3,result(),3);
    private static final Note note=new Note(100,id,xp,List.of(plan));
    @Test void requireFullOutputIncludingPriorCostWearAndForeignTags(){
        assertSame(plan,note.match(100,id,result()));
        for(String key:List.of("Damage","RepairCost","Enchantments","other_mod")){
            var changed=result();
            changed.remove(key);
            assertNull(note.match(101,id,changed),key);
        }
        assertNull(note.match(101,id+"x",result()));
        assertNull(note.match(101,id,null));
    }
    @Test void ambiguousExpiredOrRewoundNeverProduceReceipt(){
        assertNull(new Note(100,id,xp,List.of(plan,plan)).match(101,id,result()));
        assertNull(note.match(99,id,result()));
        assertSame(plan,note.match(99+WINDOW,id,result()));
        assertNull(note.match(100+WINDOW,id,result()));
    }
    @Test void feeAndNetStockMustAgreeIndependently(){
        var paid=new Experience(false,false,17);
        assertEquals(new Check(1,2,3,true),compare(plan,xp,paid,2));
        assertFalse(compare(plan,xp,paid,1).consistent());
        assertFalse(compare(plan,xp,paid,4).consistent());
        assertFalse(compare(plan,xp,xp,2).consistent());
        assertFalse(compare(plan,xp,new Experience(false,false,16),2).consistent());
    }
    @Test void pointsLevelsCreativeAndInvalidMustNeverMix(){
        var points=new Experience(true,false,100);
        var planPoints=new Expected(Tempering.FIBER,q,3,result(),30);
        assertTrue(compare(planPoints,points,new Experience(true,false,70),2).consistent());
        for(var end:List.of(new Experience(false,false,70),new Experience(true,true,70),new Experience(true,false,-1))){
            var receipt=compare(planPoints,points,end,2);
            assertNull(receipt.charged());
            assertFalse(receipt.consistent());
        }
    }
    @Test void doNotKeepMutableReferencesOrOversizedData(){
        var tag=result();
        var snapshot=new Expected(Tempering.FIBER,q,3,tag,3);
        tag.putInt("Damage",9);
        assertTrue(snapshot.matches(result()));
        tag.putByteArray("large",new byte[GearCheck.MAX_BYTES+1]);
        assertFalse(snapshot.matches(tag));
        assertThrows(IllegalArgumentException.class,()->new Expected(Tempering.FIBER,q,3,tag,3));
    }
}
