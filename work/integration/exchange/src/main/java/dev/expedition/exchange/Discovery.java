package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.Catalog.*;

/** A loot trigger is a lead, not proof of receipt. Impressions require a separate physical example. */
record Discovery(Map<Site,Page> pages){
    static final String PREFIX="expedition:traces/";
    static final String LEDGER="ExpeditionTraces1";
    static final Discovery EMPTY=new Discovery(Map.of());
    Discovery { pages=Map.copyOf(pages); }

    enum Volume{
        SAND("沙下",FieldKits.Mode.RUIN,"井口、客席和地宫的拓片接在一起，正好是一张俯看井底的脸。",
            "copper_ingot",3,"brick",6,"amethyst_shard",4,"cracked_stone_bricks",8),
        SEA("沉潮",FieldKits.Mode.DIVE,"把五张纸叠在灯下，能看见一艘船从海床向下沉。",
            "cooked_cod",6,"prismarine_shard",3,"sea_lantern",3,"prismarine_shard",8),
        STONE("旧址",FieldKits.Mode.PATH,"书页里的小路穿过石墙和城门，最后一笔停在我的床头。",
            "torch",16,"iron_ingot",2,"golden_carrot",6,"glow_lichen",8);
        final String title,ending;
        final FieldKits.Mode mode;
        final List<Node> choices;
        Volume(String title,FieldKits.Mode mode,String ending,String a,int n,String b,int m,String c,int k,String d,int l){
            this.title=title;
            this.ending=ending;
            this.mode=mode;
            choices=List.of(choice(1,a,n,b,m),choice(3,c,k,d,l));
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        List<Site> sites(){return Arrays.stream(Site.values()).filter(s->s.volume==this).toList();}
        private Node choice(int step,String a,int n,String b,int m){
            String key="traces_"+key()+"_"+step;
            return new Node(key,title+" · "+step+" 处",List.of(List.of(key)),
                new Bundle("minecraft:"+a,n),new Bundle("minecraft:"+b,m));
        }
    }
    // Two impressions from different deposits and one related expedition. No duplicate
    // node per alternative pattern, and no random loot roll on a second visit.
    enum Relic{
        WELL_BRUSH("井绳末端","我从井里拉上来的，只有一把湿透的刷子。","brush","耐久 II",
            Site.VAULT,"arms_up","brewer","miner","skull"),
        TIDE_ROD("退潮以后","最后一班船早已靠岸。线的另一头还有人等着。","fishing_rod","海之眷顾 II",
            Site.WRECK,"angler","snort","explorer","plenty"),
        HUSH("剪去足音","城里最后的裁缝，靠替人剪去脚步声谋生。","shears","效率 II",
            Site.ECHO,"howl","danger","mourner","blade");
        final String name,lore,effect;
        final Site site;
        final List<List<String>> pairs;
        final Node node;
        private static String pattern(String name){return "minecraft:"+name+"_pottery_sherd";}
        Relic(String title,String lore,String item,String effect,Site site,String a,String b,String c,String d){
            this.name=title;
            this.lore=lore;
            this.effect=effect;
            this.site=site;
            pairs=List.of(List.of(pattern(a),pattern(b)),List.of(pattern(c),pattern(d)));
            String key="traces_relic_"+key();
            var prize=new Bundle("minecraft:"+item,1);
            node=new Node(key,title,List.of(List.of(key)),prize,prize);
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        boolean ready(Journal journal){
            return journal.sites.contains(site) && pairs.stream().allMatch(pair->pair.stream().anyMatch(journal.patterns::contains));
        }
    }
    enum Site{
        WELL(Volume.SAND,"archaeology/desert_well"),
        CRYPT(Volume.SAND,"archaeology/desert_pyramid"),
        LANE(Volume.SAND,"archaeology/trail_ruins_common"),
        HEARTH(Volume.SAND,"archaeology/trail_ruins_rare"),
        COLD(Volume.SEA,"archaeology/ocean_ruin_cold"),
        WARM(Volume.SEA,"archaeology/ocean_ruin_warm"),
        WRECK(Volume.SEA,"chests/shipwreck_map","chests/shipwreck_supply","chests/shipwreck_treasure"),
        QUAY(Volume.SEA,"chests/underwater_ruin_big","chests/underwater_ruin_small"),
        HEART(Volume.SEA,"chests/buried_treasure"),
        VAULT(Volume.STONE,"chests/desert_pyramid"),
        VINE(Volume.STONE,"chests/jungle_temple"),
        GATE(Volume.STONE,"chests/ruined_portal"),
        LIBRARY(Volume.STONE,"chests/stronghold_library"),
        ECHO(Volume.STONE,"chests/ancient_city");
        final Volume volume;
        final List<String> tables;
        Site(Volume volume,String... names){
            this.volume=volume;
            tables=Arrays.stream(names).map(k->"minecraft:"+k).toList();
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        String trigger(){return PREFIX+key();}
        static Site site(String key){
            for(var site:values())if(site.key().equals(key))return site;
            throw new IllegalArgumentException("Unknown site");
        }
    }
    record Page(String title,String place,String hint,String note,List<String> items){
        Page { items=List.copyOf(items); }
    }
    private static String text(JsonObject row,String key,int max){
        var value=row.getAsJsonPrimitive(key);
        String text=value.getAsString();
        require(value.isString() && text.length()<=max && !text.isBlank() && text.codePoints().noneMatch(c->
            Character.isISOControl(c) || c==167 || Character.getType(c)==Character.FORMAT),"Invalid field note");
        return text;
    }
    static Discovery read(JsonElement data){
        var pages=new EnumMap<Site,Page>(Site.class);
        var patterns=new HashSet<String>();
        for(var element:entries(data,"discoveries")){
            var row=element.getAsJsonObject();
            fields(row,"id","title","place","hint","note","items");
            var site=Site.site(text(row,"id",20));
            require(!pages.containsKey(site),"Duplicate site");
            var items=new ArrayList<String>();
            for(var raw:row.getAsJsonArray("items")){
                var id=raw.getAsString();
                require(raw.getAsJsonPrimitive().isString() && id.matches("minecraft:[a-z0-9_]{1,64}")
                    && !id.equals("minecraft:air") && !items.contains(id),"Invalid example");
                if(sherd(id))require(patterns.add(id),"Repeated pottery pattern");
                items.add(id);
            }
            require(!items.isEmpty() && items.size()<=12,"Invalid example count");
            pages.put(site,new Page(text(row,"title",12),text(row,"place",18),text(row,"hint",60),text(row,"note",70),items));
        }
        require(pages.size()==Site.values().length && patterns.size()==20,"Incomplete survey");
        for(var relic:Relic.values())for(var pair:relic.pairs)
            require(pages.values().stream().anyMatch(page->page.items.containsAll(pair)),"Missing or mismatched pottery pair");
        return new Discovery(pages);
    }
    static boolean sherd(String id){return id.endsWith("_pottery_sherd");}
    record Journal(UUID owner,Set<Site> sites,Set<String> patterns){
        Journal {
            Objects.requireNonNull(owner);
            sites=Set.copyOf(sites);
            patterns=Set.copyOf(patterns);
        }
        int count(Volume v){return (int)sites.stream().filter(site->site.volume==v).count();}
        boolean trained(FieldKits.Mode mode){
            if(mode==FieldKits.Mode.MINE)return patterns.size()==20;
            for(var v:Volume.values())if(mode==v.mode)return count(v)>=2;
            return false;
        }
        boolean qualifies(String id){
            for(var relic:Relic.values())if(relic.node.id().equals(id))return relic.ready(this);
            for(var v:Volume.values()){
                if(v.choices.get(0).id().equals(id))return count(v)>=1;
                if(v.choices.get(1).id().equals(id))return count(v)>=3;
            }
            return false;
        }
        CompoundTag write(){
            var data=new CompoundTag();
            data.putUUID("Owner",owner);
            var stamped=new CompoundTag();
            var pottery=new CompoundTag();
            sites.forEach(s->stamped.putBoolean(s.key(),true));
            patterns.forEach(id->pottery.putBoolean(id,true));
            data.put("Sites",stamped);
            data.put("Patterns",pottery);
            return data;
        }
    }

