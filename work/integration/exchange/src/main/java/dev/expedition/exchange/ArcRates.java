package dev.expedition.exchange;

/** Upper bounds for specific tradable materials. Match both recipe and actual ingredient, never a broad tag. */
record ArcRates(String input,String ingot,int batch,int nuggets) {
    static final String IE="immersiveengineering:";
    static final String PREFIX=IE+"recycling/";

    static ArcRates lookup(String recipe) {
        if(!recipe.startsWith(PREFIX))return null;
        String name=recipe.substring(PREFIX.length());
        // The master order takes one copper block. Never recover more copper than its bill.
        if(name.equals("copper_backtank"))return new ArcRates("create:"+name,"minecraft:copper_ingot",1,81);
        boolean slab=name.startsWith("slab_");
        String base=name.replaceFirst("^(slab_|stairs_)","");
        boolean steel=base.startsWith("steel_");
        if(!base.matches("(steel|alu)_scaffolding_(standard|grate_top|wooden_top)")
                && !name.equals("steel_slope") && !name.equals("alu_slope"))return null;
        // Full-block allowance also applies to stairs and slopes. Two slabs make one block.
        return new ArcRates(IE+name,IE+"ingot_"+(steel?"steel":"aluminum"),slab?2:1,steel?2:1);
    }

    boolean accepts(String recipe,String item,String metal,int count,int outputs,double original) {
        return count==1 && outputs==1 && item.equals(input)
                && recipe.equals(PREFIX+input.substring(input.indexOf(':')+1))
                && ingot.equals(metal) && Double.isFinite(original) && original>0
                && original*batch>amount();
    }
    double amount(){return nuggets/9d;}
}
