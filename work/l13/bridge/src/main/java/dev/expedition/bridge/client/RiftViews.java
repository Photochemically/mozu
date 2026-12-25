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
    void tick(){
        ticks++;
        views.values().removeIf(s->ticks-s.tick()>4*RiftFaceSync.PERIOD);
    }
    void remove(ResourceLocation dim){views.remove(dim);}
    void clear(){views.clear();}
    T get(ResourceLocation dim,BlockPos pos){
        var snapshot=views.get(dim);
        return snapshot==null?null:snapshot.entries().get(pos);
    }
    void accept(RiftFaceSync.View view,BiFunction<RiftFaceSync.Face,T,T> update){
        var old=views.remove(view.dimension());
        if(view.faces().isEmpty())return;
        Map<BlockPos,T> next=new HashMap<>();
        for(var face:view.faces())
            next.put(face.pos(),update.apply(face,old==null?null:old.entries().get(face.pos())));
        if(views.size()>=2)views.remove(views.keySet().iterator().next());
        views.put(view.dimension(),new Snapshot<>(ticks,next));
    }
}
