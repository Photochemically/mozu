package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.SpendPlan.*;
import static dev.expedition.exchange.SpendPlan.Lane.*;
import static dev.expedition.exchange.WorkFloor.*;

/** Collect only when the player asks to compare. The evidence and every quote expire with this reply. */
final class SpendProbe {
    static final String IRON_BAR="minecraft:iron_ingot",SKIN="born_in_chaos_v1:monster_skin",
        PLATE="born_in_chaos_v1:armor_plate_from_dark_metal",BRASS=ReturnPlan.BRASS;
    private static final Site HAND_USE=new Site("徒手",Level.READY,null,"");
    private final ServerPlayer p;
    private final ReturnPlan.Stock stock;
    final Map<MidPlan.Way,Set<String>> pending=new EnumMap<>(MidPlan.Way.class);
    final RepairRoster.Plan repairs;
    final boolean partial;
    final Ledger ledger;
    final SupplyJob job;
    final List<Choice> choices;
    private final List<Choice> options=new ArrayList<>();
    private WorkFloor floor;
    final Set<EquipmentSlot> spares=EnumSet.noneOf(EquipmentSlot.class);
    private final Map<Choice,RepairRoster.Row> bills=new IdentityHashMap<>();
    RepairRoster.Row repair(Choice c){return bills.get(c);}
    SpendProbe(ServerPlayer p,ReturnPlan.Stock stock){
        this.p=p;
        this.stock=stock;
        job=SupplyJob.read(Exchange.ledger(p),p.getUUID());
        if(MidDesk.available(p))for(var way:MidDesk.enabled(Exchange.catalog(),Exchange.loaded.rations())){
            var goals=MidDesk.pending(p,way);
            if(goals!=null)pending.put(way,goals);
            else if(way==MidPlan.Way.BASE)throw new IllegalArgumentException("Changed registration");
        }
        var base=pending.get(MidPlan.Way.BASE);
        var before=prepare(stock,base==null?Base.UNAVAILABLE:base.isEmpty()?Base.DONE:Base.PENDING);
        if(Exchange.loaded.roster()){
            var shelf=new RepairShelf(p,false);
            var supplies=new HashMap<RepairRoster.Supply,Integer>();
            shelf.counts.forEach((k,n)->{
                if(k.equals(RepairRoster.Supply.plain(k.id())))supplies.put(k,Math.min(before.left(k.id()),n));
            });
            repairs=RepairRoster.compare(shelf.jobs,supplies).plain();
            partial=repairs.limited()||!shelf.notes.isEmpty();
            ledger=before.care(repairs);
            for(var row:repairs.rows())if(!row.job().critical()&&!row.draws().isEmpty()){
                var needs=new TreeMap<String,Integer>();
                for(var draw:row.draws())needs.merge(draw.step().material().id(),draw.step().units(),Integer::sum);
                var option=new Choice(CARE,row.job().place()+"维修",row.job().left()+"/"+row.job().max()+"，本方案可恢复 "+row.route().restored()+" 点",needs,
                    new Site("普通维修",Level.VERIFY,null,"另核工位与费用"),8,"service set details");
                bills.put(option,row);
                options.add(option);
            }
        }else{
            ledger=before;
            repairs=null;
            partial=false;
        }
        armour();
        enhance();
        industry();
        study();
        market();
        choices=rank(ledger,options);
    }
    private boolean needs(MidPlan.Way way,String key){return pending.getOrDefault(way,Set.of()).contains(key);}
    private String mid(MidPlan.Way way){return pending.containsKey(way)?"path mid "+way.key():"";}
    private final Map<Choice,SpendResult.Recipe> products=new IdentityHashMap<>();
    List<Choice> shortlist(){
        var mark=SpendFollow.get(p);
        return mark==null?choices:SpendResult.shortlist(choices,products,mark.seen,mark.crafted.keySet(),
            SpendResult.recorded(mark.pending,pending));
    }
    List<SpendResult.Recipe> recipes(){
        return choices.stream().map(products::get).filter(Objects::nonNull).toList();
    }
    private void add(String output,int count,EquipmentSlot slot,WorkReceipt.Signal signal,Lane lane,String title,String note,Map<String,Integer> bill,Site site,int priority,String link){
        var choice=new Choice(lane,title,note,bill,site,priority,link);
        var gaps=new TreeMap<String,Integer>();
        bill.forEach((k,n)->{if(n>ledger.stock(k))gaps.put(k,n-ledger.stock(k));});
        products.put(choice,new SpendResult.Recipe(new WorkReceipt.Target(output,count,bill,gaps,signal),slot));
        options.add(choice);
    }
    private Site station(Map<String,Integer> bill,Tool... tools){
        if(bill.entrySet().stream().anyMatch(e->ledger.left(e.getKey())<e.getValue()))
            return new Site(tools[0].label,Level.FIND,null,"备齐再查");
        if(floor==null)floor=WorkScan.inspect(p);
        return Arrays.stream(tools).map(floor::site).min(WorkFloor.ORDER).orElseThrow();
    }
    private boolean carried(String id){return stock.count(id)>0||!p.getOffhandItem().isEmpty()&&id.equals(SilentParts.key(p.getOffhandItem()));}
    final Map<Choice,Tempering.Mark> upgrades=new IdentityHashMap<>();
    private void enhance(){
        var targets=Exchange.loaded.tempering().targets();
        for(var slot:RepairWatch.SLOTS){
            if(slot==EquipmentSlot.OFFHAND)continue;
            var item=p.getItemBySlot(slot);
            if(item.isEmpty()||item.getCount()!=1||!RepairWatch.safe(item))continue;
            var rules=targets.get(SilentParts.key(item));
            if(rules==null)continue;
            var wear=RepairWatch.inspect(item.copy());
            if(wear==null||wear.band()>0)continue;
            for(var rule:rules){
                if(ledger.stock(rule.material())==0)continue;
                var q=ArmorBench.plan(item.copy(),rule,0).quote();
                if(q==null)continue;
                var option=new Choice(GEAR,RepairWatch.place(slot)+"防具",ServiceAnvil.fee(p,q.cost())+
                    "，下次基础费 "+q.newPrior(),Map.of(rule.material(),q.units()),
                    new Site("铁砧",Level.VERIFY,null,"先拿在主手复核，不改名"),3,slot==EquipmentSlot.MAINHAND?"gear enhance":"");
                upgrades.put(option,q.mark());
                options.add(option);
            }
        }
    }
    private void armour(){
        if(ledger.stock(IRON_BAR)>0||SpendFollow.had(p,IRON_BAR)){
            var loose=new ArrayList<>(p.getInventory().items);
            loose.add(p.getOffhandItem());
            for(var stack:loose){
                if(stack.isEmpty()||stack.getCount()!=1||!RepairWatch.safe(stack)
                        ||!(stack.getItem() instanceof net.minecraft.world.item.ArmorItem armor))continue;
                var slot=armor.getEquipmentSlot();
                var copy=stack.copy();
                if(p.getItemBySlot(slot).isEmpty()&&FieldWear.usable(copy)&&!SuitBag.bound(copy)&&copy.canEquip(slot,p))
                    spares.add(slot);
            }
            iron(EquipmentSlot.CHEST,"iron_chestplate","铁胸甲","i iiiiiii");
            iron(EquipmentSlot.LEGS,"iron_leggings","铁护腿","iiii ii i");
            iron(EquipmentSlot.HEAD,"iron_helmet","铁头盔","iiii i");
            iron(EquipmentSlot.FEET,"iron_boots","铁靴","i ii i");
            String bucket="minecraft:bucket";
            if(!carried(bucket)&&!carried("minecraft:water_bucket")&&shaped(bucket,bucket,"i i i ",IRON_BAR,null)){
                var bill=Map.of(IRON_BAR,3);
                add(bucket,1,null,WorkReceipt.Signal.CRAFT,WORK,"铁桶","给农田或工坊取水",bill,station(bill,Tool.TABLE),6,"");
            }
        }
        if((ledger.stock(DARK)>0||ledger.stock(SKIN)>0)&&!carried(PLATE)){
            boolean table=shaped("born_in_chaos_v1:armor_plate_from_dark_metal_k",PLATE,"ssiiiiiss",DARK,SKIN);
            boolean press=false;
            try{press=ReturnProbe.Create.fixed(p,"dark_plate_compacting",PLATE,DARK,5,SKIN,4);}
            catch(RuntimeException|LinkageError unavailable){ /* The crafting grid remains independent. */ }
            if(table||press){
                var bill=Map.of(DARK,5,SKIN,4);
                var site=table&&press?station(bill,Tool.TABLE,Tool.COMPACT):station(bill,table?Tool.TABLE:Tool.COMPACT);
                if(site.level()==Level.READY)site=new Site(site.station(),Level.VERIFY,site.pos(),"先核对升级需求");
                add(PLATE,1,null,table?WorkReceipt.Signal.CRAFT:WorkReceipt.Signal.OTHER,GEAR,"暗金属护甲板","可留作衬料或升级材料",bill,site,9,"");
            }
        }
    }
    private void iron(EquipmentSlot slot,String key,String name,String pattern){
        String id="minecraft:"+key;
        if(!p.getItemBySlot(slot).isEmpty()||carried(id)||spares.contains(slot)||!shaped(id,id,pattern,IRON_BAR,null))return;
        var bill=Map.of(IRON_BAR,(int)pattern.chars().filter(c->c=='i').count());
        add(id,1,slot,WorkReceipt.Signal.CRAFT,GEAR,name,"补上"+RepairWatch.place(slot)+"空位，先查有无备用装备",bill,station(bill,Tool.TABLE),1,"");
    }
    private boolean shaped(String id,String out,String pattern,String metal,String side){
        var raw=p.server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
        if(!(raw instanceof ShapedRecipe r)||r.getClass()!=ShapedRecipe.class||r.getWidth()!=3||
                r.getHeight()*3!=pattern.length()||r.getIngredients().size()!=pattern.length())return false;
        for(int i=0;i<pattern.length();i++){
            String item=switch(pattern.charAt(i)){case 'i'->metal;case 's'->side;default->EMPTY;};
            var in=r.getIngredients().get(i);
            if(!MidProbe.matches(in,item)&&!(IRON_BAR.equals(item)&&MidProbe.matches(in,MasterGoods.FE)
                    &&in.test(ForgeGuide.sample(IRON_BAR))))return false;
        }
        var result=r.getResultItem(p.serverLevel().registryAccess());
        return result.getCount()==1&&ItemStack.isSameItemSameTags(result,ForgeGuide.sample(out));
    }
    private void industry(){
        if(ledger.stock(BRASS)>0&&!carried(CASING)){
            var route=MidPlan.Way.TRIP;
            var seen=new TreeSet<String>();
            boolean oak=false;
            for(var method:List.of(MidRecipe.LOG,MidRecipe.WOOD)){
                if(!MidProbe.valid(p,method))continue;
                var parts=p.server.getRecipeManager().byKey(ResourceLocation.parse(method.id)).orElseThrow().getIngredients();
                if(!parts.get(1).test(ForgeGuide.sample(BRASS)))continue;
                oak|=parts.get(0).test(ForgeGuide.sample("minecraft:stripped_oak_log"));
                for(var id:ledger.plain().keySet())
                    if(id.startsWith("minecraft:stripped_")&&parts.get(0).test(ForgeGuide.sample(id)))seen.add(id);
            }
            if(seen.isEmpty()&&oak)seen.add("minecraft:stripped_oak_log");
            if(!seen.isEmpty()){
                var wood=seen.stream().max(Comparator.comparingInt(ledger::left)).orElseThrow();
                add(CASING,1,null,WorkReceipt.Signal.OTHER,WORK,"黄铜机壳","放下去皮木料，再用黄铜锭加工。缺木时以去皮橡木为例",Map.of(BRASS,1,wood,1),HAND_USE,
                    needs(route,"casing")?2:5,mid(route));
            }
        }
        var route=MidPlan.Way.INDUSTRY;
        if(!carried(TUBE_ID)&&(ledger.stock(POLISHED)>0||ledger.stock("create:iron_sheet")>0
                ||ledger.stock("immersiveengineering:plate_iron")>0)&&MidProbe.valid(p,MidRecipe.TUBE)){
            var slots=p.server.getRecipeManager().byKey(ResourceLocation.parse(MidRecipe.TUBE.id)).orElseThrow().getIngredients();
            var sheet=ledger.plain().keySet().stream().filter(k->slots.get(1).test(ForgeGuide.sample(k)))
                .filter(k->!k.equals(POLISHED)).sorted().max(Comparator.comparingInt(ledger::left));
            if(sheet.isEmpty()&&slots.get(1).test(ForgeGuide.sample("create:iron_sheet")))sheet=Optional.of("create:iron_sheet");
            sheet.ifPresent(id->add(TUBE_ID,1,null,WorkReceipt.Signal.CRAFT,WORK,"电子管","上放磨制玫瑰石英，下放铁板",Map.of(id,1,POLISHED,1),HAND_USE,
                needs(route,"tube")?2:5,mid(route)));
        }
    }
    private void study(){
        if(ledger.stock(FABRIC_ID)==0)return;
        var way=MidPlan.Way.ARCANA;
        if(needs(way,"pearl")&&!carried(PEARL_ID)&&MidProbe.valid(p,MidRecipe.PEARL)){
            var bill=Map.of(FABRIC_ID,1,MasterGoods.ENDER,1);
            add(PEARL_ID,1,null,WorkReceipt.Signal.OTHER,STUDY,"裂隙珍珠","用于神秘路线登记，另查切割台或回收台进度",bill,station(bill,Tool.WEAVE),2,mid(way));
        }
        if(MasterDesk.pearlPending(p)&&!carried(MasterGoods.FIBER)){
            boolean loom=MasterProbe.verified(p,MasterCraft.STAR_LOOM);
            boolean mixer=MasterProbe.verified(p,MasterCraft.STAR_MIX);
            if(loom||mixer){
                var bill=Map.of(FABRIC_ID,2,MasterGoods.STAR,1);
                var site=loom&&mixer?station(bill,Tool.WEAVE,Tool.HEAT):station(bill,loom?Tool.WEAVE:Tool.HEAT);
                add(MasterGoods.FIBER,2,null,WorkReceipt.Signal.OTHER,STUDY,"星纤维 ×2","供高阶研习或织制钢织星线",bill,site,4,"path master arcana");
            }
        }
    }
    final Map<Choice,TradeDesk.Row> quotes=new IdentityHashMap<>();
    private void market(){
        var catalog=Exchange.catalog();
        if(catalog.professions().isEmpty())return;
        for(var row:TradeDesk.rows(catalog,null)){
            var a=row.first();
            var b=row.second();
            if(a.grade()!=Weaves.Quality.NONE||b.grade()!=Weaves.Quality.NONE||a.item().equals(b.item())
                    ||HaulPlan.treasure(a.item())||HaulPlan.treasure(b.item()))continue;
            if(ledger.stock(b.item())==0&&(!row.buying()||ledger.stock(a.item())==0))continue;
            if(Exchange.stack(a).isEmpty()||Exchange.stack(b).isEmpty()||ArmorBench.product(row.result(),row.mark()).isEmpty())continue;
            String who=Exchange.profession(row.job()).getString()+" "+row.level()+"级";
            var quote=new Choice(TRADE,who,row.buying()?"换绿宝石":"采购",
                Map.of(a.item(),a.count(),b.item(),b.count()),new Site("目录价",Level.VERIFY,null,"当面确认折扣、库存与解锁"),
                row.level(),"orders "+(row.job().equals("all")?"bag":row.job()));
            quotes.put(quote,row);
            options.add(quote);
        }
    }
}
