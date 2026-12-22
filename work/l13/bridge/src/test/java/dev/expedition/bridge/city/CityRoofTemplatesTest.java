package dev.expedition.bridge.city;

import com.google.gson.*;
import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Shape-only audit. Neither a palette character nor an intact template proves
 * a block will be walkable after the live generator adds damage and decor. */
class CityRoofTemplatesTest {
    static final String DIR="data/lostcities/lostcities/";
    static JsonObject read(JarFile jar,String path) throws Exception {
        try(var in=jar.getInputStream(jar.getJarEntry(path))){
            return JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    static int[][] surface(JarFile jar,String part) throws Exception {
        var raw=read(jar,DIR+"parts/"+part+".json");
        var slices=raw.getAsJsonArray("slices");
        int[][] top=new int[16][16];
        for(int y=0;y<slices.size();y++){
            var rows=slices.get(y).getAsJsonArray();
            assertEquals(16,rows.size());
            for(int z=0;z<16;z++){
                var row=rows.get(z).getAsString();assertEquals(16,row.length());
                for(int x=0;x<16;x++)if(row.charAt(x)!=' ')top[x][z]=y+1;
            }
        }
        return top;
    }
    @Test void pinnedUpperStoreysAndRoofsHavePotentialLanes() throws Exception {
        var path=System.getenv("MOZU_LOSTCITIES_JAR");
        assumeTrue(path!=null&&!path.isBlank());
        record Pair(String floor,String roof){}
        try(var jar=new JarFile(path)){
            var pairs=new HashSet<Pair>();var parts=new TreeMap<String,int[][]>();
            for(var f:jar.stream().filter(e->e.getName().startsWith(DIR+"buildings/")&&e.getName().endsWith(".json")).toList()){
                var obj=read(jar,f.getName());
                if(!obj.has("parts"))continue;
                var floors=new ArrayList<String>();var roofs=new ArrayList<String>();
                for(var item:obj.getAsJsonArray("parts")){
                    var data=item.getAsJsonObject();
                    if(!data.has("top"))continue;
                    (data.get("top").getAsBoolean()?roofs:floors).add(data.get("part").getAsString());
                }
                for(var floor:floors)for(var roof:roofs)pairs.add(new Pair(floor,roof));
            }
            assertEquals(230,pairs.size());
            var section=new RoofBook.Section(new Footprint("test",0,0,1,1),0,0,71,8,-1);
            int hits=0;
            var covered=new TreeSet<String>();
            for(var pair:pairs){
                for(var name:List.of(pair.floor(),pair.roof()))if(!parts.containsKey(name))parts.put(name,surface(jar,name));
                var lower=parts.get(pair.floor());var upper=parts.get(pair.roof());
                var site=RoofSite.find(section,0,(x,z)->section.roof()+(upper[x][z]>0?upper[x][z]:
                        lower[x][z]>0?lower[x][z]-6:-99),s->true);
                RoofSite.Test allow=(x,y,z)->true;
                var survey=RoofSite.survey(section,0,(x,z)->section.roof()+(upper[x][z]>0?upper[x][z]:
                        lower[x][z]>0?lower[x][z]-6:-99),allow,allow,allow);
                assertEquals(site.orElse(null),survey.site());
                if(site.isPresent()){hits++;covered.add(pair.roof());}
            }
            System.out.println("Potential lanes "+hits+"/"+pairs.size()+" combinations, "+covered.size()+" roof parts");
            assertEquals(21,covered.size());assertEquals(pairs.size(),hits);
        }
    }
}
