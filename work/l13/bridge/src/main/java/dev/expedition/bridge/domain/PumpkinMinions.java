package dev.expedition.bridge.domain;

import java.util.*;
import dev.expedition.bridge.domain.PumpkinChain.Role;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;

/** Bounded history for one isolated altar. Neither a chunk unload nor a missing UUID frees a slot. */
public final class PumpkinMinions {
    public enum Kind {
        MR("mr_pumpkin"), MRS("mrs_pumpkin"), BRUISER("pumpkin_bruiser"),
        DUNCE("pumpkin_dunce"), SENOR("senor_pumpkin"), BOMB("pumpkin_bomb");
        public final String type;
        Kind(String path){type="born_in_chaos_v1:"+path;}
        public static Kind find(String type) {
            for(var kind:values())if(kind.type.equals(type))return kind;
            return null;
        }
    }
    public enum State { PENDING, ACTIVE, KILLED, REMOVED, SPENT }
    public enum Result { BLOCKED, REFUSED, UNCERTAIN, JOINED }
    public record Entry(UUID parent,UUID entity,Kind kind,State state) {
        public Entry {
            Objects.requireNonNull(parent);
            Objects.requireNonNull(entity);
            Objects.requireNonNull(kind);
            Objects.requireNonNull(state);
            if(parent.equals(entity) || state==State.SPENT && kind!=Kind.BRUISER)
                throw new IllegalArgumentException("Invalid pumpkin minion");
        }
        Entry with(State next){return new Entry(parent,entity,kind,next);}
    }
    public interface Admission {
        default boolean allowed(){return true;}
        /** Reserve identity before any add. False means no insertion was attempted. */
        boolean checkpoint();
        Result insert(Entry ticket);
    }

    public record History(List<Entry> entries,long attempts,long refused) {
        public static final History EMPTY=new History(List.of(),0,0);
        public History {entries=List.copyOf(entries);}
    }

    private final PumpkinChain chain;
    private final PumpkinTrigger.Claim root;
    private final Map<UUID,Entry> history=new LinkedHashMap<>();
    private long attempts,refused;
    private boolean busy;

    PumpkinMinions(PumpkinChain chain,PumpkinTrigger.Claim root,List<Entry> saved,long attempts,long refused) {
        this.chain=chain;
        this.root=root;
        this.attempts=attempts;
        this.refused=refused;
        if(saved.size()>totalLimit() || refused<0 || attempts<refused || attempts-refused<saved.size())
            throw new IllegalArgumentException("Invalid pumpkin minion counts");
        var used=new HashSet<UUID>();
        for(var e:saved) {
            var parent=history.get(e.parent());
            if(parent==null ? !direct(e.parent(),e.kind(),true) :
                    parent.state()!=State.SPENT || e.kind()!=Kind.DUNCE || !used.add(parent.entity()))
                throw new IllegalArgumentException("Invalid pumpkin minion lineage");
            if(e.entity().equals(root.entity()) || chain.entries().stream().anyMatch(s->s.entity().equals(e.entity()))
                    || history.putIfAbsent(e.entity(),e)!=null)
                throw new IllegalArgumentException("Duplicate pumpkin member");
        }
        if(occupied()>liveLimit())throw new IllegalArgumentException("Too many pumpkin minions");
    }

    // Engineering caps for bic_pumpkin_v only. A Lord hit can already produce four attempts.
    private static final int SIR_LIMIT=4,LORD_LIMIT=8;
    public static final int MAX_HISTORY=LORD_LIMIT*3;
    public int liveLimit(){return root.branch()==Branch.SIR?SIR_LIMIT:LORD_LIMIT;}
    public int totalLimit(){return liveLimit()*3;}
    public long attempts(){return attempts;}
    public long refused(){return refused;}
    public int occupied(){return (int)history.values().stream().filter(e->e.state()==State.ACTIVE || e.state()==State.PENDING).count();}
    public int confirmed(){return (int)history.values().stream().filter(e->e.state()!=State.PENDING).count();}
    public List<Entry> entries(){return List.copyOf(history.values());}
    public Entry get(UUID id){return history.get(id);}

