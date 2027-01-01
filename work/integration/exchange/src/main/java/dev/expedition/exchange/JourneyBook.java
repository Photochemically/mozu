package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Catalog.require;

/** The whole record is attached to the owner in the same save as their inventory.
 * No item NBT, location, team or authority to transfer items is persisted. */
record JourneyBook(UUID owner, UUID key, Mode mode, boolean extended, Snapshot start, Snapshot end,
                   int mealsUsed,int potionsUsed,int powdersUsed,Map<String,Integer> refilled,int honeyUsed,int milkUsed) {
    JourneyBook(UUID owner,UUID key,Mode mode,boolean extended,Snapshot start,Snapshot end,
                int mealsUsed,int potionsUsed,int powdersUsed,Map<String,Integer> refilled){
        this(owner,key,mode,extended,start,end,mealsUsed,potionsUsed,powdersUsed,refilled,0,0);
    }
    static final String LIVE="ExpeditionJourney1", LAST="ExpeditionReturn1";
    static final int LIMIT=41*64;
    static final int MAX_USE=1_000_000;
    enum Use { MEAL, POTION, POWDER }
    record Stock(int lights,int meals,int powders){
        Stock {
            require(lights>=0 && lights<=LIMIT && meals>=0 && meals<=LIMIT && powders>=0 && powders<=LIMIT,"Invalid supplies");
        }
        Stock missing(Stock carried){
            return new Stock(Math.max(0,lights-carried.lights),Math.max(0,meals-carried.meals),Math.max(0,powders-carried.powders));
        }
        boolean empty(){return lights+meals+powders==0;}
    }
    record Snapshot(Stock carried,long air,long capacity,long lightUses,int deaths,int skipped,Map<String,Integer> items){
        Snapshot {
            require(carried!=null && lightUses>=0 && lightUses<=16L*Integer.MAX_VALUE && deaths>=0
                && skipped>=0 && skipped<=41 && items.size()<=41,"Unexpected counters");
            require((air==-1 && capacity==0) || air>=0 && air<=capacity && capacity<=256L*Integer.MAX_VALUE,"Invalid air");
            int total=0;
            for(var pair:items.entrySet()){
                String id=pair.getKey();
                require(id.length()<=192 && id.contains(":") && ResourceLocation.tryParse(id)!=null
                    && pair.getValue()>0 && pair.getValue()<=LIMIT,"Invalid cargo");
                total+=pair.getValue();
            }
            require(total<=LIMIT,"Cargo overflow");
            items=Map.copyOf(items);
        }
        CompoundTag write(){
            var n=new CompoundTag();
            n.putInt("Lights",carried.lights);
            n.putInt("Meals",carried.meals);
            n.putInt("Powders",carried.powders);
            n.putLong("Air",air);
            n.putLong("Capacity",capacity);
            n.putLong("LightUses",lightUses);
            n.putInt("Deaths",deaths);
            n.putInt("Skipped",skipped);
            var cargo=new CompoundTag();
            items.forEach(cargo::putInt);
            n.put("Cargo",cargo);
            return n;
        }
        static Snapshot read(CompoundTag n){
            require(n.size()==9 && n.contains("Cargo",Tag.TAG_COMPOUND),"Malformed snapshot");
            var cargo=n.getCompound("Cargo");
            require(cargo.size()<=41,"Unbounded cargo");
            var items=new HashMap<String,Integer>();
            for(String id:cargo.getAllKeys())items.put(id,num(cargo,id));
            return new Snapshot(new Stock(num(n,"Lights"),num(n,"Meals"),num(n,"Powders")),
                whole(n,"Air"),whole(n,"Capacity"),whole(n,"LightUses"),num(n,"Deaths"),num(n,"Skipped"),items);
        }
    }
    record Change(String id,int delta){}
    JourneyBook {
        require(owner!=null && key!=null && mode!=null && start!=null,"Invalid journey");
        require(refilled.size()<=20,"Too many refill types");
        refilled=Map.copyOf(refilled);
        refilled.forEach((id,n)->require(supply(id) && n>0 && n<=MAX_USE,"Bad refill"));
        for(int n:new int[]{mealsUsed,potionsUsed,powdersUsed,honeyUsed,milkUsed})require(n>=0 && n<=MAX_USE,"Invalid use");
    }
    private static boolean supply(String id){
        if(id.startsWith("minecraft:"))return DepartureLights.DRY.contains(id.substring(10)) || DepartureLights.WET.contains(id.substring(10));
        return FieldFind.of(id)!=null || FieldRation.of(id)!=null;
    }
    JourneyBook refill(Map<String,Integer> moved){
        if(end!=null || moved.isEmpty())return this;
        var bag=new TreeMap<>(refilled);
        moved.forEach((id,n)->{
            require(n>0 && n<=LIMIT,"Invalid transfer");
            bag.merge(id,n,(a,b)->Math.min(MAX_USE,a+b));
        });
        return new JourneyBook(owner,key,mode,extended,start,null,mealsUsed,potionsUsed,powdersUsed,bag,honeyUsed,milkUsed);
    }
    static JourneyBook start(UUID owner,Mode mode,boolean extended,Snapshot snapshot){
        return new JourneyBook(owner,UUID.randomUUID(),mode,extended,snapshot,null,0,0,0,Map.of());
    }
    JourneyBook use(Use use){
        if(end!=null)return this;
        return new JourneyBook(owner,key,mode,extended,start,null,
            count(mealsUsed,use==Use.MEAL),count(potionsUsed,use==Use.POTION),count(powdersUsed,use==Use.POWDER),refilled,honeyUsed,milkUsed);
    }
    JourneyBook drink(CarePlan.Drink kind){
        if(end!=null || kind==null)return this;
        return new JourneyBook(owner,key,mode,extended,start,null,mealsUsed,potionsUsed,powdersUsed,refilled,
            count(honeyUsed,kind==CarePlan.Drink.HONEY_BOTTLE),count(milkUsed,kind==CarePlan.Drink.MILK_BUCKET));
    }
    private static int count(int n,boolean add){return add?Math.min(MAX_USE,n+1):n;}
    JourneyBook finish(Snapshot after){
        if(end!=null)return this;
        return new JourneyBook(owner,key,mode,extended,start,Objects.requireNonNull(after),mealsUsed,potionsUsed,powdersUsed,refilled,honeyUsed,milkUsed);
    }
    List<Change> changes(){
        if(end==null)return List.of();
        var ids=new HashSet<>(end.items.keySet());
        ids.addAll(start.items.keySet());
        ids.addAll(refilled.keySet());
        return ids.stream().map(id->new Change(id,end.items.getOrDefault(id,0)-start.items.getOrDefault(id,0)-refilled.getOrDefault(id,0)))
            .filter(c->c.delta!=0).sorted(Comparator.comparingInt(Change::delta).reversed().thenComparing(Change::id)).toList();
    }
    // A receipt caps the current estimate. It never grants items or marks particular stacks.
    int available(String id,int ordinary,int reserved){
        if(end==null || ordinary<=reserved || reserved<0)return 0;
        int gain=end.items.getOrDefault(id,0)-start.items.getOrDefault(id,0)-refilled.getOrDefault(id,0);
        return Math.min(ordinary-reserved,Math.max(0,gain));
    }
    long lightDelta(){return end==null || end.lightUses<start.lightUses?-1:end.lightUses-start.lightUses;}
    CompoundTag write(){
        var n=new CompoundTag();
        n.putUUID("Owner",owner);
        n.putUUID("Key",key);
        n.putString("Mode",mode.key());
        n.putBoolean("Long",extended);
        n.put("Start",start.write());
        if(end!=null)n.put("End",end.write());
        var stock=new CompoundTag();
        refilled.forEach(stock::putInt);
        n.put("Refilled",stock);
        n.putInt("MealsUsed",mealsUsed);
        n.putInt("PotionsUsed",potionsUsed);
        n.putInt("PowdersUsed",powdersUsed);
        if(honeyUsed+milkUsed>0){
            var care=new CompoundTag();
            care.putInt("Honey",honeyUsed);
            care.putInt("Milk",milkUsed);
            n.put("Care",care);
        }
        return n;
    }
    private static int num(CompoundTag n,String k){
        require(n.contains(k,Tag.TAG_INT),"Invalid integer");
        return n.getInt(k);
    }
    private static long whole(CompoundTag n,String k){
        require(n.contains(k,Tag.TAG_LONG),"Invalid counter");
        return n.getLong(k);
    }
    static JourneyBook read(CompoundTag n,UUID owner,boolean closed){
        int honey=0,milk=0;
        if(n.contains("Care")){
            var care=n.getCompound("Care");
            require(care.size()==2,"Invalid drink data");
            honey=num(care,"Honey");
            milk=num(care,"Milk");
        }
        require(n.size()==(closed?10:9)+(n.contains("Care")?1:0) && n.contains("Refilled",Tag.TAG_COMPOUND) && n.hasUUID("Owner") && owner.equals(n.getUUID("Owner")) && n.hasUUID("Key")
            && n.contains("Start",Tag.TAG_COMPOUND) && n.contains("End",Tag.TAG_COMPOUND)==closed
            && n.contains("Long",Tag.TAG_BYTE) && (n.getByte("Long")==0 || n.getByte("Long")==1),"Wrong journey");
        var stock=n.getCompound("Refilled");
        require(stock.size()<=20,"Too many refill rows");
        var fills=new HashMap<String,Integer>();
        for(String id:stock.getAllKeys())fills.put(id,num(stock,id));
        var mode=Arrays.stream(Mode.values()).filter(m->m.key().equals(n.getString("Mode"))).findFirst().orElseThrow();
        return new JourneyBook(owner,n.getUUID("Key"),mode,n.getBoolean("Long"),Snapshot.read(n.getCompound("Start")),
            closed?Snapshot.read(n.getCompound("End")):null,num(n,"MealsUsed"),num(n,"PotionsUsed"),num(n,"PowdersUsed"),fills,honey,milk);
    }
    static JourneyBook get(CompoundTag root,UUID owner,boolean closed){
        require(root!=null,"Invalid persisted data");
        String field=closed?LAST:LIVE;
        return root.contains(field)?read(root.getCompound(field),owner,closed):null;
    }
    // Reject stale chat links, including links from a previous trip with the same destination.
    static boolean close(CompoundTag root,UUID owner,UUID expected,Snapshot after){
        var live=get(root,owner,false);
        if(live==null || !live.key.equals(expected))return false;
        get(root,owner,true); // Never overwrite an unreadable previous receipt.
        var receipt=live.finish(after).write();
        root.put(LAST,receipt);
        root.remove(LIVE);
        return true;
    }
}
