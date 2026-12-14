package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.PortalNbt;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity.RemovalReason;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static dev.expedition.bridge.domain.SpecialMobCompat.*;
import static dev.expedition.bridge.domain.SpecialFamilyLedger.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class CreeperLifecycleTest {
    private final UUID unit=UUID.randomUUID(),other=UUID.randomUUID();

    @Test void onlyTerminalDiscardAfterExplosionCanSettleTheCreeper() {
        var receipt=new CompoundTag();
        for(var reason:RemovalReason.values())
            assertFalse(ReinforcementEvents.countableRemoval(true,reason,true,receipt,unit));
        receipt.putUUID("CreeperTerminal",unit);
        for(var reason:RemovalReason.values()) {
            assertEquals(reason==RemovalReason.DISCARDED,
                    ReinforcementEvents.countableRemoval(true,reason,true,receipt.copy(),unit));
            assertFalse(ReinforcementEvents.countableRemoval(true,reason,false,receipt,unit));
            assertFalse(ReinforcementEvents.countableRemoval(true,reason,true,receipt,other));
            assertEquals(reason==RemovalReason.KILLED,
                    ReinforcementEvents.countableRemoval(false,reason,true,receipt,unit));
        }
    }

    @Test void oneReceiptSurvivesReentryAndTheNextOpeningUnitCompletesTheWave() {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_mutant_creeper_iv")).findFirst().orElseThrow();
        var p=gate.record(new PortalRecord.Site("minecraft:overworld",0,65,0),gate.defaultSeed());
        var dim="dimdoors:dungeon_pockets";
        p.reserve(p.selection().content().target(),new PortalRecord.Destination(dim,12,
                new BlockBounds(0,50,0,50,110,50),new PortalRecord.Site(dim,5,60,5)));
        p.registerExit(new PortalRecord.Site(dim,40,60,40));
        p.generationStarted();
        p.generationComplete();
        assertEquals(1,p.reinforcementLimit());
        assertEquals(0,p.reinforcements().defeat(unit,p.effectiveTier(),p.reinforcementLimit()));
        var reloaded=PortalNbt.read(PortalNbt.write(p));
        assertEquals(-1,reloaded.reinforcements().defeat(unit,4,1));
        assertEquals(1,reloaded.reinforcements().defeat(other,4,1));
    }

    @Test void twoMothersCannotReleaseOrSpendEachOthersFourSeats() {
        var ledger=new SpecialFamilyLedger();
        var a=ledger.forRoot(unit,MUTANT_CREEPER);
        var b=ledger.forRoot(other,MUTANT_CREEPER);
        for(var family:java.util.List.of(a,b)) {
            assertEquals(REJECTED,family.attempt(()->SpecialFamilyLedger.Addition.failed(REJECTED)));
            for(int i=0;i<4;i++)assertEquals(ADMITTED,family.attempt(()->SpecialFamilyLedger.Addition.accepted(UUID.randomUUID())));
            assertEquals(CAP,family.attempt(()->fail("full family must not create a fifth child")));
        }
        assertFalse(a.release(b.members().get(1)));
        assertTrue(a.release(a.members().get(0)));
        assertEquals(CAP,b.attempt(()->fail("other mother is still full")));
        assertEquals(ADMITTED,a.attempt(()->SpecialFamilyLedger.Addition.accepted(UUID.randomUUID())));
    }

    @Test void ownerMismatchOrTamingInvalidatesCombatAdmission() {
        assertTrue(SpecialMobEvents.ownedMinion(unit,unit,false));
        assertFalse(SpecialMobEvents.ownedMinion(unit,other,false));
        assertFalse(SpecialMobEvents.ownedMinion(unit,null,false));
        assertFalse(SpecialMobEvents.ownedMinion(unit,unit,true));
    }

    @Test void combatTravelRestrictionExcludesPetsAndUnrelatedSummons() {
        var tag=new CompoundTag();
        assertFalse(SpecialMobEvents.combatMinion(null,CREEPER_MINION));
        tag.putString("Root",MUTANT_CREEPER);
        tag.putString("Role",SpecialMobFamily.ROLE_ROOT);
        assertFalse(SpecialMobEvents.combatMinion(tag,CREEPER_MINION));
        tag.putString("Role",SpecialMobFamily.ROLE_SUMMON);
        assertTrue(SpecialMobEvents.combatMinion(tag,CREEPER_MINION));
        assertFalse(SpecialMobEvents.combatMinion(tag,MUTANT_CREEPER));
        tag.putString("Root",MUTANT_ZOMBIE);
        assertFalse(SpecialMobEvents.combatMinion(tag,CREEPER_MINION));
    }

    @Test void tameVetoOrWrongPlayerCannotProduceAnUncountedWildMinion() {
        var egg=new CompoundTag();
        egg.putUUID("Owner",unit);
        assertFalse(CreeperRewardEgg.matches(egg,true,unit));
        egg.putUUID("Portal",UUID.randomUUID());
        egg.putUUID("Family",other);
        assertTrue(CreeperRewardEgg.matches(egg.copy(),true,unit));
        assertFalse(CreeperRewardEgg.matches(egg,true,other));
        assertFalse(CreeperRewardEgg.matches(egg,false,unit));
        assertFalse(CreeperRewardEgg.matches(egg,false,null));
    }
}
