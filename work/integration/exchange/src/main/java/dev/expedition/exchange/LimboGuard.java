package dev.expedition.exchange;

import java.util.StringJoiner;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Weaves.Effect;
import static dev.expedition.exchange.LimboShore.Pair;

/** Permanent field notes. Only the actual matching pair is counted, including for the both-sides preview. */
record LimboGuard(int echoes,int tide,int folio) {
    static final LimboGuard NONE=new LimboGuard(0,0,0);
    static LimboGuard read(CompoundTag tag){
        return new LimboGuard(LimboShore.read(tag),LimboTide.read(tag),LimboSurvey.read(tag));
    }
    static boolean relevant(Effect e){return e==Effect.DEBRIS || e==Effect.ARCANE || e==Effect.DROWN;}
    boolean earned(Effect e){
        return switch(e){
            case DEBRIS -> Pair.BELL.found(echoes) && LimboTide.Kind.KNOCK.earned(tide);
            case ARCANE -> Pair.SHADOW.found(echoes) && LimboTide.Kind.MIRROR.earned(tide);
            case DROWN -> Pair.RETURN.found(echoes) && LimboSurvey.Kind.GUEST.found(folio);
            default -> false;
        };
    }
    int protection(ArmorSets.Result outfit,Effect effect){
        if(!earned(effect))return 0;
        for(var f:outfit.counts().keySet()){
            if(outfit.count(f)<2)continue;
            if(effect==Effect.DEBRIS && f.tech)return 12;
            if(effect==Effect.ARCANE && !f.tech)return 8;
            if(effect==Effect.DROWN && f.diving())return 12;
        }
        return 0;
    }
    int strongest(int parts,ArmorSets.Result outfit,Effect effect){
        return Math.max(parts,protection(outfit,effect));
    }
    String summary(ArmorSets.Result outfit){
        var text=new StringJoiner(" · ");
        for(var e:new Effect[]{Effect.DEBRIS,Effect.ARCANE,Effect.DROWN}){
            int value=protection(outfit,e);
            if(value>0)text.add(e.label+" −"+value+"%");
        }
        return text.length()==0?"无":text.toString();
    }
}
