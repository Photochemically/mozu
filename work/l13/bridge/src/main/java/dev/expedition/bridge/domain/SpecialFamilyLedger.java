package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.Supplier;

/** Owned by one PortalRecord. A split slot never refills. Only a destroyed summon frees a slot. */
public final class SpecialFamilyLedger {
    public enum Result { ADMITTED, CAP, UNSAFE, REJECTED, REENTRANT }
    public record Addition(UUID unit,Result result) {
        public Addition {
            if((unit!=null)!=(result==Result.ADMITTED))throw new IllegalArgumentException("Invalid family addition");
        }
        public static Addition accepted(UUID unit){return new Addition(unit,Result.ADMITTED);}
        public static Addition failed(Result result){return new Addition(null,result);}
    }

    public static final class Family {
        private final String root;
        private final LinkedHashSet<UUID> members=new LinkedHashSet<>();
        private final EnumMap<Result,Integer> outcomes=new EnumMap<>(Result.class);
        private boolean adding;
        private Family(String type) {
            if(!SpecialMobCompat.isFamilyRoot(type) && SpecialMobCompat.familySummonCap(type)==0)
                throw new IllegalArgumentException("Unsupported family root "+type);
            root=type;
        }
        public String root(){return root;}
        public boolean split(){return SpecialMobCompat.isFamilyRoot(root);}
        public int capacity(){return split()?SpecialMobCompat.familyChildren(root).size():SpecialMobCompat.familySummonCap(root);}
        public UUID heir(){return split() && !members.isEmpty()?members.iterator().next():null;}
        public List<UUID> members(){return List.copyOf(members);}
        public Map<Result,Integer> outcomes(){return Map.copyOf(outcomes);}
        public boolean release(UUID unit){return !split() && members.remove(unit);}

        /** The supplier must confirm actual world membership after Forge listeners have finished. */
        public Result attempt(Supplier<Addition> spawn) {
            if(adding)return count(Result.REENTRANT);
            if(members.size()>=capacity())return count(Result.CAP);
            adding=true;
            try {
                var added=spawn.get();
                if(added.result()==Result.ADMITTED && !members.add(added.unit()))
                    throw new IllegalStateException("Duplicate UUID in special family");
                return count(added.result());
            } finally {adding=false;}
        }
        private Result count(Result result) {
            outcomes.merge(result,1,(a,b)->a==Integer.MAX_VALUE?a:a+b);
            return result;
        }
    }

    private final Map<UUID,Family> families=new LinkedHashMap<>();
    public Map<UUID,Family> all(){return Collections.unmodifiableMap(families);}
    public Family forRoot(UUID root,String type) {
        var family=families.computeIfAbsent(Objects.requireNonNull(root),id->new Family(type));
        if(!family.root().equals(type))throw new IllegalArgumentException("Special family changed type");
        return family;
    }
    public void restore(UUID id,String type,List<UUID> units,Map<Result,Integer> outcomes) {
        var family=new Family(type);
        family.members.addAll(units);
        int successes=outcomes.getOrDefault(Result.ADMITTED,0);
        if(family.members.size()!=units.size() || units.contains(id) || units.size()>family.capacity()
                || outcomes.values().stream().anyMatch(n->n<0) || successes<units.size()
                || (family.split() && successes!=units.size()) || families.containsKey(id))
            throw new IllegalArgumentException("Invalid saved special family "+id);
        family.outcomes.putAll(outcomes);
        families.put(id,family);
    }
}