    Journal copy(Journal before,Set<Site> leads,Set<String> inventory){
        var sites=new HashSet<>(before.sites);
        var patterns=new HashSet<>(before.patterns);
        for(var site:leads){
            var page=pages.get(site);
            if(page==null)continue;
            for(var id:page.items)if(inventory.contains(id)){
                sites.add(site);
                if(sherd(id))patterns.add(id);
            }
        }
        if(sites.size()==before.sites.size() && patterns.size()==before.patterns.size())return before;
        return new Journal(before.owner,sites,patterns);
    }
    private static Set<String> keys(CompoundTag data,String key,int max){
        var tag=data.getCompound(key);
        require(data.contains(key,Tag.TAG_COMPOUND) && tag.size()<=max,"Invalid impression list");
        for(var id:tag.getAllKeys())require(tag.contains(id,Tag.TAG_BYTE) && tag.getByte(id)==1,"Bad impression");
        return tag.getAllKeys();
    }
    Journal load(CompoundTag root,UUID owner){
        require(root!=null,"Invalid persistent data");
        if(!root.contains(LEDGER))return new Journal(owner,Set.of(),Set.of());
        var data=root.getCompound(LEDGER);
        require(data.size()==3 && data.hasUUID("Owner") && owner.equals(data.getUUID("Owner")),"Invalid owner");
        var sites=EnumSet.noneOf(Site.class);
        for(var id:keys(data,"Sites",Site.values().length)){
            var site=Site.site(id);
            require(pages.containsKey(site),"Missing site");
            sites.add(site);
        }
        var patterns=keys(data,"Patterns",20);
        for(var id:patterns)require(sherd(id) && sites.stream().anyMatch(s->pages.get(s).items.contains(id)),
            "Unmatched pattern");
        return new Journal(owner,sites,patterns);
    }
}
