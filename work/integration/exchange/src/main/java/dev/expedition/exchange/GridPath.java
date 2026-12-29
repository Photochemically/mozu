package dev.expedition.exchange;

/** Single source and sink. IE adds the basic losses, then rounds the two endpoints separately. */
record GridPath(int length,int span,int wire,int connector,double lossRatio) {
    GridPath{
        if(length<1 || length>256 || span<1 || wire<0 || connector<0 ||
            !Double.isFinite(lossRatio) || lossRatio<0 || lossRatio>1)throw new IllegalArgumentException("wire config");
    }
    int segments(){return 1+(length-1)/span;}
    int capacity(){return Math.min(wire,connector);}
    double loss(){return lossRatio*length/span;}
    record Transfer(int taken,int received){
        int lost(){return taken-received;}
    }
    Transfer send(int available,int requested){
        if(available<0 || requested<0)throw new IllegalArgumentException("negative FE");
        double ratio=1-loss();
        if(ratio<=0 || capacity()==0)return new Transfer(0,0);
        double raw=Math.min(Math.min(available,capacity()),requested/ratio);
        return new Transfer((int)Math.ceil(raw),Math.min(requested,(int)(raw*ratio+0.01)));
    }
}
