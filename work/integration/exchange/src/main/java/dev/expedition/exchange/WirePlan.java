package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FactoryPlan.*;

/** Known conversion shapes only. The live adapter checks every cell before returning a rule. */
final class WirePlan {
    private WirePlan(){}
    static final List<String> METALS=List.of("copper","aluminum","electrum","steel","lead");
    static final String BASIC=IE+"component_electronic", FABRIC=IE+"hemp_fabric", CUTTER=IE+"wirecutter";
    static final String ROD="#forge:rods/wooden", RED="#forge:dusts/redstone", SLAB="#forge:treated_wood_slab";
    static final String LV=IE+"wirecoil_copper", MV=IE+"wirecoil_electrum", HV=IE+"wirecoil_steel";
    static final String SIGNAL=IE+"wirecoil_redstone", HAND="手剪";
    static final List<String> ASSEMBLIES=List.of(IE+"coil_lv",IE+"coil_mv",IE+"coil_hv",
        LV+"_ins",MV+"_ins",LV,MV,HV,SIGNAL,FABRIC,BASIC);
    static String wire(String metal){return IE+"wire_"+metal;}
    static String metal(String item){
        if(!item.startsWith(IE+"wire_"))return null;
        var key=item.substring((IE+"wire_").length());
        return METALS.contains(key)?key:null;
    }
    static String stripped(String id){
        return id.equals(LV+"_ins")?LV:id.equals(MV+"_ins")?MV:null;
    }
    static String asTag(String key){
        if(key.equals(FABRIC))return "forge:fabric_hemp";
        String m=metal(key);
        return m==null?null:"forge:wires/"+m;
    }
    enum Kind { BENCH, TURN, CRAFTER, CUT }
    record Grid(String recipe,Kind kind,String product,int count,List<String> cells){
        Rule rule(){
            var inputs=new LinkedHashMap<String,Integer>();
            for(String key:cells)if(!key.isEmpty() && !key.equals(CUTTER))inputs.merge(key,1,Integer::sum);
            return new Rule(count,inputs.entrySet().stream().map(e->new Input(e.getKey(),e.getValue())).toList(),
                List.of(new Method(kind==Kind.CUT?HAND:kind==Kind.CRAFTER?"动力合成器":"工作台")));
        }
    }
    static Grid assembly(String id){
        if(!ASSEMBLIES.contains(id) || id.equals(BASIC))return null;
        String path=IE+"crafting/"+id.substring(IE.length());
        if(id.equals(FABRIC)){
            String f="#forge:fiber_hemp";
            return new Grid(path,Kind.BENCH,id,1,List.of(f,f,f,f,ROD,f,f,f,f));
        }
        if(id.startsWith(IE+"coil_")){
            String w=id.endsWith("lv")?LV:id.endsWith("mv")?MV:HV;
            return new Grid(path,Kind.BENCH,id,1,List.of(w,w,w,w,"#forge:ingots/iron",w,w,w,w));
        }
        String bare=stripped(id);
        if(bare!=null)return new Grid(path,Kind.BENCH,id,4,
            List.of(FABRIC,bare,FABRIC,bare,FABRIC,bare,FABRIC,bare,FABRIC));
        String w=id.equals(LV)?WIRE:id.equals(MV)?wire("electrum"):id.equals(HV)?wire("steel"):wire("aluminum");
        String a=id.equals(HV)?wire("aluminum"):id.equals(SIGNAL)?RED:w;
        return new Grid(path,w.equals(a)?Kind.BENCH:Kind.TURN,id,4,List.of("",w,"",a,ROD,a,"",w,""));
    }
    static Grid mechanical(){
        return new Grid("expedition:mechanical_electronic",Kind.CRAFTER,BASIC,1,List.of("",TUBE,wire("electrum"),SLAB));
    }
    static Grid cut(String id){
        String metal=metal(id);
        if(metal!=null)return new Grid(IE+"crafting/wire_"+metal,Kind.CUT,id,1,List.of(plate(metal),CUTTER));
        String bare=stripped(id);
        return bare==null?null:new Grid(IE+"crafting/strip_"+(bare.equals(LV)?"lv":"mv"),Kind.CUT,bare,1,List.of(id,CUTTER));
    }
}
