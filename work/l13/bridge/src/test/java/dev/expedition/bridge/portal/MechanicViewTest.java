package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Read-only mechanic view: pure guard gates, strong window and the NBT round-trip for Codex. */
class MechanicViewTest {

    @Test void guardReductionIsActiveOnlyWhenTheGuardianIsAliveAndInRange() {
        assertTrue(MechanicState.guardApplies(true,false,false,100));
        assertFalse(MechanicState.guardApplies(false,false,false,1));
        assertFalse(MechanicState.guardApplies(true,false,false,Math.nextUp(100.0)));
        assertFalse(MechanicState.guardApplies(true,true,false,1));
        assertFalse(MechanicState.guardApplies(true,false,true,1));
    }

    @Test void reusedBufferDropsBothPreviousReferencesAndDoesNotAlterUnrelatedFields() {
        var active=new MechanicView.Snapshot(List.of("strong"),true,UUID.randomUUID(),true,
                List.of(),List.of(),false,false,0,0,false,false,false,0,true,true,UUID.randomUUID(),10,1,
                false,null,false,false,List.of(),0);
        var empty=new MechanicView.Snapshot(List.of(),false,null,false,List.of(),List.of(),
                false,false,0,0,false,false,false,0,false,false,null,0,1,
                false,null,false,false,List.of(),0);
        var buffer=active.write(new CompoundTag());
        buffer.putInt("Unrelated",42);
        assertEquals(active,MechanicView.Snapshot.read(buffer));
        assertEquals(empty,MechanicView.Snapshot.read(empty.write(buffer)));
        assertFalse(buffer.contains("Guardian"));
        assertFalse(buffer.contains("StrongTarget"));
        assertEquals(42,buffer.getInt("Unrelated"));
    }

    @Test void snapshotDoesNotShareMutableInputs() {
        var ids=new java.util.ArrayList<>(List.of("guard"));
        var snapshot=new MechanicView.Snapshot(ids,false,null,false,List.of(),List.of(),
                false,false,0,0,false,false,false,0,false,false,null,0,1,
                false,null,false,false,List.of(),0);
        ids.clear();
        assertEquals(List.of("guard"),snapshot.assigned());
        assertThrows(UnsupportedOperationException.class,()->snapshot.assigned().add("armor"));
    }

    @Test void strongWindowOpensOnlyForTheChargedTargetInsideTheWindow() {
        var state=new CompoundTag();
        var target=UUID.randomUUID();
        state.putUUID("StrikeTarget",target);
        state.putLong("StrikeReady",100);
        assertFalse(MechanicView.strongWindowOpen(state,target,99),"window has not opened yet");
        assertTrue(MechanicView.strongWindowOpen(state,target,100));
        assertTrue(MechanicView.strongWindowOpen(state,target,100+MechanicDamage.STRIKE_WINDOW-1));
        assertFalse(MechanicView.strongWindowOpen(state,target,100+MechanicDamage.STRIKE_WINDOW),"window expired");
        assertFalse(MechanicView.strongWindowOpen(state,UUID.randomUUID(),100),"wrong target");
        assertFalse(MechanicView.strongWindowOpen(new CompoundTag(),target,100),"not charged");
        assertFalse(MechanicView.strongWindowOpen(state,null,100));
    }

    @Test void snapshotRoundTripsThroughNbtWithoutLoss() {
        var snapshot=new MechanicView.Snapshot(
                List.of(MechanicState.GUARD,MechanicState.ARMOR),
                false,UUID.randomUUID(),false,
                List.of(UUID.randomUUID(),UUID.randomUUID()),
                List.of(new MechanicView.GuardedUnit(UUID.randomUUID(),true,true),
                        new MechanicView.GuardedUnit(UUID.randomUUID(),false,false)),
                true,false,7.5,15.0,
                true,false,true,456,
                true,true,UUID.randomUUID(),321,
                MechanicState.TOUGH_MULTIPLIER,
                true,UUID.randomUUID(),true,
                true,List.of(0.1,0.2,0.0,0.0,0.0,0.35),0.35);
        var tag=snapshot.write(new CompoundTag());
        var back=MechanicView.Snapshot.read(tag);
        assertEquals(snapshot,back);
    }

