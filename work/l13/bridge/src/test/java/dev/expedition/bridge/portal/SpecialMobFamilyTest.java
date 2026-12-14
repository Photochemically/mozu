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
        assertNull(ReinforcementEvents.adoptReceiptTag(new CompoundTag(), childUnit), "no receipt means no adoption");
        assertFalse(child.contains("Extra"), "adoption copies nothing beyond the receipt");
    }
}
