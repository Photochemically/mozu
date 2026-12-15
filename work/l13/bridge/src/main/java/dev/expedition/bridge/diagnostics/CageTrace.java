package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.domain.BlockBounds;
import java.util.*;

/** One bounded observation window. The key is the source block, never the candidate position. */
final class CageTrace {
    static final int MAX_CAGES=32, MAX_TYPES=16;
    static final long MAX_TICKS=6000;
    record Pos(int x,int y,int z) {}
    enum Result {
        ATTEMPT, BIOME_ADAPTED, INSTANCE_LIMIT, ORIGINAL_DENY, EVENT_DENY, EVENT_ALLOW, DEFAULT_ALLOW, UNKNOWN_ALLOW, UNKNOWN_DENY,
        POSITION_PASS, POSITION_REJECT, JOIN_CANCELLED, FINALIZE_CANCELLED, ADD_FAILED,
        ADD_UNCONFIRMED, ADDED_INSIDE, ADDED_OUTSIDE
    }

    static Result placement(Boolean original,boolean accepted) {
        if(original==null)return accepted?Result.UNKNOWN_ALLOW:Result.UNKNOWN_DENY;
        if(accepted)return original?Result.DEFAULT_ALLOW:Result.EVENT_ALLOW;
        return original?Result.EVENT_DENY:Result.ORIGINAL_DENY;
    }

    static Result addition(Boolean added,boolean inside,boolean joinCancelled,boolean spawnCancelled) {
        if(Boolean.TRUE.equals(added))return inside?Result.ADDED_INSIDE:Result.ADDED_OUTSIDE;
        if(joinCancelled)return Result.JOIN_CANCELLED;
        if(spawnCancelled)return Result.FINALIZE_CANCELLED;
        return added==null?Result.ADD_UNCONFIRMED:Result.ADD_FAILED;
    }

    /** Mob admission must match the same object in this tick, even after its position changes. */
    static final class PendingByIdentity<E,V> {
        private final IdentityHashMap<E,V> entries=new IdentityHashMap<>();
        void put(E entity,V value){entries.put(entity,value);}
        V get(E entity){return entries.get(entity);}
        V take(E entity){return entries.remove(entity);}
        void finishTick(java.util.function.BiConsumer<E,V> unconfirmed){
            entries.forEach(unconfirmed);
            entries.clear();
        }
    }

    /** Forge passes these four objects unchanged. Ignore nested or unrelated checks. */
    static final class PlacementCall {
        private final Object type,world,pos,random;
        private Boolean original;
        PlacementCall(Object type,Object world,Object pos,Object random) {
            this.type=type;this.world=world;this.pos=pos;this.random=random;
        }
        Boolean original(){return original;}
        void capture(Object type,Object world,Object pos,Object random,boolean decision) {
            if(original==null && type==this.type && world==this.world && pos==this.pos && random==this.random)
                original=decision;
        }
    }

    static final class Cage {
        final Pos pos;
        final String implementation;
        final Map<String,EnumMap<Result,Integer>> outcomes=new LinkedHashMap<>();
        int ticks,activeTicks,attempts,resets,switches,placements;
        String first,current,lastAttempt,lastPlacement;
        long lastTick=Long.MIN_VALUE;
        boolean active,customRules;
        Pos lastCandidate;
        int blockLight=-1,skyLight=-1;
        Boolean lastOriginal,lastDecision;
        UUID lastSpawn;

        Cage(Pos pos,String implementation) {
            this.pos=pos;
            this.implementation=implementation;
        }

        void activation(long tick,boolean answer) {
            // Apotheosis may call the inherited proximity check before its own redstone check.
            if(lastTick!=tick)ticks++;
            else if(active)activeTicks--;
            lastTick=tick;
            active=answer;
            if(active)activeTicks++;
        }

        void observe(String id,boolean custom) {
            if(first==null)first=id;
            if(current!=null && !current.equals(id))switches++;
            current=id;
            customRules=custom;
        }

