package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.CrewPlan.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Static route choices only. Neither unavailable destinations nor a player's discoveries shape the public buttons. */
record CrewRules(boolean directions,boolean tools,boolean supplies) {
    static final CrewRules OFF=new CrewRules(false,false,false);
    static CrewRules read(JsonElement data){
        var rows=entries(data,"coordination");
        require(rows.size()==1,"Expected one crew policy");
        var row=rows.get(0).getAsJsonObject();
        fields(row,"directions","tools","supplies");
        return new CrewRules(flag(row,"directions"),flag(row,"tools"),flag(row,"supplies"));
    }
    private static boolean flag(JsonObject row,String name){
        var val=row.get(name);
        require(val!=null && val.isJsonPrimitive() && val.getAsJsonPrimitive().isBoolean(),"Invalid crew switch");
        return val.getAsBoolean();
    }
    boolean enabled(){return directions || tools || supplies;}
    record Options(Set<Wish> wishes,Set<Job> jobs){
        Options {wishes=Set.copyOf(wishes);jobs=Set.copyOf(jobs);}
    }
    Options options(Mode mode,boolean traces,boolean animals,boolean powder){
        var wishes=EnumSet.noneOf(Wish.class);
        var jobs=EnumSet.noneOf(Job.class);
        boolean dig=mode==Mode.DIVE || mode==Mode.RUIN;
        if(directions){
            wishes.add(Wish.SURVEY);
            if(traces){
                wishes.add(Wish.SITES);
                if(dig)wishes.add(Wish.PATTERNS);
                if(mode!=Mode.PATH)wishes.add(Wish.RELICS);
            }
            if(animals)wishes.add(Wish.WATCH);
        }
        if(tools){
            jobs.add(Job.GLASS);
            if(dig)jobs.add(Job.BRUSH);
            if(animals)jobs.add(Job.BOOK);
            if(mode==Mode.PATH)jobs.add(Job.COMPASS);
        }
        if(supplies){
            jobs.add(Job.LIGHTS);
            jobs.add(Job.MEALS);
            if(powder)jobs.add(Job.POWDERS);
        }
        return new Options(wishes,jobs);
    }
}
