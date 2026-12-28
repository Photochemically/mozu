package dev.expedition.exchange;

import java.util.List;

import static dev.expedition.exchange.WorkshopPrices.IE;

/** Only convert like-for-like primary metals. Ancillary ingredients have no guessed exchange rate. */
record GearBill(String metal,String recipe,boolean plates) {
    private static final String CREATE="create:";
    static GearBill forItem(String id){
        if(id.startsWith(IE)){
            String name=id.substring(IE.length());
            String recipe=IE+"crafting/"+name;
            if(name.equals("hammer") || name.equals("wirecutter"))return new GearBill("iron",recipe,false);
            if(name.matches("armor_(steel|faraday)_(helmet|chestplate|leggings|boots)"))
                return new GearBill(name.startsWith("armor_steel")?"steel":"aluminum",recipe,true);
        }
        if(List.of(CREATE+"copper_backtank",CREATE+"copper_diving_boots",CREATE+"copper_diving_helmet").contains(id))
            return new GearBill("copper",CREATE+"crafting/appliances/"+id.substring(CREATE.length()),false);
        return null;
    }
    String ingot(){
        return plates?IE+"ingot_"+metal:"minecraft:"+metal+"_ingot";
    }
    String primary(){return plates?IE+"plate_"+metal:ingot();}
    int units(String id) { return units(metal,id); }
    static int units(String metal,String id) {
        String main=metal.equals("iron")||metal.equals("copper")?"minecraft:"+metal+"_ingot":IE+"ingot_"+metal;
        if(id.equals(main))return 9;
        return switch(metal){
            case "iron" -> id.equals("minecraft:iron_nugget")?1:0;
            case "copper" -> id.equals(IE+"nugget_copper") || id.equals("create:copper_nugget")?1:0;
            default -> id.equals(IE+"nugget_"+metal)?1:0;
        };
    }
    String form(){return metal.equals("iron")?"rod":"wire";}
    String product(){return metal.equals("iron")?IE+"stick_iron":IE+"wire_"+metal;}
    record Cost(int energy,int ticks) {
        Cost {
            if(energy<0 || ticks<=0)throw new IllegalArgumentException("Invalid process cost");
        }
        String total(int count) {
            if(count<=0)throw new IllegalArgumentException("Empty batch");
            return ((long)energy*count)+" FE / "+((long)ticks*count)+" 配方刻";
        }
    }

    // Quote an alternate shop bill only when it is unique and uses a known unit of the same metal.
    static Catalog.Order tankOrder(Catalog catalog,String id) {
        if(!id.equals(CREATE+"copper_backtank"))return null;
        Catalog.Order found=null;
        for(var order:catalog.orders())if(order.result().item().equals(id)){
            if(found!=null || order.result().count()!=1 || !order.input().item().equals("minecraft:copper_block"))return null;
            found=order;
        }
        return found;
    }

    static String fraction(int returned,int used) {
        if(returned<0 || used<=0)throw new IllegalArgumentException("Missing metal balance");
        // Never round a partial return up to 100%.
        return ((long)returned*100/used)+"%";
    }
}