    private boolean stage(UUID id,Role role) {
        var slot=chain.get(role);
        return slot!=null && slot.status()==PumpkinChain.Status.JOINED && slot.entity().equals(id);
    }
    private boolean direct(UUID id,Kind kind,boolean historical) {
        if(root.branch()==Branch.SIR ? kind!=Kind.MR : kind==Kind.MR)return false;
        if(id.equals(root.entity()))return historical || !chain.retired(id,root.branch().root);
        if(stage(id,Role.RIDER))return historical || !chain.retired(id,chain.type(Role.RIDER));
        return kind==Kind.BOMB && stage(id,Role.HEAD) && (historical || chain.acceptedDeath()==null);
    }
    private boolean validSource(UUID id,String type,Kind kind,boolean death) {
        if(death) {
            var from=get(id);
            return from!=null && from.kind()==Kind.BRUISER && from.kind().type.equals(type)
                    && from.state()==State.KILLED && kind==Kind.DUNCE;
        }
        if(!direct(id,kind,false))return false;
        return id.equals(root.entity())?root.branch().root.equals(type):
                chain.type(stage(id,Role.RIDER)?Role.RIDER:Role.HEAD).equals(type);
    }

    /** A native hit can loop at a single instruction. Count each call; do not reroll or retry. */
    public Result admit(UUID parent,String type,Kind kind,boolean death,Admission action) {
        if(attempts==Long.MAX_VALUE)return Result.BLOCKED;
        attempts++;
        if(busy || kind==null || !validSource(parent,type,kind,death))return Result.BLOCKED;
        if(death)history.put(parent,get(parent).with(State.SPENT)); // one death callback, even at cap
        if(history.size()>=totalLimit() || occupied()>=liveLimit())return Result.BLOCKED;
        busy=true;
        try {
            if(!action.allowed())return Result.BLOCKED;
            var ticket=new Entry(parent,UUID.randomUUID(),kind,State.PENDING);
            history.put(ticket.entity(),ticket);
            // Exceptions or ambiguous Forge results leave a non-replayable reservation.
            var result=action.checkpoint()?action.insert(ticket):Result.REFUSED;
            switch(result) {
                case REFUSED -> {history.remove(ticket.entity());refused++;}
                case JOINED -> history.put(ticket.entity(),ticket.with(State.ACTIVE));
                case UNCERTAIN -> {}
                default -> throw new IllegalStateException("Invalid insertion outcome");
            }
            return result;
        } finally {busy=false;}
    }
    public boolean matches(UUID id,UUID parent,String type) {
        var e=get(id);
        return e!=null && e.parent().equals(parent) && e.kind().type.equals(type);
    }
    /** Stale entity chunks can predate a terminal departure written with a newer admission. */
    public boolean retired(UUID id,UUID parent,String type) {
        if(!matches(id,parent,type))return false;
        return switch(get(id).state()) {
            case KILLED, REMOVED, SPENT -> true;
            case ACTIVE, PENDING -> false;
        };
    }
    /** Called only after the same marked object has been located in the owning world. */
    public boolean recover(UUID id,UUID parent,String type) {
        if(busy || !matches(id,parent,type) || get(id).state()!=State.PENDING)return false;
        history.put(id,get(id).with(State.ACTIVE));
        return true;
    }
    /** An unloaded or dimension-changing member stays charged. Only terminal removal releases capacity. */
    public boolean finish(UUID id,UUID parent,String type,boolean killed) {
        if(!matches(id,parent,type) || get(id).state()!=State.ACTIVE)return false;
        history.put(id,get(id).with(killed?State.KILLED:State.REMOVED));
        return true;
    }
}
