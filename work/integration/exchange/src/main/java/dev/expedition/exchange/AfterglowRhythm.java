package dev.expedition.exchange;

/** One locked footprint, one optional repeat. A block breaks the whole phrase. */
final class AfterglowRhythm {
    enum Beat { MARK, RETURN, OPEN, CHASE, DONE }
    enum Answer { STEP, BLOCK, HIT }
    static final double HALF=1.5;
    private Beat beat=Beat.MARK;
    private int left=36;
    private final boolean repeat;
    AfterglowRhythm(boolean faded){repeat=faded;}
    Beat beat(){return beat;}
    int left(){return left;}
    boolean tells(){return beat==Beat.MARK || beat==Beat.RETURN;}
    boolean pinned(){return tells() || beat==Beat.OPEN;}
    static boolean inside(double dx,double dy,double dz){
        return Math.abs(dx)<=HALF && Math.abs(dz)<=HALF && Math.abs(dy)<=1.6;
    }
    static boolean facing(double lookX,double lookZ,double enemyX,double enemyZ){
        double length=Math.hypot(lookX,lookZ)*Math.hypot(enemyX,enemyZ);
        return length>.0001 && lookX*enemyX+lookZ*enemyZ>=.5*length;
    }
    static Answer answer(boolean inside,boolean blocking,boolean facing){
        return !inside?Answer.STEP:blocking && facing?Answer.BLOCK:Answer.HIT;
    }
    /** true exactly once at the end of each warning. A delayed tick never skips the next warning. */
    boolean tick(){
        if(left==0 || --left>0)return false;
        if(tells())return true;
        if(beat==Beat.OPEN){beat=Beat.CHASE;left=55;}
        else beat=Beat.DONE;
        return false;
    }
    void resolve(Answer result,boolean canRepeat){
        if(!tells() || left!=0)throw new IllegalStateException("No pending afterglow pulse");
        if(beat==Beat.MARK && repeat && canRepeat && result!=Answer.BLOCK){
            beat=Beat.RETURN;left=28;
        }else{
            beat=Beat.OPEN;
            left=switch(result){case BLOCK->48;case STEP->34;case HIT->18;};
        }
    }
}
