package dev.expedition.exchange;

/** One boss, one challenged player, one answer. No counters are carried into another encounter. */
final class CounterBeat {
    static final int BRIGHT=18, CLOSE=48, BEAM_LIMIT=64, SKULL_TIME=80, ECHO_TIME=90;
    static final int BRACE=12, FOCUS=14;
    enum Answer { OPEN, STEEL, SPELL, STRIKE, PARRY }
    record Paths(boolean steel,boolean spell){
        static final Paths BASIC=new Paths(false,false);
        Paths retain(Paths worn){return new Paths(steel && worn.steel,spell && worn.spell);}
        boolean holds(Answer a){
            return switch(a){case STEEL -> steel; case SPELL -> spell; default -> true;};
        }
    }
    final boolean sea;
    private Paths paths;
    private Answer answer=Answer.OPEN;
    private int age,brace,focus,answered,charges;
    private long swing=Long.MIN_VALUE,beam=Long.MIN_VALUE;
    private boolean echo,detached;
    private final int[] skulls={-1,-1};
    private final long[] struck={Long.MIN_VALUE,Long.MIN_VALUE};

    CounterBeat(boolean sea,Paths paths){this.sea=sea;this.paths=paths;}
    Answer answer(){return answer;}
    Paths paths(){return paths;}
    int age(){return age;}
    int charges(){return charges;}
    boolean calling(){return !detached && answer==Answer.OPEN && age<CLOSE;}
    boolean bright(){return calling() && age>=BRIGHT;}
    boolean guard(){return !detached && answer!=Answer.OPEN && (sea?age<BEAM_LIMIT:age-answered<SKULL_TIME);}
    boolean echo(){return echo && age-answered<ECHO_TIME;}
    boolean live(){return calling() || guard() || echo();}
    // Retargeting ends the defensive side for good. A previously earned attack still has its own timer.
    void detach(){detached=true;charges=0;}
    void retain(Paths now){
        paths=paths.retain(now);
        if(!paths.holds(answer)){detach();echo=false;}
    }
    private void commit(Answer a){
        answer=a;answered=age;
        charges=!sea && a==Answer.STEEL?2:1;
        echo=a==Answer.SPELL;
    }
    // Horizontal bracing works on a descent under water. Looking away breaks focus.
    void step(boolean braced,boolean focused){
        ++age;
        if(!calling())return;
        brace=paths.steel && braced?brace+1:0;
        focus=age>=BRIGHT && paths.spell && !braced && focused?focus+1:0;
        if(brace>=BRACE)commit(Answer.STEEL);
        else if(focus>=FOCUS)commit(Answer.SPELL);
    }
    // Vanilla considers a shield raised after five use ticks. Pre-holding through the chime never parries.
    boolean parry(boolean blocking,int useTicks,boolean facing){
        if(!bright() || !blocking || !facing || useTicks<5 || useTicks>age-BRIGHT)return false;
        commit(Answer.PARRY);
        return true;
    }
    // Capture a deliberate full swing before vanilla resets the player's attack ticker.
    void swing(long tick,float strength){
        swing=bright() && tick>=0 && strength>=.9f && strength<=1?tick:Long.MIN_VALUE;
    }
    static boolean measurable(float hit){return hit>0 && Float.isFinite(hit);}
    float strike(long tick,float hit,boolean direct,boolean projectile){
        if(tick<0 || !measurable(hit))return hit;
        if(direct && bright() && swing==tick){
            commit(Answer.STRIKE);
            return hit+Math.min(5,hit*.5f);
        }
        if((direct || projectile) && echo()){
            echo=false;
            return hit+Math.min(4,hit*.4f);
        }
        return hit;
    }
    // The guardian goal calls indirectMagic and mobAttack back-to-back. No free melee immunity.
    boolean beam(long tick,boolean magic){
        if(!sea || tick<0 || !guard())return false;
        if(magic){
            if(charges==0)return false;
            charges=0;beam=tick;
        }else{
            if(beam!=tick)return false;
            beam=Long.MIN_VALUE;
        }
        return true;
    }
    // Direct strike and blast share the *same projectile*. Distinct simultaneous skulls cost separately.
    boolean skull(long tick,int id){
        if(sea || tick<0 || id<0 || !guard())return false;
        for(int i=0;i<skulls.length;i++)if(skulls[i]==id)return struck[i]==tick;
        if(charges==0)return false;
        skulls[--charges]=id;struck[charges]=tick;
        return true;
    }
    static boolean aimed(double cosine){return cosine>=.94 && cosine<=1.000001;}
    static boolean planted(double dx,double dz,boolean ground,boolean water){
        return (ground || water) && dx*dx+dz*dz<=.75*.75;
    }
    static int air(int current,int limit){return current>=limit?current:(int)Math.min((long)limit,current+60L);}
}
