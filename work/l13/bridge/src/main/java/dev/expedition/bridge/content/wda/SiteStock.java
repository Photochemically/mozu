package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

/** Generation-local evidence, limited to the current native placement's writes. */
final class SiteStock {
    private static final String BIC="born_in_chaos_v1:";
    private static final Map<String,Integer> SPECIAL=Map.of(BIC+"shattered_skull",1,BIC+"fused_bone",4,
            BIC+"intoxicating_decoction",1,BIC+"stimulating_decoction",1);
    private static final Set<String> COMMON=Set.of("pumpkin_seeds","carrot","beetroot","bone_meal","bone","sugar",
            "lead","poisonous_potato","rotten_flesh","gunpowder","glass_bottle","cobweb","nether_wart","warped_fungus");
    private final Map<String,Integer> special=new HashMap<>();
    private int barrels,brewers,tools,potions,common;
    private final GemLedger.Account account;
    private final boolean camp;

    SiteStock(GemLedger.Account account){
        this.account=account;
        camp=ExternalLoot.caravan(account.target);
    }
    void frame(ItemFrame frame){
        var item=frame.getItem();
        if(!camp||!item.is(Items.IRON_AXE)||item.getCount()!=1||item.isEnchanted())
            throw new IllegalStateException("Unexpected caravan display");
        tools++;
    }
    void observe(LevelChunk chunk,BlockPos pos) {
        if(!camp)return;
        var state=chunk.getBlockState(pos);
        boolean barrel=state.is(Blocks.BARREL);
        if(!barrel&&!state.is(Blocks.BREWING_STAND))return;
        var be=chunk.getBlockEntity(pos);
        if(!(be instanceof Container box)||be.isRemoved())throw new IllegalStateException("Missing placed stock");
        var raw=be.saveWithoutMetadata();
        if(raw.contains("LootTable"))throw new IllegalStateException("Expected prefilled stock");
        var items=raw.getList("Items",Tag.TAG_COMPOUND);
        if(items.isEmpty())return;
        if(barrel)barrels++;else brewers++;
        for(Tag line:items) {
            var stack=(CompoundTag)line;
            String id=stack.getString("id");
            int count=stack.getByte("Count");
            if(count<1)throw new IllegalStateException("Invalid stock count");
            if(SPECIAL.containsKey(id)) {
                special.merge(id,count,Integer::sum);
                if(account.tier<3) {
                    int slot=Byte.toUnsignedInt(stack.getByte("Slot"));
                    if(!stack.contains("Slot",Tag.TAG_BYTE)||slot>=box.getContainerSize()
                            ||!ItemStack.matches(ItemStack.of(stack),box.getItem(slot)))
                        throw new IllegalStateException("Stock changed during placement");
                    box.setItem(slot,ItemStack.EMPTY);
                    be.setChanged();
                    chunk.setUnsaved(true);
                    if(!box.getItem(slot).isEmpty())throw new IllegalStateException("Stock retained");
                }
            } else if(id.equals("minecraft:potion") && "minecraft:awkward".equals(stack.getCompound("tag").getString("Potion")))
                potions+=count;
            else if(id.startsWith("minecraft:")&&COMMON.contains(id.substring(10)))common+=count;
            else throw new IllegalStateException("Unsupported caravan stock "+id);
        }
    }
    List<ApoTowerFrames.Frame> filter(List<ApoTowerFrames.Frame> frames){
        if(camp)throw new IllegalStateException("Unexpected tower");
        int cap=TierCatalog.units(account.target,account.tier,1)*account.rules.percent()/3600;
        var receipt=SiteEndowment.tower(account.tier,cap,
                frames.stream().map(f->GemFill.price(ItemStack.of(f.item()))).toList());
        account.endow(receipt);
        var result=new ArrayList<ApoTowerFrames.Frame>();
        for(int i=0;i<frames.size();i++){
            var f=frames.get(i);
            result.add(receipt.frames().get(i)>0?f:new ApoTowerFrames.Frame(f.anchor(),f.facing(),new CompoundTag()));
        }
        return List.copyOf(result);
    }
    void finish(){
        if(DarkSite.target(account.target)){
            account.endow(new SiteEndowment(DarkSite.stock36(account.tier),List.of()));
            return;
        }
        var fleet=FleetSite.find(account.target);
        if(fleet!=null){
            // LookoutRoute has already matched every stocked barrel to its slot digest.
            account.endow(new SiteEndowment(fleet.stock36(),List.of()));
            return;
        }
        if(ExternalLoot.well(account.target)){
            account.endow(new SiteEndowment(0,List.of()));
            return;
        }
        if(!camp)return;
        if(barrels!=17||brewers!=2||tools!=1||potions!=4||common!=144||!SPECIAL.equals(special))
            throw new IllegalStateException("Caravan stock changed: "+barrels+"/"+brewers+"/"+tools+"/"+potions+"/"+common+" "+special);
        account.endow(new SiteEndowment(SiteEndowment.stock(account.tier),List.of()));
    }
}
