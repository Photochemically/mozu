package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** Static families prevent a data pack from making tools, valuables or containers eligible. */
record DepotRules(int seconds,int capacity) {
    static final DepotRules OFF=new DepotRules(0,0);
    static final String HUB="基地分拣";
    static final String MC="minecraft:", CREATE="create:", IE="immersiveengineering:", SG="silentgear:";
    boolean enabled(){return seconds>0;}
    static DepotRules read(JsonElement data){
        var list=entries(data,"depot");
        require(list.size()==1,"One depot policy required");
        var row=list.get(0).getAsJsonObject();
        fields(row,"seconds","capacity");
        return new DepotRules(integer(row,"seconds",30),integer(row,"capacity",64));
    }

    enum Lane {
        FARM("farm","牧场","牧场"), KITCHEN("kitchen","厨房","厨房"),
        SHOP("shop","工坊","工坊"), WOOL("wool","彩毛","工坊"),
        TRIP("trip","行装","远征补给"), WET("wet","水下照明","远征补给");
        final String key,label,address;
        Lane(String key,String label,String address){this.key=key;this.label=label;this.address=address;}
        boolean accepts(String name){return HUB.equals(name)||address.equals(name);}
        List<Good> stock(Catalog.Load config){
            var goods=new ArrayList<Good>();
            switch(this){
                case FARM -> {
                    // Home seed + two full seed orders + four chicken pairs.
                    add(goods,40,"wheat_seeds");
                    add(goods,10,"melon_seeds","pumpkin_seeds","beetroot_seeds");
                    add(goods,32,"wheat");
                    add(goods,16,"carrot","beetroot","dandelion");
                    add(goods,40,"potato");
                    add(goods,8,"pumpkin","melon_slice","hay_block","bone_meal",
                        IE+"seed",IE+"fertilizer",SG+"flax_seeds");
                }
                case KITCHEN -> {
                    add(goods,8,"apple","egg","sugar","pumpkin_pie","bread","cocoa_beans","honeycomb",
                        "honey_bottle",CREATE+"wheat_flour",CREATE+"dough",CREATE+"bar_of_chocolate",
                        CREATE+"sweet_roll",CREATE+"chocolate_glazed_berries",CREATE+"honeyed_apple");
                    add(goods,20,"sweet_berries");
                    add(goods,36,"baked_potato");
                    add(goods,48,"dried_kelp");
                    add(goods,64,"cookie");
                }
                case SHOP -> {
                    add(goods,16,"string","leather","rabbit_hide","feather","paper","brick",IE+"hemp_fiber",
                        IE+"hemp_fabric",IE+"ersatz_leather",SG+"leather_scrap",SG+"sinew",SG+"dried_sinew",
                        SG+"sinew_fiber",SG+"flax_fiber",SG+"flax_string",SG+"flax_flowers",CREATE+"cardboard");
                }
                case WOOL -> {
                    for(var colour:List.of("white","orange","magenta","light_blue","yellow","lime","pink","gray",
                            "light_gray","cyan","purple","blue","brown","green","red","black"))
                        add(goods,5,colour+"_wool");
                }
                case TRIP, WET -> {
                    // Keep a full long trip for every supported destination, even at higher server settings.
                    int lights=32;
                    for(var mode:FieldKits.Mode.values()){
                        var target=config.departure().enabled()?config.departure().target(mode,true):null;
                        if(target!=null)lights=Math.max(lights,target.lights());
                        if(this==WET)continue;
                        if(config.rations())add(goods,target==null?4:target.meals(),FieldRation.valueOf(mode.name()).item);
                        if(config.finds())add(goods,target==null?4:target.powders(),FieldFind.valueOf(mode.name()).item);
                    }
                    var lamps=this==WET?DepartureLights.WET:DepartureLights.DRY;
                    for(String id:new TreeSet<>(lamps))add(goods,lights,id);
                }
            }
            require(!goods.isEmpty() && goods.size()<=18,"Outside Create filter");
            return List.copyOf(goods);
        }
    }
    record Good(String id,int keep){}
    private static void add(List<Good> goods,int keep,String... ids){
        for(String id:ids)goods.add(new Good(id.contains(":")?id:MC+id,keep));
    }
}
