package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Single-use permission. An unrelated chest cannot satisfy the pending physical click. */
final class RefillRequests {
    record Request(Mode mode,boolean extended,long expires,ResupplyIntent intent){}
    record Click(String dimension,long position,int tick){}
    private final Map<UUID,Request> armed=new HashMap<>();
    private final Map<UUID,Click> clicks=new HashMap<>();
    void arm(UUID owner,Mode mode,boolean extended,long now,int seconds){
        arm(owner,mode,extended,now,seconds,null);
    }
    void arm(UUID owner,Mode mode,boolean extended,long now,int seconds,ResupplyIntent intent){
        if(intent!=null && (!owner.equals(intent.owner()) || mode!=intent.mode() || extended!=intent.extended()))
            throw new IllegalArgumentException("Mismatched request");
        if(seconds<1 || seconds>120)throw new IllegalArgumentException();
        clicks.remove(owner);
        armed.put(owner,new Request(mode,extended,now+seconds*1000L,intent));
    }
    boolean pending(UUID owner,long now){
        var request=armed.get(owner);
        if(request==null)return false;
        if(now<request.expires)return true;
        clear(owner);
        return false;
    }
    void click(UUID owner,long now,Click click){
        clicks.remove(owner);
        if(click!=null && pending(owner,now))clicks.put(owner,click);
    }
    Click opened(UUID owner,long now,String dimension,int tick){
        var click=clicks.remove(owner);
        return pending(owner,now) && click!=null && click.tick==tick && click.dimension.equals(dimension)?click:null;
    }
    Request claim(UUID owner,long now){
        return pending(owner,now)?armed.remove(owner):null;
    }
    void clear(UUID owner){armed.remove(owner);clicks.remove(owner);}
    void reset(){armed.clear();clicks.clear();}
}
