package dev.expedition.exchange;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Only these four short-lived slots exist per viewer. A new show can discard all of them immediately. */
final class LimboLights<T> {
    enum Slot { FIRST, SECOND, REPLY, WATER }
    private record Key(UUID id,Slot slot){}
    private static final class Light<T> {
        final T actor;
        final int key;
        int left;
        Light(T actor,int key,int left){this.actor=actor;this.key=key;this.left=left;}
    }
    private final Map<Key,Light<T>> live=new HashMap<>();
    private final Consumer<T> dismiss;
    LimboLights(Consumer<T> dismiss){this.dismiss=dismiss;}
    void light(UUID id,Slot slot,T actor,LimboEffect effect,int cue){
        var next=new Light<>(actor,effect.key(cue),effect==LimboEffect.TIDE?10:effect.ticks+5);
        var old=live.put(new Key(id,slot),next);
        if(old!=null)dismiss.accept(old.actor);
    }
    /** The tide is leased for two samples. It cannot survive a missed refresh for more than one sample. */
    T renew(UUID id,int cue){
        var light=live.get(new Key(id,Slot.WATER));
        if(light==null || light.key!=LimboEffect.TIDE.key(cue))return null;
        light.left=10;
        return light.actor;
    }
    void drop(UUID id,Slot slot){
        var old=live.remove(new Key(id,slot));
        if(old!=null)dismiss.accept(old.actor);
    }
    void hide(UUID id){
        if(live.isEmpty())return;
        for(var slot:Slot.values())drop(id,slot);
    }
    void clear(){
        for(var light:live.values())dismiss.accept(light.actor);
        live.clear();
    }
    void sample(){
        if(live.isEmpty())return;
        live.values().removeIf(light->{
            light.left-=5;
            if(light.left>0)return false;
            dismiss.accept(light.actor);
            return true;
        });
    }
}
