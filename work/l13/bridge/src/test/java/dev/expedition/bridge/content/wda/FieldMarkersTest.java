package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;

class FieldMarkersTest {
    @Test void lockedOriginalsHaveBothStationHalvesAndExactMemorials()throws Exception{
        String ie=System.getenv("MOZU_IE_JAR"),bic=System.getenv("MOZU_BIC_JAR");
        org.junit.jupiter.api.Assumptions.assumeTrue(ie!=null&&bic!=null);
        int houses=0,stations=0,stock=0,parts=0;
        Set<String> stones=new HashSet<>();
        try(var village=new JarFile(ie);var graves=new JarFile(bic)){
            for(var t:FieldTemplates.ALL.values()){
                var jar=t.house()?village:graves;
                var path="data/"+t.resource().replace(':','/');
                CompoundTag n;
                try(var input=jar.getInputStream(jar.getJarEntry(path))){n=NbtIo.readCompressed(input);}
                var origin=new FieldTrace.Point(-17,72,234);
                var plot=new FieldTrace.Plot(t.id(),origin);
                var marks=FieldMarkers.read(n,plot);
                for(var m:marks)assertTrue(plot.bounds().contains(m.at().x(),m.at().y(),m.at().z()));
                assertTrue(FieldMarkers.count(marks,FieldMarkers.Role.SHELL)>0,t.id());
                parts+=marks.size();
                if(t.house()){
                    houses++;
                    stations+=FieldMarkers.count(marks,FieldMarkers.Role.STATION);
                    var flags=marks.stream().filter(m->m.role()==FieldMarkers.Role.STATION)
                            .map(FieldMarkers.Mark::slave).toList();
                    if(flags.size()==2)assertEquals(Set.of("true","false"),new HashSet<>(flags));
                }else{
                    stock+=FieldMarkers.count(marks,FieldMarkers.Role.STOCK);
                    marks.stream().filter(m->m.role()==FieldMarkers.Role.MEMORIAL).forEach(m->assertTrue(stones.add(m.block())));
                }
                var palette=n.getList("palette",Tag.TAG_COMPOUND);
                for(int i=0;i<palette.size();i++){
                    var row=palette.getCompound(i);
                    if(row.getString("Name").startsWith("born_in_chaos_v1:tombstone_")||row.getString("Name").equals(
                            t.house()?FieldMarkers.station(t.id().substring(t.id().indexOf('_')+1)):"none"))
                        row.putString("Name","minecraft:air");
                }
                assertThrows(IllegalArgumentException.class,()->FieldMarkers.read(n,plot),t.id());
            }
        }
        assertEquals(25,houses);assertEquals(35,stations);assertEquals(19,stones.size());assertEquals(38,stock);
        System.out.println("Verified field landmarks "+parts);
    }
}
