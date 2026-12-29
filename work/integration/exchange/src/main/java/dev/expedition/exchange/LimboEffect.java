package dev.expedition.exchange;

import net.minecraft.network.chat.Component;
import static dev.expedition.exchange.LimboRole.*;

/** Viewer-only stage signals. No answer, player identity or stored reward is sent in the marker. */
public enum LimboEffect {
    MOTH_OUT(MOTH,15), HART_OUT(HART,15), GUEST_OUT(GUEST,15),
    KNOCK_OUT(KNOCK,15), MIRROR_OUT(MIRROR,15),
    PARRY(STRIKE,10), CUT(STRIKE,10), BLOCK(STRIKE,10), EVADE(STRIKE,10),
    STAMP(STRIKE,10), HIT(STRIKE,10), COVER(REFLECTION,10),
    CLOSE(READER,20), OMEN(SIGNS,20), CRYSTAL(RELIC,15), TIDE(SIGNS,40,true),
    HUSH(PILLAR,40,true), CINDER(PILLAR,40,true), SHORE(PILLAR,40,true),
    RIM(PILLAR,40,true), LANDMARK(PILLAR,40,true), PORTENT(PILLAR,40,true),
    CANOPY(PILLAR,40,true), CARILLON(PILLAR,40,true), LEAVES(PILLAR,40,true),
    SIGNAL(PILLAR,40,true), THREAD(PILLAR,40,true), FOLIO(RELIC,25);

    private static final LimboEffect[] ALL=values();
    final LimboRole source;
    public final int ticks;
    private final String marker;
    public final boolean looping;
    LimboEffect(LimboRole source,int ticks){this(source,ticks,false);}
    LimboEffect(LimboRole source,int ticks,boolean looping){
        this.looping=looping;
        this.source=source;this.ticks=ticks;marker="expedition_exchange:effect/"+name();
    }
    public LimboRole source(){return source;}
    int key(int cue){return (LimboRole.COUNT+ordinal())*4+(cue&3);}
    static LimboEffect fromRow(int row){return ALL[row-LimboRole.COUNT];}
    Component projection(int cue){
        return LimboImages.icon(source.glyph,cue).copy().withStyle(s->s.withInsertion(marker));
    }
    public static LimboEffect identify(Component text){
        String marker=text.getStyle().getInsertion();
        if(marker!=null)for(var effect:ALL)if(effect.marker.equals(marker))
            return LimboRole.matches(text,effect.source.glyph)?effect:null;
        return null;
    }
    static LimboEffect exit(LimboRole role){
        return switch(role){
            case MOTH -> MOTH_OUT;
            case HART -> HART_OUT;
            case GUEST -> GUEST_OUT;
            case KNOCK -> KNOCK_OUT;
            case MIRROR -> MIRROR_OUT;
            default -> null;
        };
    }
    static LimboEffect impact(LimboDuel.Response result,boolean perfect,boolean protectedByAlly){
        return switch(result){
            case PARRY -> perfect?CUT:PARRY;
            case BLOCK -> BLOCK;
            case DODGE -> EVADE;
            case SEAL -> STAMP;
            case HIT -> protectedByAlly?COVER:HIT;
            default -> null;
        };
    }
    static int closing(LimboEncounter.Result result,boolean reverse){
        return switch(result){
            case WON -> reverse?1:0;
            case ASSISTED -> 2;
            case LOST -> 3;
            default -> -1;
        };
    }
    static int water(LimboDrift.Eye eye,int x,int z){
        if(!eye.contains(x,z))return -1;
        return switch(eye.phase()){
            case FORMING -> eye.warns()?1:0;
            case OPEN -> 2;
            case SILT -> 3;
            case QUIET -> -1;
        };
    }
}
