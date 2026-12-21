package dev.expedition.bridge.content.wda;

import java.util.function.IntFunction;

/** Positions refer to the physical container or the main 36 player slots. No overflow drops or offhand. */
final class SupplyWriter {
    private SupplyWriter(){}
    interface Put { int put(int index,int roomBefore,int amount); }
    // -1: incompatible, 0: empty, >0: free space in a matching stack.
    static int insert(int slots,int stackLimit,int quantity,IntFunction<Integer> space,Put put) {
        if((slots!=27 && slots!=36) || stackLimit<1 || stackLimit>64 || quantity<1 || quantity>64)
            throw new IllegalArgumentException("Unexpected storage layout");
        int sent=0;
        for(int pass=0;pass<2 && sent<quantity;pass++)for(int i=0;i<slots && sent<quantity;i++){
            int n=space.apply(i);
            if(n<0 || (n==0)!=(pass==1))continue;
            if(n>=stackLimit)throw new IllegalStateException("Invalid partial stack");
            int room=n==0?stackLimit:n;
            int give=Math.min(quantity-sent,room);
            int actual=put.put(i,room,give);
            if(actual<0 || actual>give)throw new IllegalStateException("Uncertain direct insertion");
            sent+=actual;
        }
        return sent;
    }
}
