package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Tag-level damage pipeline for symbiosis sharing and adaptation resistance. */
class MechanicSymbiosisAdaptationTest {

    // --- symbiosis split -----------------------------------------------------

    @Test void symbiosisSplitsThePostArmorRemainderAndAdaptationReducesOnlyTheVictimShare() {
        // No armor: 8 damage splits 4/4.
        var hit=MechanicDamage.quote(8,false,false,0,true,0);
        assertEquals(4f,hit.damage());
        assertEquals(4,hit.partner());
        assertEquals(0,hit.absorbed());
        // Armor pool 6 absorbs 4 of 8; the remaining 4 splits 2/2.
        var armored=MechanicDamage.quote(8,false,false,6,true,0);
        assertEquals(2f,armored.damage());
        assertEquals(2,armored.partner());
        assertEquals(4,armored.absorbed());
        // Guard halves before armor and split: 8 -> 4 -> split 2/2.
        var guarded=MechanicDamage.quote(8,false,true,0,true,0);
        assertEquals(2f,guarded.damage());
        assertEquals(2,guarded.partner());
        // Combined: strong 1.5, guard, armor 6, adaptation 0.25 on the victim only.
        var all=MechanicDamage.quote(8,true,true,6,true,0.25);
        // 12 -> guard 6; armor absorbs 3; remaining 3 -> 1.5/1.5; victim 1.5*0.75 = 1.125.
        assertEquals(1.125f,all.damage());
        assertEquals(1.5,all.partner());
        assertEquals(3,all.absorbed());
        // Without a symbiont the old arithmetic is unchanged.
        assertEquals(8f,MechanicDamage.quote(8,false,false,0).damage());
        assertEquals(0,MechanicDamage.quote(8,false,false,0).partner());
    }

    @Test void aBreakHitBlocksHealthDamageAndSharesNothing() {
        // Pool 2 vs 8: absorbed reaches the pool, the break blocks all health damage for the hit.
        var breakHit=MechanicDamage.quote(8,false,false,2,true,0);
        assertEquals(0f,breakHit.damage());
        assertEquals(0,breakHit.partner(),"a fully absorbed hit shares nothing");
        assertEquals(2,breakHit.absorbed());
        // Non-integer and non-positive input never share.
        assertEquals(0,MechanicDamage.quote(0,false,false,0,true,0).partner());
    }

    @Test void tagLevelSymbiosisLinksNeedMutualPartnersAndIntactSlots() {
        var portal=UUID.randomUUID();
        var a=boundState(portal,UUID.randomUUID(),List.of(MechanicState.SYMBIOSIS),0);
        var b=boundState(portal,UUID.randomUUID(),List.of(MechanicState.SYMBIOSIS),0);
        a.putUUID("Symbiont",b.getUUID("Unit"));
        b.putUUID("Symbiont",a.getUUID("Unit"));
        assertTrue(MechanicState.linkedSymbionts(a,b));
        assertTrue(MechanicState.linkedSymbionts(a.copy(),b.copy()),"reload keeps the link");
        var wrong=a.copy();
        wrong.putUUID("Symbiont",UUID.randomUUID());
        assertFalse(MechanicState.linkedSymbionts(wrong,b),"one-sided links never share");
        var otherPortal=boundState(UUID.randomUUID(),b.getUUID("Unit"),List.of(MechanicState.SYMBIOSIS),0);
        otherPortal.putUUID("Symbiont",a.getUUID("Unit"));
        assertFalse(MechanicState.linkedSymbionts(a,otherPortal),"cross-instance links never share");
        var overloaded=boundState(portal,UUID.randomUUID(),List.of(MechanicState.SYMBIOSIS),2);
        assertFalse(MechanicState.linkedSymbionts(overloaded,b),"slots beyond the cap void the link");
    }

    private static CompoundTag boundState(UUID portal,UUID unit,List<String> ids,int nativeSlots) {
        var state=new CompoundTag();
        state.putUUID("Portal",portal);
        state.putUUID("Unit",unit);
        state.putInt("Native",nativeSlots);
        var list=new ListTag();
        for(var id:ids)list.add(net.minecraft.nbt.StringTag.valueOf(id));
        state.put("Ids",list);
        return state;
    }

    // --- adaptation ----------------------------------------------------------

