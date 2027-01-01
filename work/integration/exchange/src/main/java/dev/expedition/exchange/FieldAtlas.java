package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import net.minecraft.nbt.*;
import static dev.expedition.exchange.Catalog.require;

/** A page can only describe a held chart, measurements already taken, or a closed personal trip. */
final class FieldAtlas {
    private FieldAtlas(){}
    static final String LEDGER="ExpeditionAtlas1";
    static final int MAX_POINTS=8, SIDE=128, BORDER=29_999_984;
    static int read(JsonElement data){
        var entries=Catalog.entries(data,"atlas");
        require(entries.size()==1,"Expected one atlas policy");
        var rule=entries.get(0).getAsJsonObject();
        Catalog.fields(rule,"points");
        return Catalog.integer(rule,"points",MAX_POINTS);
    }
    enum Lesson {
        TILES("接图","制图师"), RETURN("远征纪要","图书管理员");
        final String title,job;
        Lesson(String title,String job){this.title=title;this.job=job;}
    }
    static Set<Lesson> learned(CompoundTag root,UUID owner){
        require(root!=null,"Missing player ledger");
        var found=EnumSet.noneOf(Lesson.class);
        if(!root.contains(LEDGER))return found;
        var n=root.getCompound(LEDGER);
        require(n.hasUUID("Owner") && owner.equals(n.getUUID("Owner")) && n.contains("Skills",Tag.TAG_INT)
            && n.size()==2,"Invalid atlas ledger");
        int bits=n.getInt("Skills");
        require(bits>=1 && bits<=3,"Invalid lessons");
        if((bits&1)!=0)found.add(Lesson.TILES);
        if((bits&2)!=0)found.add(Lesson.RETURN);
        return found;
    }
    static boolean learn(CompoundTag root,UUID owner,Lesson skill){
        var found=learned(root,owner);
        if(!found.add(skill))return false;
        var n=new CompoundTag();
        n.putUUID("Owner",owner);
        n.putInt("Skills",(found.contains(Lesson.TILES)?1:0)+(found.contains(Lesson.RETURN)?2:0));
        root.put(LEDGER,n);
        return true;
    }
    record Point(int x,int z){
        boolean valid(){return Math.abs((long)x)<=BORDER && Math.abs((long)z)<=BORDER;}
        String line(){return x+", "+z;}
    }
    record Sheet(String dimension,int id,int x,int z,int scale,boolean locked){
        Sheet {
            require(id>=0 && !dimension.isEmpty() && dimension.length()<=128 && scale>=0 && scale<=4
                && new Point(x,z).valid(),"Invalid chart");
        }
        int width(){return SIDE<<scale;}
        int west(){return x-width()/2;}
        int north(){return z-width()/2;}
        boolean contains(Point p){
            return p.valid() && p.x>=west() && p.x<west()+width() && p.z>=north() && p.z<north()+width();
        }
        int quadrant(Point p){
            require(contains(p),"Outside map");
            return (p.x<x?0:1)+(p.z<z?0:2);
        }
        boolean aligned(){
            return Math.floorMod(west()+64,width())==0 && Math.floorMod(north()+64,width())==0;
        }
        List<String> adjacent(){
            if(!aligned())return List.of();
            var rows=new ArrayList<String>();
            for(int i=0;i<4;i++){
                var p=new Point(x+new int[]{0,1,0,-1}[i]*width(),z+new int[]{-1,0,1,0}[i]*width());
                if(p.valid())rows.add(List.of("北","东","南","西").get(i)+" "+p.line());
            }
            return List.copyOf(rows);
        }
    }
    // Relative to the main hand. A clone shares a map id, two separately drawn sheets merely overlap.
    static String join(Sheet main,Sheet other){
        require(main.dimension.equals(other.dimension),"Different map dimensions");
        if(main.id==other.id)return "两张地图共用同一份图面，不能拼成两格。";
        if(main.scale!=other.scale)return "比例不同，请换同一缩放等级的地图。";
        if(!main.aligned() || !other.aligned())return "图心偏离标准网格，暂不推算接缝。";
        int dx=(other.x-main.x)/main.width(), dz=(other.z-main.z)/main.width();
        if(dx==0 && dz==0)return "图号不同，覆盖范围相同。可比较两次测绘。";
        String side=(dx==0?"":(dx<0?"西":"东")+Math.abs(dx)+" 格")+
            (dz==0?"":(dz<0?"北":"南")+Math.abs(dz)+" 格");
        return "副手图相对主手图 · "+side+"（每格一幅）。"+
            (Math.abs(dx)+Math.abs(dz)==1?"两图可以直接接边。":"两图不共边。");
    }
    static String copies(int generation,int blanks){
        require(blanks>=0,"Invalid stock");
        if(generation<0 || generation>2)return "无法辨认抄本代数。";
        if(generation==2)return "副本的副本不能再抄录。";
        return (generation==0?"原作":"原作的副本")+" · 若签名有效，工作台本批最多抄 "+Math.min(8,blanks)+
            " 本，原件保留。"+(generation==1?"这批副本不能再抄。":"");
    }
    static final List<String> REGIONS=List.of("西北","东北","西南","东南");
    // The low two bits are shade. MapColor.NONE (including shaded transparency) has no surveyed pigment.
    record Coverage(int total,List<Integer> counts){
        int percent(){return total*100/(SIDE*SIDE);}
        List<String> quiet(){
            int min=Collections.min(counts);
            var names=new ArrayList<String>();
            if(min<4096)for(int i=0;i<4;i++)if(counts.get(i)==min)names.add(REGIONS.get(i));
            return names;
        }
        String split(int from){
            return REGIONS.get(from)+" "+counts.get(from)*100/4096+"%  "+REGIONS.get(from+1)+" "+counts.get(from+1)*100/4096+"%";
        }
    }
    static Coverage coverage(byte[] pixels){
        require(pixels!=null && pixels.length==SIDE*SIDE,"Invalid chart size");
        int[] n=new int[4];
        for(int i=0;i<pixels.length;i++)if((pixels[i]&252)!=0)n[(i%SIDE>=64?1:0)+(i>=8192?2:0)]++;
        return new Coverage(n[0]+n[1]+n[2]+n[3],List.of(n[0],n[1],n[2],n[3]));
    }

