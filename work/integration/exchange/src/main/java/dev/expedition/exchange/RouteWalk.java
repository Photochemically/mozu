package dev.expedition.exchange;

/** A visit owns its own timing and order. Other players cannot advance it. */
final class RouteWalk {
    enum Change { NONE, START, HALF, FINISH, EXPIRE }
    private int next;
    private long until;
    private boolean atEnd;
    int next(){return next;}
    Change visit(long now,int stone){
        if(next==3){
            if(now<until)return Change.NONE;
            next=0;
        }
        if(next>0 && now>=until){
            next=0;return Change.EXPIRE;
        }
        if(stone!=next)return Change.NONE;
        if(next==0){next=1;until=now+400;return Change.START;}
        if(next==1){next=2;return Change.HALF;}
        next=3;until=now+1200;return Change.FINISH;
    }
    boolean arrive(boolean restored,int stone){
        boolean first=restored && !atEnd && stone==2;
        atEnd=stone==2;
        return first;
    }
    static boolean near(double x,double y,double z){
        return x*x+z*z<=1.35*1.35 && Math.abs(y)<=1.55;
    }
}
