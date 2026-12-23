package dev.expedition.bridge.domain;

import java.util.*;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import dev.expedition.bridge.domain.PumpkinTrigger.Claim;

/** Two native replacements, two ordered admissions each. Confirmations survive unloading and death. */
public final class PumpkinChain {
    public enum Role {
        MOUNT("felsteed","lords_felsteed"),
        RIDER("sir_pumpkinhead_without_horse","lord_pumpkinhead_withouta_horse"),
        BODY("sir_the_headless","lord_the_headless"),
        HEAD("pumpkinhead","lord_pumpkinhead_head");

        private final String sir,lord;
        Role(String sir,String lord){this.sir=sir;this.lord=lord;}
        public String type(Branch branch){return "born_in_chaos_v1:"+(branch==Branch.SIR?sir:lord);}
        public boolean firstPair(){return this==MOUNT || this==RIDER;}
    }
    public enum Status { PENDING, REFUSED, JOINED }
    public static final int MAX_ATTEMPTS=3;
    public record Entry(Role role,UUID parent,UUID entity,int attempts,Status status) {
        public Entry {
            Objects.requireNonNull(role);
            Objects.requireNonNull(parent);
            Objects.requireNonNull(entity);
            Objects.requireNonNull(status);
            if(attempts<1 || attempts>MAX_ATTEMPTS)throw new IllegalArgumentException("Invalid pumpkin admission count");
        }
        Entry with(Status status){return new Entry(role,parent,entity,attempts,status);}
    }
    public interface Admission {
        boolean checkpoint();
        boolean parentPresent();
        boolean canPlace(Role role);
        Status add(Entry entry);
    }

    private final Claim root;
    private final PumpkinMinions minions;
    private final EnumMap<Role,Entry> entries=new EnumMap<>(Role.class);
    private boolean busy;
    // Proof that Monster.die accepted this exact head. It may still be animating or unloaded.
    private UUID acceptedDeath;
    public record Reward(UUID head,String type,boolean cancelled,Map<String,Integer> items) {
        public Reward {
            Objects.requireNonNull(head);
            Objects.requireNonNull(type);
            if(items.size()>512)throw new IllegalArgumentException("Too many pumpkin drop kinds");
            items=Collections.unmodifiableMap(new TreeMap<>(items));
            items.forEach((key,n)->{
                if(key.length()>512||!key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||n==null||n<1)
                    throw new IllegalArgumentException("Invalid pumpkin drop");
            });
        }
    }
    private Reward reward;
    public Reward reward(){return reward;}
    public boolean recordDrops(Reward proposed,java.util.function.BooleanSupplier checkpoint){
        if(!reserve(proposed))return false;
        if(!checkpoint.getAsBoolean()){
            // A later ordinary world save must not make a rejected event look deliverable.
            reward=new Reward(proposed.head(),proposed.type(),true,proposed.items());
            return false;
        }
        return !proposed.cancelled();
    }
    public boolean reserve(Reward proposed) {
        if(reward!=null||acceptedDeath!=null||!joinedHead(proposed.head(),proposed.type()))return false;
        reward=proposed;
        return true;
    }
    private long retryAfter=Long.MIN_VALUE;

    public PumpkinChain(Claim root,List<Entry> saved) {
        this(root,saved,PumpkinMinions.History.EMPTY);
    }

    PumpkinChain(Claim root,List<Entry> saved,PumpkinMinions.History history) {
        this.root=Objects.requireNonNull(root);
        var seen=new HashSet<UUID>();
        seen.add(root.entity());
        var order=Role.values();
        boolean next=true;
        for(var e:saved) {
            if(!next || entries.size()>=order.length || e.role()!=order[entries.size()]
                    || !e.parent().equals(parent(e.role())) || !seen.add(e.entity()))
                throw new IllegalArgumentException("Invalid pumpkin phase lineage");
            entries.put(e.role(),e);
            next=e.status()==Status.JOINED;
        }
        minions=new PumpkinMinions(this,root,history.entries(),history.attempts(),history.refused());
    }
    public PumpkinMinions minions(){return minions;}
    public List<Entry> entries(){return List.copyOf(entries.values());}
    public Entry get(Role role){return entries.get(role);}
    public UUID acceptedDeath(){return acceptedDeath;}

