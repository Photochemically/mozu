package dev.expedition.exchange;

/** Last known stock for one line. Never query Villager.shouldRestock(), which mutates its counters. */
record StockQuote(int remaining,int max,int nextCost) {
    static StockQuote after(int base,int limit,int uses,int max,int demand,int special,float multiplier) {
        if(base<1 || base>limit || limit>64 || uses<1 || uses>max || max>64
                || !Float.isFinite(multiplier) || multiplier<0 || multiplier>1)return null;
        long next=(long)demand+uses-(max-uses);
        long product=next*base;
        if(product<Integer.MIN_VALUE || product>Integer.MAX_VALUE)return null;
        long premium=Math.max(0L,(long)Math.floor((float)product*multiplier));
        long cost=(long)base+premium+special;
        if(cost<Integer.MIN_VALUE || cost>Integer.MAX_VALUE)return null;
        return new StockQuote(max-uses,max,(int)Math.max(1,Math.min(limit,cost)));
    }
    String hint(int paid) {
        return " · 成交后余 "+remaining+"/"+max+(nextCost==paid?"":" · 若此时补货且折扣不变，首格约 "+nextCost);
    }
}
