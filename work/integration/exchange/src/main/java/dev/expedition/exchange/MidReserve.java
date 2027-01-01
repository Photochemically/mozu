package dev.expedition.exchange;

import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.MidGoods.*;

/** Optional trade advice, never a reservation or price/stock change. Match the 36 merchant slots. */
record MidReserve(int fabric,int threads) {
    static final MidReserve NONE=new MidReserve(0,0);
    static MidReserve before(int fabric,int threads){
        int held=Math.min(4,Math.max(0,fabric));
        return new MidReserve(held,Math.min((4-held)*4,Math.max(0,threads)));
    }

    static boolean outfitter(String profession){return "immersiveengineering:outfitter".equals(profession);}
    static MidReserve read(ServerPlayer p){
        if(!MidDesk.commonPending(p))return NONE;
        return before(TradeDesk.count(p,ForgeGuide.sample(FABRIC_ID)),TradeDesk.count(p,ForgeGuide.sample(THREAD)));
    }

    int left(String item,int amount,int unit,int batches){
        int reserve=FABRIC_ID.equals(item)?fabric:THREAD.equals(item)?threads:0;
        if(reserve==0 || unit<1 || batches<=0)return batches;
        return Math.min(batches,Math.max(0,amount-reserve)/unit);
    }

    Component note(ServerPlayer p,TradeDesk.Plan plan){
        if(plan.batches()==0 || this.equals(NONE))return Component.empty();
        int safe=plan.batches();
        for(var cost:java.util.List.of(plan.row().first(),plan.row().second())){
            if(FABRIC_ID.equals(cost.item()) || THREAD.equals(cost.item()))
                safe=left(cost.item(),TradeDesk.count(p,Exchange.stack(cost)),cost.count(),safe);
        }
        if(safe==plan.batches())return Component.empty();
        return Component.literal(" · 留料后 "+safe+" 单").withStyle(ChatFormatting.YELLOW)
                .append(Exchange.action("看预留","path mid base"));
    }
}
