package dev.expedition.exchange;

import java.util.function.BooleanSupplier;
import static dev.expedition.exchange.LimboEncounter.*;

/** A per-seat opt-in. No debit at sign-up. A free note always takes precedence. */
final class LimboInk {
    enum Use { NONE, FREE, BOUGHT, VISIBLE, UNAVAILABLE }
    final String ticket=java.util.UUID.randomUUID().toString();
    private boolean queued;
    private int purchased,seen;
    boolean queued(){return queued;}
    int page(){return purchased;}
    boolean request(String token,Cue cue,boolean enable){
        if(!ticket.equals(token) || purchased!=0 || cue!=null && cue.round()>=5)return false;
        queued=enable;
        return true;
    }
    Use resolve(Cue cue,boolean annotated,BooleanSupplier pay){
        if(cue==null || !cue.echo())return Use.NONE;
        if(purchased==cue.round())return Use.VISIBLE;
        boolean first=cue.round()>=5 && cue.round()<=ROUNDS && !cue.holding() && cue.remaining()==TELL && cue.round()>seen;
        if(first)seen=cue.round();
        if(annotated){
            if(first && cue.round()==ROUNDS)queued=false;
            return Use.FREE;
        }
        if(!first || !queued)return Use.NONE;
        queued=false;
        if(!pay.getAsBoolean())return Use.UNAVAILABLE;
        purchased=cue.round();
        return Use.BOUGHT;
    }
}
