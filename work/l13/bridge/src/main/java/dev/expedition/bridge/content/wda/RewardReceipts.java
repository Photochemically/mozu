package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Only measured inventory gains count. A rolled stack, its ground entity and a
 * later pickup are three observations of one line, not three awards. */
final class RewardReceipts {
    static final int MAX=4096;
    enum Action { STORE, FULL, DROP, PICKUP, REVIEW, REFUSED }
    record Ref(int sample,int slot){}
    record Event(Ref ref,Action action,int amount,long tick,UUID actor,UUID entity,CompoundTag identity){}
    record Ground(Ref ref,CompoundTag identity){}
    private final SideRewards source;
    private final List<Event> events=new ArrayList<>();
    private final Map<Ref,Integer> delivered=new HashMap<>();
    private final Map<UUID,Ground> drops=new HashMap<>();
    private final Set<Ref> direct=new HashSet<>(),onGround=new HashSet<>(),frozen=new HashSet<>();
    private final Map<UUID,Integer> players=new LinkedHashMap<>();
    RewardReceipts(SideRewards source){this.source=source;}
    boolean empty(){return events.isEmpty();}
    int actor(UUID id){return players.getOrDefault(id,0);}
    Ground ground(UUID id){
        var g=drops.get(id);
        return g==null || frozen.contains(g.ref) || remaining(g.ref)==0?null:g;
    }
    private static void check(boolean ok){if(!ok)throw new IllegalArgumentException("Inconsistent delivery observation");}
    SideRewards.Line line(Ref ref){
        var s=source.sample(ref.sample);
        check(ref.slot>=0 && ref.slot<s.items().size());
        return s.items().get(ref.slot);
    }
    int remaining(Ref ref){return line(ref).count()-delivered.getOrDefault(ref,0);}
    static boolean protectedRoot(String kind){
        return kind.equals("starter") || kind.equals("guide") || kind.equals("award");
    }
    static int delta(int before,int after,int sent,int left){
        if(sent<=0 || left<0 || left>sent || before<0 || after<before || after-before!=sent-left)return -1;
        return after-before;
    }
    // Fixed in-world windows. Initial progression, guides and achievements do not
    // crowd out optional supplies. Unpriced observations remain explicit in the export.
    int size(){return events.size();}
    int actorAt(UUID id,int through){
        check(through>=0 && through<=size());
        for(var e:events.subList(0,through))if(id.equals(e.actor))return actor(id);
        return 0;
    }
    long earned(UUID player,long window,int through){
        check(through>=0 && through<=size());
        long total=0;
        for(var e:events.subList(0,through))if(player.equals(e.actor) && e.tick/SharedRewardLimit.TICKS==window && e.amount>0
                && !protectedRoot(SideRewards.kind(source.sample(e.ref.sample).root())))
            total+=Math.multiplyExact((long)e.amount,line(e.ref).unit36());
        return total;
    }
    void add(Event e){
        var ref=e.ref;var s=source.sample(ref.sample);
        var kind=SideRewards.kind(s.root());
        int room=remaining(ref);
        check(events.size()<MAX && room>0 && !frozen.contains(ref) && e.tick>=0);
        boolean personal=protectedRoot(kind);
        check(personal && s.stage()==SideRewards.Stage.GENERATED
                || kind.equals("gift") && s.stage()==SideRewards.Stage.GENERATED
                || kind.equals("brush") && s.stage()==SideRewards.Stage.SPAWNED);
        boolean held=onGround.contains(ref);
        boolean arriving=e.action==Action.STORE || e.action==Action.PICKUP;
        check(arriving?e.amount>0 && e.amount<=room:e.amount==0);
        check((arriving || e.action==Action.FULL)==(e.actor!=null));
        check((e.action==Action.DROP)==(e.entity!=null) && (e.entity!=null)==(e.identity!=null));
        switch(e.action){
            case STORE,FULL -> check(personal && !held && !direct.contains(ref));
            case DROP -> check(!held && !drops.containsKey(e.entity) && e.identity.sizeInBytes()<=8192
                    && e.identity.getString("id").equals(line(ref).item()) && e.identity.getInt("Count")==1);
            case PICKUP -> check(held);
            case REFUSED -> check(!held);
            case REVIEW -> { }
        }
        if(e.actor!=null)players.computeIfAbsent(e.actor,k->players.size()+1);
        if(arriving)delivered.merge(ref,e.amount,Integer::sum);
        switch(e.action){
            case STORE,FULL -> direct.add(ref);
            case DROP -> {onGround.add(ref);drops.put(e.entity,new Ground(ref,e.identity));}
            case REVIEW,REFUSED -> frozen.add(ref);
            default -> { }
        }
        events.add(e);
    }
    ListTag save(){
        var out=new ListTag();
        for(var e:events){
            var n=new CompoundTag();n.putInt("Sample",e.ref.sample);n.putInt("Slot",e.ref.slot);
            n.putString("Action",e.action.name());n.putLong("Time",e.tick);n.putInt("Amount",e.amount);
            if(e.actor!=null)n.putUUID("Actor",e.actor);
            if(e.entity!=null){n.putUUID("Drop",e.entity);n.put("Stack",e.identity.copy());}
            out.add(n);
        }
        return out;
    }
    void restore(ListTag list){
        check(events.isEmpty() && !list.isEmpty() && list.size()<=MAX);
        for(var raw:list){
            var n=(CompoundTag)raw;
            add(new Event(new Ref(n.getInt("Sample"),n.getInt("Slot")),Action.valueOf(n.getString("Action")),
                    n.getInt("Amount"),n.getLong("Time"),n.hasUUID("Actor")?n.getUUID("Actor"):null,
                    n.hasUUID("Drop")?n.getUUID("Drop"):null,n.contains("Stack")?n.getCompound("Stack").copy():null));
        }
        check(save().equals(list));
    }
    JsonArray report(){
        var out=new JsonArray();
        for(var e:events){
            var n=new JsonObject();n.addProperty("sample",e.ref.sample);n.addProperty("slot",e.ref.slot);
            n.addProperty("action",e.action.name());n.addProperty("amount",e.amount);
            n.addProperty("window",e.tick/SharedRewardLimit.TICKS);
            if(e.actor!=null)n.addProperty("actor",actor(e.actor));
            out.add(n);
        }
        return out;
    }
}
