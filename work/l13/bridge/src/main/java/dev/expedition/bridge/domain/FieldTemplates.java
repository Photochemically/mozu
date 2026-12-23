package dev.expedition.bridge.domain;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only metadata and SHA-256s are shipped. Original templates remain in the installed mods. */
public final class FieldTemplates {
    private FieldTemplates(){}
    public static final List<String> THEMES=List.of("desert","plains","savanna","snowy","taiga");
    public static final Set<String> ANIMALS=Set.of("grave_mike_and_rory","grave_nino_4416","grave_the_gentleman_frog");
    public record Site(String id,String path,int width,int height,int depth,int buried,String hash,int tier,int credits){
        public boolean house(){return tier==0;}
        public String resource(){return (house()?"immersiveengineering":"born_in_chaos_v1")+":structures/"+path+".nbt";}
        public GrassSurvey.Footprint footprint(){return new GrassSurvey.Footprint(id,width,depth,tier,credits);}
    }
    private static Map<String,Site> read(){
        var all=new TreeMap<String,Site>();
        try(var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                FieldTemplates.class.getResourceAsStream("/field-v1.tsv")),StandardCharsets.UTF_8))){
            for(String row;(row=reader.readLine())!=null;){
                String[] v=row.split("\t",-1);
                if(v.length!=9)throw new IOException("Field metadata");
                var s=new Site(v[0],v[1],Integer.parseInt(v[2]),Integer.parseInt(v[3]),Integer.parseInt(v[4]),
                        Integer.parseInt(v[5]),v[6],Integer.parseInt(v[7]),Integer.parseInt(v[8]));
                if(all.putIfAbsent(s.id(),s)!=null||!s.hash().matches("[0-9a-f]{64}")||s.buried()<0
                        ||s.height()<=s.buried()||s.height()>15||s.width()>18||s.depth()>13)throw new IOException("Invalid field "+s.id());
                if(!s.house() && (s.footprint().cost()>GrassSurvey.allowance(s.tier())||!s.id().startsWith("grave")))
                    throw new IOException("Invalid memorial");
            }
            for(String theme:THEMES)for(String job:FieldEdition.JOBS){
                var s=all.get(theme+"_"+job);
                if(s==null || !s.house() || s.width()>10 || s.depth()>10)throw new IOException("Missing IE house");
            }
            if(all.size()!=44||all.values().stream().filter(Site::house).count()!=25)throw new IOException("Field count");
        }catch(IOException failure){throw new UncheckedIOException(failure);}
        return Collections.unmodifiableMap(all);
    }
    public static final Map<String,Site> ALL=read();
    public static List<GrassSurvey.Footprint> graves(int tier) {
        return graves(tier,false);
    }
    // Only intact, hash-locked memorial fauna. This does not allow residents, trades or ambient spawns.
    public static final Set<String> COMPANIONS=Set.of("grave_mike_and_rory","grave_the_gentleman_frog");
    public static List<GrassSurvey.Footprint> graves(int tier,boolean funded) {
        return ALL.values().stream().filter(s->!s.house() && tier>=s.tier() && (tier==1||!ANIMALS.contains(s.id())
                || funded && tier>=3 && COMPANIONS.contains(s.id())))
                .map(Site::footprint).toList();
    }
    public static Site house(String job,long seed) {
        if(!FieldEdition.JOBS.contains(job))throw new IllegalArgumentException("Missing IE job");
        return ALL.get(THEMES.get(new Random(seed^0x484f555345L).nextInt(THEMES.size()))+"_"+job);
    }
    public static boolean grave(String dimension,String namespace,String path){
        return SourceDimensions.OVERWORLD.equals(dimension)&&"born_in_chaos_v1".equals(namespace)
                && ALL.containsKey(path)&&!ALL.get(path).house();
    }
}
