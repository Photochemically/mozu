package dev.expedition.bridge.client;

import dev.expedition.bridge.portal.RiftFaceSync;
import java.util.*;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Hold the current world plus one upcoming view. The server may send the latter
 * before the client has unloaded its old world. World clocks can jump at login. */
final class RiftViews<T> {
    private record Snapshot<T>(long tick,Map<BlockPos,T> entries){}
    private final LinkedHashMap<ResourceLocation,Snapshot<T>> views=new LinkedHashMap<>();
    private long ticks;
    // The client can keep ticking while a server checkpoint holds the player in
    // the doorway. Only bridge the exact block entity already drawn up close.
    // Never use the last door at matching coordinates in another world.
    private record Close<T>(ResourceLocation dim,BlockPos pos,java.lang.ref.WeakReference<Object> entity,
                            T entry,long until){}
    private Close<T> close;
    private Close<T> retired;
    void remember(ResourceLocation dim,BlockPos pos,Object entity,T entry){
        var current=views.get(dim);
        if(current==null||current.entries().get(pos)!=entry||entry==null)return;
        if(close!=null&&close.entity().get()==entity&&close.entry()==entry)return;
        close=new Close<>(dim,pos.immutable(),new java.lang.ref.WeakReference<>(entity),entry,
                current.tick()+10*RiftFaceSync.PERIOD);
    }
    T crossing(ResourceLocation dim,BlockPos pos,Object entity){
        return close!=null&&close.entity().get()==entity&&close.dim().equals(dim)&&close.pos().equals(pos)
                ?close.entry():null;
    }
    boolean departed(Object entity){
        return entity!=null&&retired!=null&&retired.entity().get()==entity;
    }
    boolean stale(Object entity){
        return departed(entity)||entity!=null&&close!=null&&close.entity().get()==entity;
    }
    void tick(){
        ticks++;
        if(close!=null&&ticks>close.until())close=null;
        if(retired!=null&&ticks>retired.until())retired=null;
        views.values().removeIf(s->ticks-s.tick()>4*RiftFaceSync.PERIOD);
    }
    void remove(ResourceLocation dim){
        views.remove(dim);
        if(close!=null&&close.dim().equals(dim)){
            // Drop artwork immediately. A queued final draw of the departing
            // entity must not invoke DD's warp shader in the new camera.
            retired=new Close<>(dim,close.pos(),close.entity(),null,ticks+3);
            close=null;
        }
    }
    void clear(){views.clear();close=null;retired=null;}
    T get(ResourceLocation dim,BlockPos pos){
        var snapshot=views.get(dim);
        return snapshot==null?null:snapshot.entries().get(pos);
    }
    private void withdraw(ResourceLocation dim){
        if(close!=null&&close.dim().equals(dim))close=null;
    }
    void accept(RiftFaceSync.View view,BiFunction<RiftFaceSync.Face,T,T> update){
        var old=views.remove(view.dimension());
        if(view.faces().isEmpty()){withdraw(view.dimension());return;}
        Map<BlockPos,T> next=new HashMap<>();
        for(var face:view.faces())
            next.put(face.pos(),update.apply(face,old==null?null:old.entries().get(face.pos())));
        if(close!=null&&close.dim().equals(view.dimension())){
            if(next.get(close.pos())!=close.entry())close=null;
            else close=new Close<>(close.dim(),close.pos(),close.entity(),close.entry(),ticks+10*RiftFaceSync.PERIOD);
        }
        if(views.size()>=2){
            var oldest=views.keySet().iterator().next();
            views.remove(oldest);
            withdraw(oldest);
        }
        views.put(view.dimension(),new Snapshot<>(ticks,next));
    }
}