    // Native IE outer x/z are hidden vein centres. Never read them, parse hint JSON or call getVeinData.
    // A repeated measurement printed by two entries is one site. Only count positions inside this sheet.
    static List<Point> samples(CompoundTag tag,Sheet sheet){
        if(tag==null || !tag.contains("veinData"))return List.of();
        var groups=compounds(tag,"veinData",128);
        var sites=new LinkedHashSet<Point>();
        int budget=512;
        for(int i=0;i<groups.size();i++){
            var group=groups.getCompound(i);
            if(!sheet.dimension.equals(group.getString("dimension")))continue;
            var data=compounds(group,"data",budget);
            budget-=data.size();
            for(int j=0;j<data.size();j++){
                var row=data.getCompound(j);
                if(!row.contains("x",Tag.TAG_INT) || !row.contains("z",Tag.TAG_INT) ||
                        !row.contains("hint",Tag.TAG_STRING))continue;
                var point=new Point(row.getInt("x"),row.getInt("z"));
                if(sheet.contains(point))sites.add(point);
            }
        }
        return List.copyOf(sites);
    }
    private static ListTag compounds(CompoundTag tag,String name,int cap){
        if(!(tag.get(name) instanceof ListTag rows) || rows.size()>cap ||
                !rows.isEmpty() && rows.getElementType()!=Tag.TAG_COMPOUND)throw new IllegalArgumentException("Invalid field notes");
        return rows;
    }
    static boolean blank(CompoundTag tag){return tag==null || tag.isEmpty();}
    static boolean ordinary(CompoundTag tag){
        if(tag!=null && tag.contains("display")){
            if(!tag.contains("display",Tag.TAG_COMPOUND))return false;
            var display=tag.getCompound("display");
            if(!display.isEmpty() && (display.size()!=1 || !display.contains("Name",Tag.TAG_STRING)))return false;
        }
        return tag!=null && tag.contains("map",Tag.TAG_INT) && tag.getInt("map")>=0
            && tag.getAllKeys().stream().allMatch(key->key.equals("map") || key.equals("display"));
    }
    static List<String> chart(Sheet sheet,Coverage c,boolean learned,List<Point> points,int limit){
        require(c.total>0 && limit>=1 && limit<=MAX_POINTS,"Empty sheet or invalid limit");
        var pages=new ArrayList<String>();
        String place=switch(sheet.dimension){
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> "异界";
        };
        pages.add("测绘手记  #"+sheet.id+"\n"+place+"\n"+(sheet.locked?"已锁定":"可续绘")+"  1:"+(1<<sheet.scale)+
            "\n图心 X, Z\n"+new Point(sheet.x,sheet.z).line()+"\n\n图面着色 "+c.percent()+"%\n"+c.split(0)+"\n"+c.split(2));
        var adjacent=learned?sheet.adjacent():List.<String>of();
        if(!adjacent.isEmpty())pages.add("接图索引 · 同比例\n相邻图心 X, Z\n\n"+
            String.join("\n",adjacent)+"\n\n在图心开新图，\n再扩至同一级。");
        if(!points.isEmpty()){
            var lines=new ArrayList<String>();
            lines.add("实测点 X, Z");
            lines.add("摘录 "+Math.min(points.size(),limit)+" / "+points.size()+" 处");
            for(var pt:points.subList(0,Math.min(points.size(),limit))){
                require(sheet.contains(pt),"Out of sheet");
                lines.add(pt.line());
            }
            lines.add("仅记取样处。");
            pages.add(String.join("\n",lines));
        }
        return List.copyOf(pages);
    }
    static List<String> report(JourneyBook trip,TravelReport report){
        require(trip.end()!=null,"Open journey");
        String summary="远征纪要\n"+trip.mode().title+" · "+(trip.extended()?"长途":"短途")+"\n\n行粮 "+trip.mealsUsed()+
            "\n药水 "+trip.potionsUsed()+"\n显迹粉 "+trip.powdersUsed()+"\n途中倒下 "+Math.max(0,trip.end().deaths()-trip.start().deaths())+" 次";
        if(report==null)return List.of(summary);
        var notes=new ArrayList<String>();
        notes.add("收队时的见闻");
        notes.add(report.headline().replace(" · ","\n"));
        return List.of(summary,String.join("\n",notes));
    }