    public boolean joinedHead(UUID id,String type) {
        return joined(Role.HEAD) && get(Role.HEAD).entity().equals(id) && type(Role.HEAD).equals(type);
    }
    public boolean acceptDeath(UUID id,String type) {
        if(acceptedDeath!=null || !joinedHead(id,type))return false;
        acceptedDeath=id;
        return true;
    }
    public String type(Role role){return role.type(root.branch());}
    private UUID parent(Role role){return role.firstPair()?root.entity():get(Role.RIDER).entity();}
    private boolean joined(Role role){return get(role)!=null && get(role).status()==Status.JOINED;}

    public boolean matches(Role role,UUID parent,UUID entity,String type) {
        var e=get(role);
        return e!=null && e.entity().equals(entity) && e.parent().equals(parent) && type(role).equals(type);
    }

    /** Only the root and its admitted unmounted successor can split. No spatial guessing. */
    public Role successor(UUID entity,String type) {
        if(root.entity().equals(entity) && root.branch().root.equals(type))return Role.RIDER;
        if(joined(Role.RIDER) && get(Role.RIDER).entity().equals(entity) && type(Role.RIDER).equals(type))return Role.HEAD;
        return null;
    }
    public boolean retired(UUID entity,String type) {
        var successor=successor(entity,type);
        return successor!=null && joined(successor);
    }
    public boolean recover(Role role,UUID parent,UUID entity,String type) {
        if(busy || !matches(role,parent,entity,type) || get(role).status()!=Status.PENDING)return false;
        entries.put(role,get(role).with(Status.JOINED));
        return true;
    }

    /** Reserve before calling Forge. Never reissue an indeterminate admission, even after a restart. */
    public boolean advance(UUID parent,String type,long tick,Admission world) {
        Role last=successor(parent,type);
        if(last==null || joined(last) || busy || tick<retryAfter)return false;
        busy=true;
        try {
            Role first=last==Role.RIDER?Role.MOUNT:Role.BODY;
            var pair=List.of(first,last);
            for(var role:pair) {
                if(joined(role))continue;
                var prior=get(role);
                if(prior!=null && (prior.status()!=Status.REFUSED || prior.attempts()>=MAX_ATTEMPTS))return false;
            }
            if(!world.parentPresent())return false;
            retryAfter=tick+40;
            // A blocked or unloaded site is not a Forge admission refusal. Check both before either add.
            for(var role:pair)if(!joined(role) && !world.canPlace(role))return false;
            for(var role:pair) {
                if(joined(role))continue;
                if(!world.parentPresent())return false;
                Entry prior=get(role);
                var ticket=new Entry(role,parent,prior==null?UUID.randomUUID():prior.entity(),
                        prior==null?1:prior.attempts()+1,Status.PENDING);
                entries.put(role,ticket);
                if(!world.checkpoint()) {
                    // No insertion was attempted. Retain the earlier state in memory.
                    if(prior==null)entries.remove(role);else entries.put(role,prior);
                    return false;
                }
                Status status=world.add(ticket);
                if(status==Status.PENDING)return false;
                entries.put(role,ticket.with(status));
                if(status==Status.REFUSED) {
                    world.checkpoint(); // A stale disk copy will stay locked, never replay the call.
                    return false;
                }
            }
            // Both exact objects were admitted. On write failure the durable intent still prevents replay.
            world.checkpoint();
            retryAfter=Long.MIN_VALUE;
            return world.parentPresent();
        } finally {busy=false;}
    }
}
