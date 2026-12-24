package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.domain.FieldTemplates;
import java.util.*;
import java.util.function.Function;

/** Each shuffled list retains order, duplicate weights, empty entries and unrecognised pieces. */
public final class VillageHousing {
    private VillageHousing(){}
    public static boolean pool(String key){
        return FieldTemplates.THEMES.stream().anyMatch(t->("minecraft:village/"+t+"/houses").equals(key));
    }
    static boolean vanillaHouse(String template){
        if(!template.startsWith("minecraft:village/"))return false;
        for(String t:FieldTemplates.THEMES)if(template.startsWith("minecraft:village/"+t+"/houses/"))return true;
        return false;
    }
    static String career(String template){
        if(!template.startsWith("immersiveengineering:village/houses/"))return "";
        var path=template.substring(template.indexOf(':')+1);
        return CareerPiece.matches("immersiveengineering",path)?path.substring("village/houses/".length()):"";
    }
    public record Draw<T>(List<T> pieces,Map<String,Integer> offered,int vanilla,int original){
        int count(){return offered.values().stream().mapToInt(Integer::intValue).sum();}
    }
    public static <T> Draw<T> select(String pool,List<T> original,Function<T,String> key,boolean route){
        if(!pool(pool))return new Draw<>(original,Map.of(),0,original.size());
        var offered=new TreeMap<String,Integer>();
        int nativeCount=0;
        List<T> copy=null;
        for(int i=0;i<original.size();i++){
            var element=original.get(i);
            String template=key.apply(element);
            String job=career(template);
            if(!job.isEmpty()){
                offered.merge(job,1,Integer::sum);
                if(route){
                    if(copy==null)copy=new ArrayList<>(original.subList(0,i));
                    continue;
                }
            }
            if(vanillaHouse(template))nativeCount++;
            if(copy!=null)copy.add(element);
        }
        return new Draw<>(copy==null?original:copy,Map.copyOf(offered),nativeCount,original.size());
    }
}
