package dev.expedition.exchange.client;

import com.google.gson.Gson;
import dev.expedition.exchange.LimboRole;
import dev.expedition.exchange.LimboEffect;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

/** Offline turntable data. Same geometry and animation as the client, rounded only for display. */
public final class LimboGallery {
    private static double[] part(LimboShapes.Part p){
        double[] a={p.color(),p.x(),p.y(),p.z(),p.ax(),p.ay(),p.az(),p.bx(),p.by(),p.bz(),p.cx(),p.cy(),p.cz()};
        for(int i=1;i<a.length;i++)a[i]=Math.round(a[i]*100)/100.0;
        return a;
    }
    public static void main(String[] args) throws IOException {
        var gallery=new LinkedHashMap<String,Object>();
        for(var role:LimboRole.values()){
            for(int cue=0;cue<4;cue++){
                if(LimboShapes.variant(role,cue)!=cue)continue;
                var frames=new java.util.ArrayList<Object>();
                for(int i=0;i<LimboShapes.STEPS;i++)
                    frames.add(LimboShapes.model(role,cue,i).stream().map(LimboGallery::part).toList());
                gallery.put(role.name()+cue,frames);
                if(LimboMotion.arrival(role)>0){
                    var enter=new java.util.ArrayList<Object>();
                    for(int i=0;i<32;i++)
                        enter.add(LimboMotion.enter(role,cue,i).stream().map(LimboGallery::part).toList());
                    gallery.put("IN_"+role.name()+cue,enter);
                }
            }
        }
        for(var fx:LimboEffect.values())for(int cue=0;cue<4;cue++){
            var seq=new java.util.ArrayList<Object>();
            for(int tick=0;tick<fx.ticks;tick++)
                seq.add(LimboMotion.effect(fx,cue,tick).stream().map(LimboGallery::part).toList());
            gallery.put("FX_"+fx.name()+cue,seq);
        }
        Files.writeString(Path.of(args[0]),new Gson().toJson(gallery));
    }
}
