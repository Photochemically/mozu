package dev.expedition.bridge.content.wda;

import java.util.*;
import static dev.expedition.bridge.content.wda.BuildingDiscovery.*;

/** A cursor for a single physical verification. Never keep levels, inventories or entities between ticks. */
final class BuildingPass {
    static final int MAX_CHUNKS=1024, SLICE=8;
    static final class More extends RuntimeException {
        More(){super(null,null,false,false);}
    }
    private String group;
    private List<Long> area;
    private int cursor,objects;
    int cursor(){return cursor;}
    int length(){return area==null?0:area.size();}
    @FunctionalInterface interface Probe { int inspect(long coord) throws ReflectiveOperationException; }

    void scan(String key,List<Long> coords,Probe probe) throws ReflectiveOperationException {
        if(area==null){
            if(coords.isEmpty() || coords.size()>MAX_CHUNKS || new HashSet<>(coords).size()!=coords.size())
                throw new Reject(Reason.LIMIT,"无效或过大的覆盖区");
            group=key;area=List.copyOf(coords);
        }else if(!group.equals(key) || !area.equals(coords))throw new Reject(Reason.CHANGED,"分段期间建筑范围发生变化");
        int end=Math.min(cursor+SLICE,area.size());
        while(cursor<end){
            int count=probe.inspect(area.get(cursor));
            if(count<0 || count>8192-objects)throw new Reject(Reason.LIMIT,"分批扫描超出整栋检查上限");
            objects+=count;cursor++;
        }
        if(cursor<area.size())throw new More();
    }
}
