package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;
import static dev.expedition.exchange.WorldChapter.Mark;

/** Only the first completed corridor per 64-block district is remembered. No personal records. */
final class RegionPaths extends SavedData {
    static final String FILE="expedition_regional_passages";
    enum Kind {
        SEA(Mark.SEA), ASH(Mark.ASH);
        final Mark mark;
        Kind(Mark mark){this.mark=mark;}
    }
    record Area(Kind kind,int x,int z){
        static Area of(Kind kind,BlockPos p){return new Area(kind,p.getX()>>6,p.getZ()>>6);}
    }
    record Route(Kind kind,BlockPos start,int direction){
        Route{start=start.immutable();}
        Area area(){return Area.of(kind,start);}
        BlockPos at(int step,int side){
            int x=direction==0?1:direction==2?-1:0;
            int z=direction==1?1:direction==3?-1:0;
            return start.offset(step*x-side*z,kind==Kind.SEA?step/2:0,step*z+side*x);
        }
        BlockPos point(int i){return at(i*4,0);}
        boolean valid(){
            if(direction<0 || direction>3 || Math.abs((long)start.getX())>=30000000 ||
                    Math.abs((long)start.getZ())>=30000000 || start.getY()<-2040 || start.getY()>2038)return false;
            for(int i=0;i<=8;i+=8)for(int j=-1;j<=1;j+=2){
                var p=at(i,j);
                if((p.getX()>>4)!=(start.getX()>>4) || (p.getZ()>>4)!=(start.getZ()>>4))return false;
            }
            return true;
        }
    }
    private final Map<Area,Route> routes=new LinkedHashMap<>();
    private CompoundTag unknown;
    boolean valid(){return unknown==null;}
    Route known(Area area){return routes.get(area);}
    boolean settle(Route route){
        if(!valid() || !route.valid() || routes.putIfAbsent(route.area(),route)!=null)return false;
        setDirty();return true;
    }
    static RegionPaths read(CompoundTag tag){
        var out=new RegionPaths();
        if(!out.parse(tag)){out.routes.clear();out.unknown=tag.copy();}
        return out;
    }
    private boolean parse(CompoundTag tag){
        if(tag.size()!=2 || !tag.contains("schema",Tag.TAG_INT) || tag.getInt("schema")!=1 ||
                !(tag.get("paths") instanceof ListTag list) || !list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND)return false;
        for(int i=0;i<list.size();i++){
            var entry=list.getCompound(i);
            if(entry.size()!=3 || !entry.contains("kind",Tag.TAG_STRING) || !entry.contains("start",Tag.TAG_LONG)
                    || !entry.contains("direction",Tag.TAG_INT))return false;
            Kind kind=switch(entry.getString("kind")){case "sea" -> Kind.SEA;case "ash" -> Kind.ASH;default -> null;};
            if(kind==null)return false;
            var route=new Route(kind,BlockPos.of(entry.getLong("start")),entry.getInt("direction"));
            if(!route.valid() || routes.putIfAbsent(route.area(),route)!=null)return false;
        }
        return true;
    }
    @Override public CompoundTag save(CompoundTag tag){
        if(unknown!=null)return unknown.copy();
        var list=new ListTag();
        for(var r:routes.values()){
            var entry=new CompoundTag();
            entry.putString("kind",r.kind==Kind.SEA?"sea":"ash");
            entry.putLong("start",r.start.asLong());
            entry.putInt("direction",r.direction);
            list.add(entry);
        }
        tag.putInt("schema",1);tag.put("paths",list);
        return tag;
    }
}
