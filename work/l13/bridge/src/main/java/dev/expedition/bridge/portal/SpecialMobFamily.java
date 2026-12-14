package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.domain.SpecialMobCompat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;

import java.util.UUID;

/**
 * Split/copy/summon family bookkeeping for the four P1 special mobs (SPECIAL_MOB_COMPAT.md).
 *
 * <p>Native procedure redirects carry the true parent. Only confirmed additions are bound.
 * The portal owns the durable capacity and settlement identities.</p>
 *
 * <p>Family roles: {@code root} (the budget-drawn opening member), {@code heir} (the single
 * child that inherits the reinforcement receipt and the paid mechanics), {@code sibling}
 * (any other split/copy body, plain) and {@code summon} (a capped resurrected zombie raised
 * by a mutant zombie family). Roots are discarded without death by their own mods, so no
 * removal path ever awards the family a kill; only a child KILLED with the heir
 * receipt counts toward reinforcement waves, exactly once per family.</p>
 */
public final class SpecialMobFamily {
    private SpecialMobFamily() {}

    /** Persistent-data key holding the family state on every family entity. */
    public static final String KEY = "expedition_bridge:special_family";
    /** Entity tag marking a budget-drawn family root. */
    public static final String ROOT_TAG = "expedition_bridge:special_root";
    /** Entity tag marking an adopted split/copy child. */
    public static final String CHILD_TAG = "expedition_bridge:special_child";
    /** Entity tag marking a capped resurrected zombie of a mutant zombie family. */
    public static final String SUMMON_TAG = "expedition_bridge:special_summon";

    public static final String ROLE_ROOT = "root", ROLE_HEIR = "heir", ROLE_SIBLING = "sibling", ROLE_SUMMON = "summon";

    /** Binds the opening member as a family root. No-op for ordinary budget mobs. */
    public static void bindRoot(Mob mob, PortalRecord portal) {
        var rootId = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if (!SpecialMobCompat.isSpecialMob(rootId)) return;
        var state = new CompoundTag();
        state.putUUID("Family", mob.getUUID());
        state.putUUID("Portal", portal.id());
        state.putInt("Pocket", portal.destination().nativePocketId());
        state.putString("Root", rootId);
        state.putString("Role", ROLE_ROOT);
        int cap = SpecialMobCompat.familySummonCap(rootId);
        if (cap > 0) state.putInt("Cap", cap);
        mob.getPersistentData().put(KEY, state);
        if (!mob.addTag(ROOT_TAG)) throw new IllegalStateException("Cannot mark special-mob family root " + rootId);
    }

    public static void registerOpening(Mob mob,PortalRecord portal) {
        if(!isRoot(mob))return;
        String type=state(mob).getString("Root");
        if(SpecialMobCompat.isFamilyRoot(type) || SpecialMobCompat.familySummonCap(type)>0)
            portal.specialFamilies().forRoot(mob.getUUID(),type);
    }

    /** Family state on an entity, or null when it carries none. */
    public static CompoundTag state(Mob mob) {
        return mob.getPersistentData().contains(KEY, Tag.TAG_COMPOUND)
                ? mob.getPersistentData().getCompound(KEY) : null;
    }

    /** Whether this entity is the root of a tracked special-mob family. */
    public static boolean isRoot(Mob mob) {
        return mob.getTags().contains(ROOT_TAG) && state(mob) != null
                && ROLE_ROOT.equals(state(mob).getString("Role"));
    }

    /**
     * Child state for adoption. The first adopted child of a family is the heir; the root
     * state records its UUID so a reload-independent decision needs no level scan. Returns
     * null when the root state is malformed.
     */
    public static CompoundTag childState(CompoundTag rootState, String childType, boolean heir) {
        if (rootState == null || !rootState.hasUUID("Family") || !rootState.hasUUID("Portal")
                || !rootState.contains("Pocket", Tag.TAG_INT)) return null;
        var state = new CompoundTag();
        state.putUUID("Family", rootState.getUUID("Family"));
        state.putUUID("Portal", rootState.getUUID("Portal"));
        state.putInt("Pocket", rootState.getInt("Pocket"));
        state.putString("Root", rootState.getString("Root"));
        state.putString("Type", childType);
        state.putString("Role", heir ? ROLE_HEIR : ROLE_SIBLING);
        return state;
    }

    /** Summon state for a resurrected zombie attributed to a mutant zombie family. */
    public static CompoundTag summonState(CompoundTag rootState) {
        if (rootState == null || !rootState.hasUUID("Family") || !rootState.hasUUID("Portal")
                || !rootState.contains("Pocket", Tag.TAG_INT)) return null;
        var state = new CompoundTag();
        state.putUUID("Family", rootState.getUUID("Family"));
        state.putUUID("Portal", rootState.getUUID("Portal"));
        state.putInt("Pocket", rootState.getInt("Pocket"));
        state.putString("Root", rootState.getString("Root"));
        state.putString("Role", ROLE_SUMMON);
        return state;
    }

    /** Records the heir on the root state during adoption (first child wins). */
    public static void recordHeir(CompoundTag rootState, UUID heir) {
        if (rootState != null && !hasHeir(rootState)) rootState.putUUID("Heir", heir);
    }

    /** Whether the root state already designated an heir. */
    public static boolean hasHeir(CompoundTag rootState) {
        return rootState != null && rootState.hasUUID("Heir");
    }

    /** Whether the entity is a family summon (a capped resurrected zombie). */
    public static boolean isSummon(Mob mob) {
        var state = state(mob);
        return mob.getTags().contains(SUMMON_TAG) && state != null && ROLE_SUMMON.equals(state.getString("Role"));
    }

    /** Whether the entity is an adopted family child (heir or sibling). */
    public static boolean isChild(Mob mob) {
        var state = state(mob);
        return mob.getTags().contains(CHILD_TAG) && state != null
                && (ROLE_HEIR.equals(state.getString("Role")) || ROLE_SIBLING.equals(state.getString("Role")));
    }

    /** Family identity UUID of a family entity, or null. */
    public static UUID familyOf(Mob mob) {
        var state = state(mob);
        return state != null && state.hasUUID("Family") ? state.getUUID("Family") : null;
    }

    // Pure tag-level predicates mirroring the entity helpers, so the adoption rules stay
    // unit-testable without a live world; the event handler uses the entity variants.
    public static UUID familyOfState(CompoundTag state) {
        return state != null && state.hasUUID("Family") ? state.getUUID("Family") : null;
    }
    public static boolean isRootState(CompoundTag state) {
        return state != null && ROLE_ROOT.equals(state.getString("Role"));
    }
    public static boolean isChildState(CompoundTag state) {
        return state != null && (ROLE_HEIR.equals(state.getString("Role")) || ROLE_SIBLING.equals(state.getString("Role")));
    }
    public static boolean isSummonState(CompoundTag state) {
        return state != null && ROLE_SUMMON.equals(state.getString("Role"));
    }
}
