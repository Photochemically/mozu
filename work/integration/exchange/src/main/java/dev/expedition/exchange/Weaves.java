package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.require;

/** One complete piece at a time. Neither mixtures nor a second item can supply half a pair. */
record Weaves(List<Rule> rules) {
    static final Weaves EMPTY=new Weaves(List.of());
    enum Slot {
        main("主体"),rod("杆"),grip("握把"),binding("绑带"),tip("尖端"),lining("衬里"),coating("涂层");
        final String label;
        Slot(String label){this.label=label;}
        boolean accepts(boolean tool) {return this==main || this==coating || tool!=(this==lining);}
        static Slot from(String name) {
            for(var s:values())if(("silentgear:"+s.name()).equals(name))return s;
            return null;
        }
    }

    enum Effect {
        WORK("常规作业",true),DEEP("脚下 Y < 0",true),HIGH("高度 Y ≥ 96",true),
        WET("身在水中",true),AWAY("主世界以外",true),LOW("剩余耐久 ≤ ¼",true),
        BRUSH("仙人掌与甜浆果丛",false),DEBRIS("落块、铁砧与滴水石",false),
        COLD("冰冻",false),DROWN("溺水",false),ARCANE("直接与间接魔法",false),HEAT("火、岩浆块与熔岩",false);
        final String label;
        final boolean tool;
        Effect(String label,boolean tool){this.label=label;this.tool=tool;}
    }
    record Job(int y,boolean wet,boolean away,int remaining,int max) {
        boolean meets(Effect effect) {
            return switch(effect) {
                case WORK -> true;
                case DEEP -> y<0;
                case HIGH -> y>=96;
                case WET -> wet;
                case AWAY -> away;
                case LOW -> remaining>0 && max>0 && 4L*remaining<=max;
                default -> false;
            };
        }
    }

    // Only the 18 materials supplied by this pack. No inference from display names or ingredient tags.
    enum Material {
        dark_metal("暗金属",Slot.main,Slot.rod),monster_hide("怪物皮",Slot.grip,Slot.lining),
        stable_fabric("稳定织物",Slot.binding),astral_fiber("星纤维",Slot.binding),
        mutant_bone("突变肢骨",Slot.rod),steelwoven_fiber("钢织星线",Slot.binding),
        dark_plate("暗金属护甲板",Slot.lining),hemp_fabric("坚韧布料",Slot.grip),
        rose_tip("磨制玫瑰石英",Slot.tip),sturdy_lining("坚固板",Slot.lining),
        electrum_binding("琥珀金线",Slot.binding),enduring_lining("不朽纤维",Slot.lining),
        sigil_coating("符石坯片",Slot.coating),crimson_steel_finish("深红钢粉",Slot.lining),
        azure_electrum_finish("蔚蓝琥珀金粉",Slot.coating),tyrian_steel_finish("泰瑞恩钢粉",Slot.coating),
        rift_tip("裂隙珍珠",Slot.tip),etherium_finish("以太锭",Slot.coating);
        final String label;
        final Set<Slot> slots;
        Material(String label,Slot... slots){this.label=label;this.slots=Set.of(slots);}
        String id(){return "expedition:"+name();}
        static Material from(String id) {
            for(var m:values())if(m.id().equals(id))return m;
            return null;
        }
    }

    // Native grades are not tiers. Only the weakest unit of a pure part contributes.
    enum Quality {
        NONE(0), E(1), D(1), C(1), B(2), A(2), S(3), SS(3), SSS(4), MAX(4);
        final int points;
        Quality(int points){this.points=points;}
        static Quality lower(Quality a,Quality b){return a.ordinal()<b.ordinal()?a:b;}
        String suffix(){return this==NONE?"":"〔"+name()+"〕";}
    }
    static final int MAX_WORK=24, MAX_GUARD=29;
    record Part(Slot slot,Material mat,Quality grade) {
        Part(Slot slot,Material mat){this(slot,mat,Quality.NONE);}
        Part {require(mat.slots.contains(slot) && grade!=null,"Incompatible specialty material");}
        static Part read(String s) {
            var fields=s.split("/",-1);
            require(fields.length==2,"Missing specialty slot");
            return new Part(Slot.valueOf(fields[0]),Material.valueOf(fields[1]));
        }
        String label(){return mat.label+slot.label+grade.suffix();}
    }

    record Rule(Effect effect,List<Part> parts,int rate) {
        Rule {
            require(rate>=1 && rate<=(effect.tool?20:25),"Invalid specialty strength");
            require(parts.size()>=1 && parts.size()<=2 && parts.stream().allMatch(p->p.slot.accepts(effect.tool))
                && parts.stream().map(Part::slot).distinct().count()==parts.size(),"Invalid specialty slots");
            parts=List.copyOf(parts);
        }
        String label(){
            return String.join("＋",parts.stream().map(Part::label).toList())+" · "+effect.label
                    +(effect.tool?" 省耗 ":" 减伤 ")+rate+"%";
        }
    }

