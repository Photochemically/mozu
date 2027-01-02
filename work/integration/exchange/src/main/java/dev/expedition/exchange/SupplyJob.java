package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

import static dev.expedition.exchange.Catalog.require;

/** A bookmark stores only an approved goal. Counts and access to a barrel are never saved. */
record SupplyJob(String scope,String extra,String track,boolean parts) {
    static final String KEY="ExpeditionSupplyGoal1";
    private static final Set<String> SCOPES=Set.of("all","fill","care","helmet","chestplate","leggings","boots");
    SupplyJob {
        if(scope.isEmpty()){
            require(extra.isEmpty() && !parts && Set.of("industry","arcana","both").contains(track),"Unknown study");
        }else{
            require(SCOPES.contains(scope) && Set.of("","eye","sight","both").contains(extra)
                    && (track.isEmpty() || Set.of("industry","arcana","both").contains(track) && !parts),"Unknown workshop target");
        }
    }
    static SupplyJob master(String track){return new SupplyJob("","",track,false);}
    static SupplyJob forge(String scope,String extra){return new SupplyJob(scope,extra,"",false);}
    SupplyJob study(){return study("both");}
    SupplyJob study(String branch){
        require(forge()&&!parts&&!branch.isEmpty(),"Study needs a workshop route");
        return new SupplyJob(scope,extra,branch,false);
    }
    SupplyJob components(boolean direct){return new SupplyJob(scope,extra,track,direct);}
    boolean forge(){return !scope.isEmpty();}
    boolean research(){return !track.isEmpty();}
    String path(){
        if(!forge())return "path master "+track;
        return "forge "+scope+(extra.isEmpty()?"":" "+extra)+(research()?" study"+(track.equals("both")?"":" "+track):"");
    }
    String command(){return path()+" source"+(parts?" parts":"");}
    String detail(){return path()+(forge()&&!research()?" routes":"");}
    String title(){
        if(!forge())return switch(track){
            case "industry" -> "星线与合金";
            case "arcana" -> "符石与秘宝";
            default -> "两路研习";
        };
        String name=switch(scope){
            case "all" -> "全套"; case "fill" -> "装备补缺"; case "care" -> "维修";
            case "helmet" -> "头盔"; case "chestplate" -> "胸甲"; case "leggings" -> "护腿"; default -> "靴子";
        };
        return name+switch(extra){
            case "eye" -> "＋超维之眼"; case "sight" -> "＋书架"; case "both" -> "＋超维之眼与书架"; default -> "";
        }+(research()?"＋"+master(track).title():parts?" · 现成件":" · 加工料");
    }
    CompoundTag write(UUID owner){
        var tag=new CompoundTag();
        tag.putUUID("Owner",owner);
        tag.putString("Scope",scope);
        tag.putString("Extra",extra);
        tag.putString("Track",track);
        tag.putBoolean("Parts",parts);
        return tag;
    }
    static SupplyJob read(CompoundTag root,UUID owner){
        if(root==null || !root.contains(KEY))return null;
        var tag=root.getCompound(KEY);
        var job=new SupplyJob(tag.getString("Scope"),tag.getString("Extra"),tag.getString("Track"),tag.getBoolean("Parts"));
        require(tag.equals(job.write(owner)),"Invalid supply bookmark");
        return job;
    }
}
