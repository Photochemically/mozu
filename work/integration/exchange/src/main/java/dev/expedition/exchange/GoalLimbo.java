package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** A pre-departure view of personal notes. Does not query Limbo, nearby threats, tides or the player's position. */
record GoalLimbo(List<LimboSurvey.Kind> found,boolean valid,Claims.Status book,int tide,int echoes,int ruins,int rare) {
    static final int OFF=-2, BAD=-1;
    GoalLimbo { found=List.copyOf(found); }
    static GoalLimbo read(CompoundTag root,boolean hazards,boolean shore,boolean archive){
        int flags=LimboSurvey.read(root);
        int pairs=shore?LimboShore.read(root):OFF;
        int sites=archive?LimboArchive.read(root):OFF;
        var kinds=Arrays.stream(LimboSurvey.Kind.values()).filter(k->k.found(flags)).toList();
        var book=flags<0?Claims.Status.INVALID:Claims.status(root,LimboSurvey.BOOK,id->LimboSurvey.complete(flags));
        if(book==Claims.Status.CLAIMED && (!LimboSurvey.complete(flags) ||
            !"gear".equals(root.getCompound(Claims.KEY).getString(LimboSurvey.BOOK.id()))))book=Claims.Status.INVALID;
        return new GoalLimbo(kinds,flags>=0,book,hazards?LimboTide.read(root):OFF,pairs<0?pairs:Integer.bitCount(pairs),
            sites<0?sites:Integer.bitCount(sites&LimboArchive.REGULAR),
            sites<0?sites:Integer.bitCount(sites&LimboArchive.RARE));
    }
    int missing(){return valid?LimboSurvey.Kind.values().length-found.size():BAD;}
    List<LimboTide.Kind> earned(){
        return Arrays.stream(LimboTide.Kind.values()).filter(k->k.earned(tide)).toList();
    }
    int missingTides(){return tide<0?tide:LimboTide.Kind.values().length-earned().size();}
}