    static Weaves read(JsonElement data) {
        var obj=data.getAsJsonObject();
        require(obj.keySet().equals(Set.of("schema","rules")) && obj.get("schema").toString().equals("1"),
                "Unexpected specialty schema");
        var rows=obj.getAsJsonArray("rules");
        require(rows.size()<=64,"Too many specialty rules");
        List<Rule> next=new ArrayList<>();
        for(var json:rows) {
            var row=json.getAsJsonObject();
            require(row.keySet().equals(Set.of("effect","parts","rate")),"Invalid specialty fields");
            var parts=new ArrayList<Part>();
            for(var part:row.getAsJsonArray("parts"))parts.add(Part.read(part.getAsString()));
            var rule=new Rule(Effect.valueOf(row.get("effect").getAsString()),parts,Integer.parseInt(row.get("rate").toString()));
            require(next.stream().noneMatch(r->r.effect==rule.effect && Set.copyOf(r.parts).equals(Set.copyOf(parts))),
                    "Duplicate specialty");
            next.add(rule);
        }
        return new Weaves(List.copyOf(next));
    }

    record Layout(boolean tool,Map<Slot,Material> slots,Map<Slot,Quality> grades) {
        Layout(boolean tool,Map<Slot,Material> slots){this(tool,slots,Map.of());}
        Layout {
            slots=Map.copyOf(slots);
            grades=Map.copyOf(grades);
            require(slots.keySet().containsAll(grades.keySet()),"Grade without part");
            slots.forEach((s,m)->require(s.accepts(tool) && m.slots.contains(s),"Wrong part"));
        }
        Layout swap(Part p) {
            var next=new EnumMap<Slot,Material>(Slot.class);
            next.putAll(slots);
            next.put(p.slot,p.mat);
            var quality=new EnumMap<Slot,Quality>(Slot.class);
            quality.putAll(grades);
            if(p.grade==Quality.NONE)quality.remove(p.slot);
            else quality.put(p.slot,p.grade);
            return new Layout(tool,next,quality);
        }
        Quality grade(Slot slot){return grades.getOrDefault(slot,Quality.NONE);}
        int rate(Rule rule) {
            if(!matches(rule))return 0;
            int points=0;
            for(var part:rule.parts)points+=grade(part.slot).points;
            return rule.rate+Math.min(4,points);
        }
        boolean has(Part p){return slots.get(p.slot)==p.mat;}
        boolean matches(Rule r) {
            if(tool!=r.effect.tool)return false;
            for(var part:r.parts)if(!has(part))return false;
            return true;
        }
    }

    int countAvailable(java.util.function.Predicate<Material> registered) {
        var checked=new EnumMap<Material,Boolean>(Material.class);
        int total=0;
        for(var rule:rules)if(rule.parts.stream().allMatch(p->checked.computeIfAbsent(p.mat,registered::test)))total++;
        return total;
    }
    int chance(Layout layout,Job job) {
        int best=0;
        for(var r:rules)if(job.meets(r.effect))best=Math.max(best,layout.rate(r));
        return best;
    }
    int reduction(Layout layout,Effect source) {
        int best=0;
        for(var r:rules)if(r.effect==source && !source.tool)best=Math.max(best,layout.rate(r));
        return best;
    }
    record Worn(Map<Integer,Layout> armor) {
        Worn {
            armor=Map.copyOf(armor);
            armor.forEach((i,l)->require(i>=0 && i<4 && !l.tool(),"Not a worn armor piece"));
        }
        Worn replace(int slot,Layout part) {
            var next=new HashMap<>(armor);
            if(part==null)next.remove(slot);
            else next.put(slot,part);
            return new Worn(next);
        }
        int protection(Weaves table,Effect effect) {
            int best=0;
            for(var piece:armor.values())best=Math.max(best,table.reduction(piece,effect));
            return best;
        }
        String description(Weaves table) {
            var summary=new ArrayList<String>();
            for(var source:Effect.values())if(!source.tool) {
                int value=protection(table,source);
                if(value>0)summary.add(source.label+" "+value+"%");
            }
            return summary.isEmpty()?"无":String.join(" · ",summary);
        }
        String compare(Weaves table,Worn other) {
            var summary=new ArrayList<String>();
            for(var source:Effect.values())if(!source.tool) {
                int before=protection(table,source),after=other.protection(table,source);
                if(before!=after)summary.add(source.label+" "+before+"% → "+after+"%");
            }
            return summary.isEmpty()?"整身专长不变":String.join(" · ",summary);
        }
    }

    static int wear(int amount,int chance,int roll) {
        return amount>0 && chance>0 && chance<=MAX_WORK && roll>=0 && roll<chance ? amount-1 : amount;
    }
    static float damage(float amount,int reduction) {
        return amount>0 && Float.isFinite(amount) && reduction>0 && reduction<=MAX_GUARD ? amount*((100-reduction)/100f) : amount;
    }
}
