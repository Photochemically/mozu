package dev.expedition.exchange;

import com.google.gson.JsonElement;
import static dev.expedition.exchange.Catalog.*;

record StationRules(int radius,int baskets) {
    static final StationRules OFF=new StationRules(0,0);
    boolean enabled(){return radius>0;}
    static StationRules read(JsonElement data){
        var rows=entries(data,"stations");
        require(rows.size()==1,"One station policy required");
        var row=rows.get(0).getAsJsonObject();
        fields(row,"radius","baskets");
        return new StationRules(integer(row,"radius",8),integer(row,"baskets",2));
    }
}