        void attempt() {
            attempts++;
            lastAttempt=current;
            count(current==null?"unknown":current,Result.ATTEMPT);
        }

        void check(String type,Boolean original,boolean accepted,Pos candidate,int block,int sky) {
            placements++;
            lastCandidate=candidate;
            lastPlacement=type;
            lastOriginal=original;
            lastDecision=accepted;
            blockLight=block;
            skyLight=sky;
            count(type,placement(original,accepted));
        }

        void count(String type,Result result) {
            if(outcomes.size()>=MAX_TYPES && !outcomes.containsKey(type))type="other";
            outcomes.computeIfAbsent(type,k->new EnumMap<>(Result.class)).merge(result,1,Integer::sum);
        }

        JsonObject json() {
            var row=point(pos);
            row.addProperty("implementation",implementation);
            row.addProperty("observedTicks",ticks);
            row.addProperty("activeTicks",activeTicks);
            row.addProperty("activeAtLastCheck",active);
            row.addProperty("firstObserved",first);
            row.addProperty("lastObserved",current);
            row.addProperty("lastCustomRules",current==null?null:Boolean.valueOf(customRules));
            row.addProperty("switches",switches);
            row.addProperty("delayResets",resets);
            row.addProperty("attempts",attempts);
            row.addProperty("lastAttemptType",lastAttempt);
            row.addProperty("placementChecks",placements);
            if(lastCandidate!=null) {
                var evidence=point(lastCandidate);
                evidence.addProperty("entity",lastPlacement);
                evidence.addProperty("defaultAllowed",lastOriginal);
                evidence.addProperty("allowed",lastDecision);
                evidence.addProperty("blockLight",blockLight);
                evidence.addProperty("skyLight",skyLight);
                row.add("lastPlacement",evidence);
            }
            var types=new JsonObject();
            outcomes.forEach((id,counts)->{
                var values=new JsonObject();
                counts.forEach((key,n)->values.addProperty(key.name(),n));
                types.add(id,values);
            });
            row.add("byEntity",types);
            row.addProperty("typesTruncated",outcomes.containsKey("other"));
            if(lastSpawn!=null)row.addProperty("lastAddedInside",lastSpawn.toString());
            return row;
        }
    }

    private final Map<Pos,Cage> cages=new LinkedHashMap<>();
    private final BlockBounds bounds;
    final UUID instance;
    final long start;
    private Long end;
    private String reason;
    private boolean truncated;

    CageTrace(UUID instance,BlockBounds bounds,long start) {
        this.instance=Objects.requireNonNull(instance);
        this.bounds=Objects.requireNonNull(bounds);
        this.start=start;
    }

    boolean matches(UUID selection) { return selection==null || instance.equals(selection); }
    boolean inside(Pos p) { return bounds.contains(p.x(),p.y(),p.z()); }
    boolean running() { return end==null; }
    int size() { return cages.size(); }
    int attempts() { return cages.values().stream().mapToInt(c->c.attempts).sum(); }

    Cage source(Pos pos,String implementation) {
        if(!running() || !inside(pos))return null;
        var cage=cages.get(pos);
        if(cage!=null)return cage;
        if(cages.size()>=MAX_CAGES){truncated=true;return null;}
        cage=new Cage(pos,implementation);
        cages.put(pos,cage);
        return cage;
    }

    void stop(long now,String why) {
        if(running()){end=now;reason=why;}
    }

    private static JsonObject point(Pos pos) {
        var json=new JsonObject();
        json.addProperty("x",pos.x());
        json.addProperty("y",pos.y());
        json.addProperty("z",pos.z());
        return json;
    }

    JsonObject snapshot(long now) {
        var json=new JsonObject();
        json.addProperty("instance",instance.toString());
        json.addProperty("startTick",start);
        json.addProperty("throughTick",end==null?now:end);
        json.addProperty("active",running());
        json.addProperty("stopReason",reason);
        json.addProperty("truncated",truncated);
        var rows=new JsonArray();
        cages.values().forEach(c->rows.add(c.json()));
        json.add("cages",rows);
        return json;
    }
}
