package dev.expedition.exchange;

import java.util.*;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import static dev.expedition.exchange.ForgeGuide.sample;

/** One room from scratch on the ordinary bench. Check all four live crafting grids as one bill. */
final class RoomPlan {
    private RoomPlan(){}
    private static final String MC="minecraft:", COMB=MC+"honeycomb";
    record Piece(String product,int amount,int width,List<String> grid){
        Piece(String output,int amount,int width,String... grid){
            this(MC+output,amount,width,Arrays.stream(grid).map(name->MC+name).toList());
        }
    }
    static List<Piece> room(String colour){
        var wool=colour+"_wool";
        return List.of(new Piece(colour+"_bed",1,3,wool,wool,wool,"oak_planks","oak_planks","oak_planks"),
            new Piece(colour+"_carpet",3,2,wool,wool),
            new Piece("candle",1,1,"string","honeycomb"),
            new Piece("item_frame",1,3,"stick","stick","stick","stick","leather","stick","stick","stick","stick"));
    }
    static String palette(List<String> colours,ToIntFunction<String> inventory){
        String best="white";
        int most=0;
        for(String colour:colours){
            int amount=inventory.applyAsInt(MC+colour+"_wool");
            if(amount>most){best=colour;most=amount;}
        }
        return best;
    }
    // Ready baskets consume their actual batch count. A possible first kitchen basket needs its support too.
    static int pledged(List<TradeDesk.Plan> plans,Set<TradeDesk.Row> cooking){
        int reserved=0;
        for(var plan:plans){
            var row=plan.row();
            if(row.buying() && row.first().item().equals(COMB))
                reserved+=row.first().count()*Math.max(plan.batches(),cooking.contains(row)?1:0);
        }
        return reserved;
    }
    record Cell(String example,Ingredient accepts){}
    private static boolean read(ServerPlayer player,Piece part,List<Cell> cells){
        var recipe=player.getServer().getRecipeManager().byKey(ResourceLocation.parse(part.product())).orElse(null);
        if(recipe==null || recipe.getClass()!=ShapedRecipe.class)return false;
        var shape=(ShapedRecipe)recipe;
        if(shape.getWidth()!=part.width() || shape.getHeight()*part.width()!=part.grid().size() ||
           shape.getIngredients().size()!=part.grid().size())return false;
        var out=shape.getResultItem(player.level().registryAccess());
        if(out.getCount()!=part.amount() || !ItemStack.isSameItemSameTags(out,sample(part.product())))return false;
        for(int i=0;i<part.grid().size();i++){
            String id=part.grid().get(i);
            var ingredient=shape.getIngredients().get(i);
            if(!ingredient.isSimple() || !ingredient.test(sample(id)))return false;
            cells.add(new Cell(id,ingredient));
        }
        return true;
    }
    private static Component label(String id){
        return switch(id){
            case MC+"oak_planks" -> Component.literal("木板");
            case MC+"string" -> Component.literal("线材");
            case MC+"stick" -> Component.literal("木棍");
            default -> sample(id).getHoverName();
        };
    }
    static Component report(ServerPlayer player,ToIntFunction<String> count,int held){
        var unavailable=Component.literal("新屋 · 当前手作配方有变，先查 JEI。").withStyle(ChatFormatting.GRAY);
        try{
            var colour=palette(Arrays.stream(DyeColor.values()).map(DyeColor::getName).toList(),count);
            var pieces=room(colour);
            var cells=new ArrayList<Cell>();
            for(var part:pieces)if(!read(player,part,cells))return unavailable;
            var bag=new ArrayList<ItemStack>();
            var honey=sample(COMB);
            int left=held;
            for(var stack:player.getInventory().items){
                if(stack.isEmpty() || stack.hasTag() || stack.hasCraftingRemainingItem())continue;
                int hold=ItemStack.isSameItemSameTags(stack,honey)?Math.min(left,stack.getCount()):0;
                left-=hold;
                if(hold<stack.getCount())bag.add(stack.copyWithCount(stack.getCount()-hold));
            }
            var plan=BenchPlan.project(cells,bag,ItemStack::getCount,(cell,stack)->cell.accepts().test(stack));
            var tip=Component.literal("全套手作 · 按主背包中最多的同色羊毛备料");
            tip.append("\n一张床、三张同色地毯、一支蜡烛和一个展示框");
            tip.append("\n先给交易和备餐留 "+held+" 份蜜脾。只算普通原料。");
            var need=new LinkedHashMap<String,Integer>();
            for(var cell:cells)need.merge(cell.example(),1,Integer::sum);
            for(var entry:need.entrySet()){
                String id=entry.getKey();
                long missing=plan.deficits().stream().filter(c->c.example().equals(id)).count();
                tip.append("\n").append(label(id)).append(" ×"+entry.getValue()+"  ")
                    .append(Component.literal(missing>0?"缺 "+missing:"齐").withStyle(missing>0?ChatFormatting.GOLD:ChatFormatting.GREEN));
            }
            return Component.literal("新屋 · ").append(sample(pieces.get(0).product()).getHoverName())
                .append(plan.ready()?" 一套已备齐 [看清单]":" 一套还缺 "+plan.missing().size()+" 份 [看清单]")
                .withStyle(s->s.withColor(ChatFormatting.AQUA).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,tip)));
        }catch(RuntimeException|LinkageError unsupported){return unavailable;}
    }
}
