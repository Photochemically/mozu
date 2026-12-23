package dev.expedition.bridge.domain;

import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** One server tick's loaded hostile population. A successful add updates the same census. */
public final class PocketPopulation {
    public static final String IMP="born_in_chaos_v1:bone_imp_minion";
    public static final String BABY="born_in_chaos_v1:baby_skeleton_minion";
    private static final Set<String> CHILDREN=Set.of(IMP,"born_in_chaos_v1:maggot");
    private final boolean tower;

    public PocketPopulation(){this(false);}
    public PocketPopulation(boolean tower){this.tower=tower;}

    public static boolean managedChild(ResourceLocation id,boolean tower) {
        return managedChild(id) || tower && BABY.equals(id.toString());
    }
    private final Map<UUID,ResourceLocation> individuals=new HashMap<>();
    private final Map<ResourceLocation,Integer> types=new HashMap<>();
    private final Set<UUID> summons=new HashSet<>();

    public enum Vote { UNCONFIGURED, ROSTER, PRIOR_DENIAL, NATIVE_PREDICATE, WEIGHT, TOTAL_CAP, TYPE_CAP, SUMMON_CAP, ALTAR, ALLOW }
    public record Count(int total,int type,int summons) {}
    public static boolean managedChild(ResourceLocation id) {
        // Excludes the phase replacement, which inherits the existing boss's slot.
        return CHILDREN.contains(id.toString());
    }

    public void add(UUID uuid,ResourceLocation id,boolean summoned) {
        if(individuals.putIfAbsent(uuid,id)!=null)return;
        types.merge(id,1,Integer::sum);
        if(summoned && managedChild(id,tower))summons.add(uuid);
    }
    public void remove(UUID uuid) {
        var type=individuals.remove(uuid);
        if(type!=null)types.computeIfPresent(type,(id,n)->n<=1?null:n-1);
        summons.remove(uuid);
    }

    public int total(){return individuals.size();}
    public int summons(){return summons.size();}
    public Set<UUID> ids(){return Set.copyOf(individuals.keySet());}
    public Count count(ResourceLocation id) {
        return new Count(individuals.size(),types.getOrDefault(id,0),summons.size());
    }
    public Map<ResourceLocation,Integer> byType(){return Map.copyOf(types);}

    public static Vote limit(Count count,InstanceRespawnRoster.Caps caps,int tier,ResourceLocation type,boolean child) {
        if(count.total()>=caps.tierLimit(tier))return Vote.TOTAL_CAP;
        int max=caps.entityLimit(type);
        if(max>0 && count.type()>=max)return Vote.TYPE_CAP;
        if(child && count.summons()>=caps.maxSummons())return Vote.SUMMON_CAP;
        return Vote.ALLOW;
    }
}