    @Test void adaptationClassifiesVanillaAndModDamageCategories() {
        assertEquals(MechanicDamage.MELEE,MechanicDamage.classify("mob_attack",false,false,false));
        assertEquals(MechanicDamage.MELEE,MechanicDamage.classify("mob_attack_no_aggro",false,false,false));
        assertEquals(MechanicDamage.MELEE,MechanicDamage.classify("player_attack",false,false,false));
        assertEquals(MechanicDamage.MELEE,MechanicDamage.classify("mace_smash",false,false,false));
        assertEquals(MechanicDamage.PROJECTILE,MechanicDamage.classify("arrow",false,true,false));
        assertEquals(MechanicDamage.PROJECTILE,MechanicDamage.classify("thrown",false,true,false));
        assertEquals(MechanicDamage.EXPLOSION,MechanicDamage.classify("explosion",false,false,true));
        assertEquals(MechanicDamage.FIRE,MechanicDamage.classify("in_fire",true,false,false));
        assertEquals(MechanicDamage.FIRE,MechanicDamage.classify("fireball",true,true,false),
                "fire wins over projectile for fireballs");
        assertEquals(MechanicDamage.MAGIC,MechanicDamage.classify("magic",false,false,false));
        assertEquals(MechanicDamage.MAGIC,MechanicDamage.classify("indirect_magic",false,false,0>1));
        assertEquals(MechanicDamage.MAGIC,MechanicDamage.classify("wither",false,false,false));
        assertEquals(MechanicDamage.MAGIC,MechanicDamage.classify("sonic_boom",false,false,false));
        assertEquals(MechanicDamage.OTHER,MechanicDamage.classify("generic",false,false,false));
        assertEquals(MechanicDamage.OTHER,MechanicDamage.classify("fall",false,false,false));
        assertEquals(MechanicDamage.OTHER,MechanicDamage.classify("some_mod_damage",false,false,false));
    }

    @Test void resistanceBuildsPerCategoryCappedAndNeverReachesImmunity() {
        var state=adaptState();
        assertEquals(0,MechanicDamage.resist(state,MechanicDamage.MELEE));
        assertEquals(0.05,MechanicDamage.build(state,MechanicDamage.MELEE,0.05,0.35));
        for(int i=0;i<20;i++)MechanicDamage.build(state,MechanicDamage.MELEE,0.05,0.35);
        assertEquals(0.35,MechanicDamage.resist(state,MechanicDamage.MELEE),"cap holds");
        assertEquals(0,MechanicDamage.resist(state,MechanicDamage.FIRE),"categories stay independent");
        assertTrue(MechanicDamage.resist(state,MechanicDamage.MELEE)<1,"never immune");
        // Resistance reduces damage multiplicatively.
        var state2=adaptState();
        MechanicDamage.build(state2,MechanicDamage.PROJECTILE,0.05,0.35);
        var hit=MechanicDamage.quote(8,false,false,0,false,
                MechanicDamage.resist(state2,MechanicDamage.PROJECTILE));
        assertEquals(7.6f,hit.damage());
    }

    @Test void resistanceDecaysLinearlyAndStopsAtZero() {
        var state=adaptState();
        MechanicDamage.build(state,MechanicDamage.MELEE,0.2,0.35);
        MechanicDamage.build(state,MechanicDamage.FIRE,0.2,0.35);
        assertTrue(MechanicDamage.decay(state,0.01));
        assertEquals(0.19,MechanicDamage.resist(state,MechanicDamage.MELEE));
        assertEquals(0.19,MechanicDamage.resist(state,MechanicDamage.FIRE));
        for(int i=0;i<40;i++)MechanicDamage.decay(state,0.01);
        assertFalse(MechanicDamage.decay(state,0.01),"nothing left to decay");
        assertEquals(0,MechanicDamage.resist(state,MechanicDamage.MELEE));
        // A reloaded copy keeps whatever remained before.
        var kept=adaptState();
        MechanicDamage.build(kept,MechanicDamage.MAGIC,0.05,0.35);
        var reloaded=kept.copy();
        assertEquals(0.05,MechanicDamage.resist(reloaded,MechanicDamage.MAGIC));
    }

    @Test void adaptationStateRoundTripsThroughNbtAndSurvivesReload() {
        var state=boundState(UUID.randomUUID(),UUID.randomUUID(),List.of(MechanicState.ADAPTATION),0);
        var adapt=new CompoundTag();
        adapt.putDouble("Cap",0.35);
        adapt.putDouble("Step",0.05);
        adapt.putDouble("Decay",0.35/600.0);
        state.put(MechanicState.ADAPT,adapt);
        state.put(MechanicState.ADAPT_RESISTANCE,new ListTag());
        MechanicDamage.build(state,MechanicDamage.EXPLOSION,0.05,0.35);
        MechanicDamage.build(state,MechanicDamage.EXPLOSION,0.05,0.35);
        var reloaded=state.copy();
        assertEquals(0.1,MechanicDamage.resist(reloaded,MechanicDamage.EXPLOSION));
        assertEquals(0.35,reloaded.getCompound(MechanicState.ADAPT).getDouble("Cap"));
        assertTrue(MechanicDamage.decay(reloaded,0.35/600.0));
        assertEquals(0.1-0.35/600.0,MechanicDamage.resist(reloaded,MechanicDamage.EXPLOSION));
    }

    private static CompoundTag adaptState() {
        var state=new CompoundTag();
        var adapt=new CompoundTag();
        adapt.putDouble("Cap",0.35);
        adapt.putDouble("Step",0.05);
        adapt.putDouble("Decay",0.01);
        state.put(MechanicState.ADAPT,adapt);
        state.put(MechanicState.ADAPT_RESISTANCE,new ListTag());
        return state;
    }
}
