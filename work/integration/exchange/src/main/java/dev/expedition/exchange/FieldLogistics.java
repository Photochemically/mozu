package dev.expedition.exchange;

import com.google.gson.JsonElement;
import static dev.expedition.exchange.Catalog.*;

/** Optional, bounded even with a server-side data pack override. */
record FieldLogistics(int members,int range,int minutes) {
    static final FieldLogistics OFF=new FieldLogistics(0,0,0);
    boolean enabled(){return members>0;}
    static FieldLogistics read(JsonElement data){
        var rows=entries(data,"logistics");
        require(rows.size()==1,"Only one team policy");
        var r=rows.get(0).getAsJsonObject();
        fields(r,"members","range","minutes");
        int size=integer(r,"members",4);
        require(size>=2,"Need at least two members");
        return new FieldLogistics(size,integer(r,"range",16),integer(r,"minutes",5));
    }
}
