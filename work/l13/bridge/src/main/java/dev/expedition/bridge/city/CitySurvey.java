package dev.expedition.bridge.city;

import dev.expedition.bridge.content.wda.CityFootprint;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import static dev.expedition.bridge.city.CityPlan.*;

/** Command-time evidence only. No generation listeners, spawn hooks or world-persistent cache. */
public final class CitySurvey {
    private CitySurvey() {}
    public record Row(int chunkX,int chunkZ,Status status,Zone zone,Integer floor,Column column) {}
    public record Report(int schema,String dimension,int x,int y,int z,Row focus,CityRoom.Result room,
                         Priority priority,List<Row> neighbours,boolean gameplayChanged,boolean runtimeAcceptancePassed) {}
    interface Source {
        Sample sample(int x,int z);
        CityRoom.View view();
    }
    static Row row(int x,int z,int y,Sample sample) {
        var c=sample.column();
        if(c!=null&&(c.chunkX()!=x||c.chunkZ()!=z))return row(x,z,y,Sample.miss(Status.INCOMPATIBLE));
        return new Row(x,z,sample.status(),sample.zone(y),c==null||c.building()==null?null:c.floor(y),c);
    }
    static Report evaluate(String dimension,int x,int y,int z,boolean bounds,boolean nearby,Source source) {
        int cx=x>>4,cz=z>>4;
        var here=row(cx,cz,y,!accepts(dimension)?Sample.miss(Status.EXCLUDED):
                !bounds?Sample.miss(Status.OUT_OF_BOUNDS):source.sample(cx,cz));
        CityRoom.Result room=CityRoom.Result.NONE;
        if(here.zone.urban())room=CityRoom.scan(x,z,source.view());
        var neighbours=new ArrayList<Row>();
        if(nearby&&here.status==Status.OK) {
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
                if(dx==0&&dz==0)continue;
                neighbours.add(row(cx+dx,cz+dz,y,source.sample(cx+dx,cz+dz)));
            }
        }
        return new Report(1,dimension,x,y,z,here,room,priority(here.zone,room),List.copyOf(neighbours),false,false);
    }
    public static Report inspect(ServerLevel level,BlockPos feet,boolean nearby) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("Off-thread city survey");
        return evaluate(level.dimension().location().toString(),feet.getX(),feet.getY(),feet.getZ(),
                !level.isOutsideBuildHeight(feet)&&level.getWorldBorder().isWithinBounds(feet),nearby,new Source(){
            public Sample sample(int x,int z){return CityFootprint.survey(level,x,z);}
            public CityRoom.View view(){return new CityBlocks(level,feet.immutable());}
        });
    }
}