    enum Kind {DRAFT,SURVEY,REPORT}
    record Draft(Kind kind,String dimension,String source,List<String> pages){
        Draft {
            pages=List.copyOf(pages);
            require(!pages.isEmpty() && pages.size()<=3 && pages.stream().allMatch(s->!s.isBlank() && s.length()<=240
                && s.lines().count()<=13),"Invalid draft");
        }
        CompoundTag manuscript(){
            var result=new CompoundTag();
            var content=new ListTag();
            for(String page:pages)content.add(StringTag.valueOf(page));
            result.put("pages",content);
            return result;
        }
    }
    // No stack or world references. A stale click may neither apply a newer draft nor take its place.
    static final class Pending {
        record Entry(UUID nonce,long until,Draft draft){}
        private final Map<UUID,Entry> active=new HashMap<>();
        UUID preview(UUID owner,long now,Draft draft){
            UUID nonce=UUID.randomUUID();
            active.put(owner,new Entry(nonce,now+60_000L,draft));
            return nonce;
        }
        Draft claim(UUID owner,long now,UUID nonce){
            var entry=active.get(owner);
            if(entry==null || !entry.nonce.equals(nonce))return null;
            active.remove(owner);
            return now<entry.until?entry.draft:null;
        }
        void forget(UUID owner){active.remove(owner);}
        void reset(){active.clear();}
    }
}
