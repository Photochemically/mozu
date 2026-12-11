package dev.expedition.bridge.domain;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/**
 * Configuration-driven roster for natural respawns inside bridged expedition pockets and
 * in limbo. Only {@code MobSpawnType.NATURAL} spawns consult this roster; spawner, structure
 * and command spawns stay untouched by design.
 *
 * <p>Missing scopes do not activate filtering. An explicit empty roster disables natural
 * spawns for that scope. Entries are entity IDs.</p>
 */
public final class InstanceRespawnRoster {
    public static final ResourceLocation MONOLITH = ResourceLocation.parse("dimdoors:monolith");
    private final Map<Integer,Set<ResourceLocation>> pocketByTier;
    private final Set<ResourceLocation> limbo;
    private final boolean limboConfigured;

    public InstanceRespawnRoster(Map<Integer,Set<ResourceLocation>> pocketByTier,Set<ResourceLocation> limbo) {
        this(pocketByTier,limbo,true);
    }

    private InstanceRespawnRoster(Map<Integer,Set<ResourceLocation>> pocketByTier,Set<ResourceLocation> limbo,boolean limboConfigured) {
        var copied=new HashMap<Integer,Set<ResourceLocation>>();
        pocketByTier.forEach((tier,ids)->copied.put(tier,Set.copyOf(ids)));
        this.pocketByTier=Map.copyOf(copied);
        this.limboConfigured=limboConfigured;
        this.limbo=Set.copyOf(Objects.requireNonNull(limbo));
    }

    public static InstanceRespawnRoster defaults() {
        return new InstanceRespawnRoster(Map.of(),Set.of(MONOLITH),false);
    }

    /** Whether a natural respawn of this type is allowed in a pocket of the given tier. */
    public boolean allowsPocketRespawn(int tier,ResourceLocation type) {
        var roster=pocketByTier.get(tier);
        return roster!=null && roster.contains(type);
    }

    /** Whether a natural respawn of this type is allowed in limbo. */
    public boolean allowsLimboRespawn(ResourceLocation type) {
        return limbo.contains(type);
    }

    public boolean filtersPocket(int tier) { return pocketByTier.containsKey(tier); }
    public boolean filtersLimbo() { return limboConfigured; }

    public Map<Integer,Set<ResourceLocation>> pocketByTier() { return pocketByTier; }
    public Set<ResourceLocation> limbo() { return limbo; }

    /**
     * Parses an optional {@code respawn_roster} settings section. A missing section yields
     * the defaults. Malformed tiers, entity IDs or unknown tokens are rejected, never
     * silently dropped. Tier 0 addresses unowned dungeon pockets (native DD pockets and
     * gold reward rooms without a bridged identity); tiers 1..5 are exploration tiers.
     */
    public static InstanceRespawnRoster read(JsonObject root) {
        if(root==null || !root.has("respawn_roster"))return defaults();
        var section=root.getAsJsonObject("respawn_roster");
        var pocketByTier=new HashMap<Integer,Set<ResourceLocation>>();
        if(section.has("pocket_by_tier")) {
            var tiers=section.getAsJsonObject("pocket_by_tier");
            for(var entry:tiers.entrySet()) {
                int tier;
                try { tier=Integer.parseInt(entry.getKey()); }
                catch(NumberFormatException e) { throw new IllegalArgumentException("Invalid roster tier: "+entry.getKey()); }
                if(tier<0 || tier>5)throw new IllegalArgumentException("Roster tier outside 0..5: "+entry.getKey());
                pocketByTier.put(tier,readIds(entry.getValue(),"pocket_by_tier."+entry.getKey()));
            }
        }
        var limbo=section.has("limbo")?readIds(section.get("limbo"),"limbo"):Set.of(MONOLITH);
        return new InstanceRespawnRoster(pocketByTier,limbo,section.has("limbo"));
    }

    private static Set<ResourceLocation> readIds(JsonElement element,String path) {
        if(!element.isJsonArray())throw new IllegalArgumentException("Roster entries must be an array: "+path);
        var out=new LinkedHashSet<ResourceLocation>();
        for(var item:element.getAsJsonArray()) {
            if(!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("Roster entry must be an entity ID string: "+path);
            var id=ResourceLocation.tryParse(item.getAsString());
            if(id==null)throw new IllegalArgumentException("Malformed roster entity ID in "+path+": "+item.getAsString());
            out.add(id);
        }
        return out;
    }
}
