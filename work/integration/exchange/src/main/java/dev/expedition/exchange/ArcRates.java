package dev.expedition.exchange;

/** Upper bounds for specific tradable materials. Match both recipe and actual ingredient, never a broad tag. */
record ArcRates(String input,String ingot,int batch,double amount) {
    static final String IE="immersiveengineering:";
    static final String PREFIX=IE+"recycling/";

    static ArcRates lookup(String recipe) {
        if(!recipe.startsWith(PREFIX))return null;
        String name=recipe.substring(PREFIX.length());
        // The master order takes one copper block. Never recover more copper than its bill.
        if(name.equals("copper_backtank"))return new ArcRates("create:"+name,"minecraft:copper_ingot",1,9d);
        // The press makes two of these forms per ingot. One hand-cut wire costs a whole
        // sheet and must not set the recovery rate for both machine-cut wires.
        var stock=switch(name){
            case "wire_aluminum","stick_aluminum" -> IE+"ingot_aluminum";
            case "wire_lead" -> IE+"ingot_lead";
            case "wire_electrum" -> IE+"ingot_electrum";
            case "wire_steel","stick_steel" -> IE+"ingot_steel";
            case "wire_copper" -> "minecraft:copper_ingot";
            case "stick_iron","iron_rod" -> "minecraft:iron_ingot";
            default -> null;
        };
        if(stock!=null)return new ArcRates((name.equals("iron_rod")?"silentgear:":IE)+name,stock,1,0.5d);
        boolean slab=name.startsWith("slab_");
        String base=name.replaceFirst("^(slab_|stairs_)","");
        boolean steel=base.startsWith("steel_");
        if(!base.matches("(steel|alu)_scaffolding_(standard|grate_top|wooden_top)")
                && !name.equals("steel_slope") && !name.equals("alu_slope"))return null;
        // Full-block allowance also applies to stairs and slopes. Two slabs make one block.
        return new ArcRates(IE+name,IE+"ingot_"+(steel?"steel":"aluminum"),slab?2:1,(steel?2:1)/9d);
    }

    boolean accepts(String recipe,String item,String metal,int count,int outputs,double original) {
        return count==1 && outputs==1 && item.equals(input)
                && recipe.equals(PREFIX+input.substring(input.indexOf(':')+1))
                && ingot.equals(metal) && Double.isFinite(original) && original>0
                && original*batch>amount();
    }
}