    @Test void snapshotReadRejectsUnknownSchemas() {
        var snapshot=new MechanicView.Snapshot(List.of(),false,null,false,List.of(),List.of(),
                false,false,0,0,false,false,false,0,false,false,null,0,1.0,
                false,null,false,false,List.of(),0);
        var tag=snapshot.write(new CompoundTag());
        tag.putInt("Schema",2);
        assertThrows(IllegalArgumentException.class,()->MechanicView.Snapshot.read(tag));
        tag.remove("Schema");
        assertThrows(IllegalArgumentException.class,()->MechanicView.Snapshot.read(tag));
    }

    @Test void guardedUnitRoundTripsThroughNbt() {
        var unit=new MechanicView.GuardedUnit(UUID.randomUUID(),true,false);
        assertEquals(unit,MechanicView.GuardedUnit.read(unit.write(new CompoundTag())));
    }

    @Test void snapshotDefaultsStaySaneForMechanicFreeMobs() {
        var tag=new CompoundTag();
        tag.putInt("Schema",MechanicView.SCHEMA);
        tag.put("Ids",new ListTag());
        tag.putBoolean("Guarded",false);
        tag.putBoolean("GuardActive",false);
        tag.put("GuardedUnits",new ListTag());
        tag.put("GuardedUnitStates",new ListTag());
        tag.putBoolean("Armor",false);
        tag.putBoolean("ArmorBroken",false);
        tag.putDouble("ArmorPool",0);
        tag.putDouble("ArmorMax",0);
        tag.putBoolean("FrenzyWarned",false);
        tag.putBoolean("FrenzyTriggered",false);
        tag.putBoolean("FrenzyPending",false);
        tag.putLong("FrenzyReadyAt",0);
        tag.putBoolean("StrongCharged",false);
        tag.putBoolean("StrongWindowOpen",false);
        tag.putLong("StrongReadyAt",0);
        tag.putDouble("ToughMultiplier",1.0);
        var snapshot=MechanicView.Snapshot.read(tag);
        assertTrue(snapshot.assigned().isEmpty());
        assertFalse(snapshot.guarded());
        assertNull(snapshot.guardian());
        assertFalse(snapshot.strongCharged());
        assertEquals(1.0,snapshot.toughMultiplier());
    }

    @Test void viewFieldsKeepTheSchemaStableAcrossNbtCopies() {
        var tag=new CompoundTag();
        tag.putInt("Schema",MechanicView.SCHEMA);
        tag.put("Ids",new ListTag(){{
            add(StringTag.valueOf(MechanicState.FRENZY));
        }});
        tag.putBoolean("Guarded",true);
        tag.putUUID("Guardian",UUID.randomUUID());
        tag.putBoolean("GuardActive",true);
        var units=new ListTag();
        units.add(NbtUtils.createUUID(UUID.randomUUID()));
        tag.put("GuardedUnits",units);
        tag.put("GuardedUnitStates",new ListTag());
        tag.putBoolean("Armor",true);
        tag.putBoolean("ArmorBroken",true);
        tag.putDouble("ArmorPool",0.5);
        tag.putDouble("ArmorMax",10.0);
        tag.putBoolean("FrenzyWarned",true);
        tag.putBoolean("FrenzyTriggered",true);
        tag.putBoolean("FrenzyPending",false);
        tag.putLong("FrenzyReadyAt",99);
        tag.putBoolean("StrongCharged",false);
        tag.putBoolean("StrongWindowOpen",false);
        tag.putLong("StrongReadyAt",0);
        tag.putDouble("ToughMultiplier",1.0);
        var copy=tag.copy();
        var read=MechanicView.Snapshot.read(copy);
        assertTrue(read.armor()&&read.armorBroken());
        assertTrue(read.frenzyWarned()&&read.frenzyTriggered());
        assertEquals(0.5,read.armorPool());
        assertEquals(10.0,read.armorMax());
        assertEquals(1,read.guardedUnits().size());
    }
}
