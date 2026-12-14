package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.SpecialMobCompat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure tag-level rules of the P1 family model (SPECIAL_MOB_COMPAT.md): the first adopted
 * child of a split/copy family is the sole heir (reinforcement receipt and paid mechanics),
 * later children stay plain siblings, mutant-zombie resurrections carry a separate summon
 * role, and no malformed state can be adopted. World lookups stay in SpecialMobEvents.
 */
class SpecialMobFamilyTest {

    private static CompoundTag rootState(String rootId) {
        var state = new CompoundTag();
        state.putUUID("Family", UUID.randomUUID());
        state.putUUID("Portal", UUID.randomUUID());
        state.putInt("Pocket", 7);
        state.putString("Root", rootId);
        state.putString("Role", SpecialMobFamily.ROLE_ROOT);
        int cap = SpecialMobCompat.familySummonCap(rootId);
        if (cap > 0) state.putInt("Cap", cap);
        return state;
    }

    @Test void childStateDesignatesHeirThenSibling() {
        var root = rootState(SpecialMobCompat.SIAMESE);
        var heir = SpecialMobFamily.childState(root, SpecialMobCompat.SIAMESE_LEFT, true);
        assertNotNull(heir);
        assertEquals(SpecialMobFamily.ROLE_HEIR, heir.getString("Role"));
        assertEquals(root.getUUID("Family"), heir.getUUID("Family"));
        assertEquals(root.getUUID("Portal"), heir.getUUID("Portal"));
        assertEquals(root.getInt("Pocket"), heir.getInt("Pocket"));
        assertEquals(SpecialMobCompat.SIAMESE, heir.getString("Root"));
        assertEquals(SpecialMobCompat.SIAMESE_LEFT, heir.getString("Type"));
        var sibling = SpecialMobFamily.childState(root, SpecialMobCompat.SIAMESE_RIGHT, false);
        assertEquals(SpecialMobFamily.ROLE_SIBLING, sibling.getString("Role"));
    }

    @Test void heirRecordedOnceOnTheRootState() {
        var root = rootState(SpecialMobCompat.PHANTOM_CREEPER);
        assertFalse(SpecialMobFamily.hasHeir(root));
        var heir = UUID.randomUUID();
        SpecialMobFamily.recordHeir(root, heir);
        SpecialMobFamily.recordHeir(root,UUID.randomUUID());
        assertTrue(SpecialMobFamily.hasHeir(root));
        assertEquals(heir, root.getUUID("Heir"));
    }

    @Test void malformedRootStateNeverAdopts() {
        assertNull(SpecialMobFamily.childState(null, SpecialMobCompat.SIAMESE_LEFT, true), "missing state");
        var broken = new CompoundTag();
        broken.putString("Root", SpecialMobCompat.SIAMESE);
        assertNull(SpecialMobFamily.childState(broken, SpecialMobCompat.SIAMESE_LEFT, true), "missing family/portal");
        assertNull(SpecialMobFamily.summonState(broken));
    }

    @Test void summonStateCarriesTheFamilyAndCapRole() {
        var root = rootState(SpecialMobCompat.MUTANT_ZOMBIE);
        var summon = SpecialMobFamily.summonState(root);
        assertNotNull(summon);
        assertEquals(SpecialMobFamily.ROLE_SUMMON, summon.getString("Role"));
        assertEquals(root.getUUID("Family"), summon.getUUID("Family"));
        assertEquals(SpecialMobCompat.MUTANT_ZOMBIE, summon.getString("Root"));
        assertEquals(SpecialMobCompat.MUTANT_ZOMBIE_RESURRECTION_CAP, root.getInt("Cap"));
    }

    @Test void familyIdentityAndRolesResolveFromEntityTags() {
        var root = rootState(SpecialMobCompat.SIAMESE);
        var family = root.getUUID("Family");
        assertEquals(family, SpecialMobFamily.familyOfState(root));
        assertTrue(SpecialMobFamily.isRootState(root));
        var heir = SpecialMobFamily.childState(root, SpecialMobCompat.SIAMESE_LEFT, true);
        assertTrue(SpecialMobFamily.isChildState(heir));
        assertFalse(SpecialMobFamily.isRootState(heir));
        var summon = SpecialMobFamily.summonState(root);
        assertTrue(SpecialMobFamily.isSummonState(summon));
        assertFalse(SpecialMobFamily.isChildState(summon));
    }

    @Test void successorCarriesThePaidShieldBalanceAndNoOldLinks() {
        var original=new CompoundTag();
        var old=UUID.randomUUID();
        var next=UUID.randomUUID();
        original.putUUID("Unit",old);
        original.putUUID("Guardian",UUID.randomUUID());
        original.putUUID("Symbiont",UUID.randomUUID());
        original.putInt("Native",1);
        original.putDouble("ArmorPool",2.5);
        var ids=new net.minecraft.nbt.ListTag();
        ids.add(net.minecraft.nbt.StringTag.valueOf("armor"));
        original.put("Ids",ids);
        var inherited=MechanicState.successorState(original,next,0);
        assertEquals(2.5,inherited.getDouble("ArmorPool"));
        assertEquals(next,inherited.getUUID("Unit"));
        assertEquals(1,MechanicState.slots(inherited));
        assertFalse(inherited.contains("Guardian") || inherited.contains("Symbiont"));
        assertEquals(0,MechanicState.absorbArmor(inherited,20));
        assertEquals(2.5,original.getDouble("ArmorPool"));
        assertEquals(old,original.getUUID("Unit"));
    }

    @Test void receiptAdoptionRebindsTheUnitOnly() {
        var parent = new CompoundTag();
        var portal = UUID.randomUUID();
        var pocket = 3;
        var parentUnit = UUID.randomUUID();
        parent.putUUID("Portal", portal);
        parent.putUUID("Unit", parentUnit);
        parent.putInt("Pocket", pocket);
        var childUnit = UUID.randomUUID();
        var child = ReinforcementEvents.adoptReceiptTag(parent, childUnit);
        assertEquals(portal, child.getUUID("Portal"));
        assertEquals(pocket, child.getInt("Pocket"));
        assertEquals(childUnit, child.getUUID("Unit"), "the heir carries its own unit id");
        assertNotEquals(parentUnit, child.getUUID("Unit"));
        assertEquals(parentUnit,ReinforcementEvents.creditId(child));
        var ledger=new dev.expedition.bridge.domain.ReinforcementLedger();
        assertEquals(0,ledger.defeat(ReinforcementEvents.creditId(child),4,1));
        assertEquals(-1,ledger.defeat(ReinforcementEvents.creditId(parent),4,1));
        assertEquals(0,ledger.claimed());
        assertEquals(1,ledger.defeat(UUID.randomUUID(),4,1));
        assertNull(ReinforcementEvents.adoptReceiptTag(new CompoundTag(), childUnit), "no receipt means no adoption");
        assertFalse(child.contains("Extra"), "adoption copies nothing beyond the receipt");
    }
}
