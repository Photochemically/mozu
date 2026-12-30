package dev.expedition.exchange;

import java.util.*;
import java.util.function.BiPredicate;
import static dev.expedition.exchange.FieldKits.Mode;

/** Server-thread only. No player objects, item snapshots, positions or cross-session identifiers on disk. */
final class SupplyTeams {
    record Group(String code,Mode mode,boolean extended,long until,List<UUID> members){
        Group {members=List.copyOf(members);}
        UUID leader(){return members.get(0);}
        Group with(List<UUID> list){return new Group(code,mode,extended,until,list);}
    }
    private final Map<String,Group> groups=new HashMap<>();
    private final Map<UUID,String> index=new HashMap<>();

    void clear(){groups.clear();index.clear();}
    private void close(Group g){
        groups.remove(g.code);
        g.members.forEach(index::remove);
    }
    private void expire(long now){
        for(var group:List.copyOf(groups.values()))if(now>=group.until)close(group);
    }
    Group current(UUID player,long now){
        expire(now);
        return groups.get(index.get(player));
    }
    Group create(UUID player,Mode mode,boolean extended,long now,FieldLogistics policy){
        if(!policy.enabled() || current(player,now)!=null)return null;
        String code;
        do{code=UUID.randomUUID().toString().replace("-","").substring(0,12);}
        while(groups.containsKey(code));
        var group=new Group(code,mode,extended,now+policy.minutes()*60_000L,List.of(player));
        groups.put(code,group);
        index.put(player,code);
        return group;
    }
    boolean leave(UUID player){
        var g=groups.get(index.get(player));
        if(g==null)return false;
        if(g.leader().equals(player))close(g);
        else{
            index.remove(player);
            groups.put(g.code,g.with(g.members.stream().filter(id->!id.equals(player)).toList()));
        }
        return true;
    }
    // A reference to a group never grants access: resolve its current membership on each command.
    Group preview(UUID player,String code,long now,FieldLogistics policy,BiPredicate<UUID,UUID> nearby){
        if(!policy.enabled() || current(player,now)!=null)return null;
        var g=groups.get(code);
        if(g==null || g.members.size()>=policy.members() || !nearby.test(g.leader(),player))return null;
        return g;
    }
    Group join(UUID player,String code,long now,FieldLogistics policy,BiPredicate<UUID,UUID> nearby){
        var g=preview(player,code,now,policy,nearby);
        if(g==null)return null;
        var list=new ArrayList<>(g.members);
        list.add(player);
        var joined=g.with(list);
        groups.put(code,joined);
        index.put(player,code);
        return joined;
    }
    Group refresh(UUID player,long now,BiPredicate<UUID,UUID> nearby){
        var g=current(player,now);
        if(g==null)return null;
        if(!nearby.test(g.leader(),g.leader())){
            close(g);
            return null;
        }
        for(UUID id:g.members)if(!id.equals(g.leader()) && !nearby.test(g.leader(),id))leave(id);
        return groups.get(index.get(player));
    }
}
