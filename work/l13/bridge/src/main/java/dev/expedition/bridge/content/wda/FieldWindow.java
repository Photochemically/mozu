package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.IslandCursor.Chunk;
import java.util.*;

/**
 * The island writer releases its tickets before structure placement. During INDEX a remote
 * pocket can be completely cold again. Hold a small group through the actual read/write,
 * never classify an unloaded column as void, and never wait with an unbounded ticket set.
 */
final class FieldWindow implements AutoCloseable {
    static final int LIMIT=6; // largest whole memorial is 18 x 12, at most 3 x 2 chunks
    static final int MAX_WAITS=200;
    private final TerrainChunkWindow.Access source;
    private final List<Chunk> held=new ArrayList<>();
    private int renewed,consecutive,waits,requests,cold;

    FieldWindow(TerrainChunkWindow.Access source){this.source=source;}
    int waits(){return waits;}
    int requests(){return requests;}
    int cold(){return cold;}

    static List<Chunk> tiles(BlockBounds b){
        var result=new ArrayList<Chunk>();
        for(int z=b.minZ()>>4;z<=b.maxZ()>>4;z++)
            for(int x=b.minX()>>4;x<=b.maxX()>>4;x++)result.add(new Chunk(x,z));
        return List.copyOf(result);
    }

    boolean ready(List<Chunk> group,int tick){
        if(group.isEmpty()||group.size()>LIMIT)throw new IllegalArgumentException("Invalid field window");
        if(held.isEmpty()){
            renewed=tick;
            for(var chunk:group){
                if(!source.loaded(chunk))cold++;
                held.add(chunk);
                source.request(chunk);
                requests++;
            }
        }else{
            if(!held.equals(group))throw new IllegalStateException("Field window changed during inspection");
            if(tick-renewed>=TerrainChunkWindow.TICKET_TIMEOUT/4){
                for(var chunk:held)source.request(chunk);
                renewed=tick;
            }
        }
        for(var chunk:held)if(!source.loaded(chunk)){
            waits++;
            if(++consecutive>MAX_WAITS)throw new IllegalStateException("Field chunk not ready: "+chunk);
            return false;
        }
        consecutive=0;
        return true;
    }

    // The final partial tile uses world coordinates. Never round a negative edge toward zero.
    static void scan(BlockBounds b,Chunk tile,Column sample){
        int x0=tile.x()<<4,z0=tile.z()<<4;
        for(int z=Math.max(z0,b.minZ());z<=Math.min(z0+15,b.maxZ());z++)
            for(int x=Math.max(x0,b.minX());x<=Math.min(x0+15,b.maxX());x++)sample.accept(x,z);
    }
    interface Column { void accept(int x,int z); }

    @Override public void close(){
        consecutive=0;
        while(!held.isEmpty())source.release(held.remove(held.size()-1));
    }
}
