package dev.expedition.exchange;

import static dev.expedition.exchange.WorkshopPrices.IE;

/** Fixed forms to look up, never a price table or a new item registry. */
record RoutePlan(String metal,Form form) {
    enum Form { INGOT, NUGGET, SHEET, PLATE }
    static RoutePlan of(String id){
        for(String metal:java.util.List.of("iron","copper","aluminum","steel","electrum")){
            boolean vanilla=metal.equals("iron") || metal.equals("copper");
            if(id.equals(vanilla?"minecraft:"+metal+"_ingot":IE+"ingot_"+metal))return new RoutePlan(metal,Form.INGOT);
            if(id.equals(IE+"plate_"+metal))return new RoutePlan(metal,Form.PLATE);
            if(vanilla && id.equals("create:"+metal+"_sheet"))return new RoutePlan(metal,Form.SHEET);
            if(id.equals(metal.equals("iron")?"minecraft:iron_nugget":IE+"nugget_"+metal)
                    || metal.equals("copper") && id.equals("create:copper_nugget"))return new RoutePlan(metal,Form.NUGGET);
        }
        return null;
    }
    boolean rods(){return metal.equals("iron") || metal.equals("steel") || metal.equals("aluminum");}
    boolean wire(){return !metal.equals("iron");}
    String plate(){return IE+"plate_"+metal;}
    String sheet(){return metal.equals("iron") || metal.equals("copper")?"create:"+metal+"_sheet":plate();}
    String wires(){return IE+"wire_"+metal;}
    String sticks(){return IE+"stick_"+metal;}
    record Run(int batches,int product,int left,long fe,long ticks){
        String amounts(){return " ×"+product+(left>0?"，余 "+left+" 件":"");}
        String electric(){return " · "+fe+" FE / "+ticks+" 配方刻";}
    }
    static Run run(int count,int unit,int output,int fe,int ticks){
        if(count<1 || count>64 || unit<1 || unit>64 || output<1 || output>64 || fe<0 || ticks<0)
            throw new IllegalArgumentException("Invalid production batch");
        int n=count/unit;
        return new Run(n,n*output,count%unit,(long)fe*n,(long)ticks*n);
    }
}
