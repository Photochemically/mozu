package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityDanger.*;

/** One creature takes one population slot. Elite and combat role are filters,
 * not additional bodies or a second health/damage scaling system. */
final class CityFormation {
    private CityFormation(){}
    enum Role { FRONT, RANGED, BLAST, CONTROL, FLANK }
    record Unit(Role role,boolean elite) {
        static final Unit BASIC=new Unit(Role.FRONT,false);
        Unit {Objects.requireNonNull(role);}
    }
    static Role role(String id,boolean rangedWeapon) {
        return switch(id) {
            case "minecraft:creeper","mutantmonsters:creeper_minion","mutantmonsters:mutant_creeper" -> Role.BLAST;
            case "minecraft:witch","minecraft:evoker","minecraft:illusioner","minecraft:elder_guardian",
                 "born_in_chaos_v1:bonescaller","born_in_chaos_v1:bonescaller_not_despawn",
                 "born_in_chaos_v1:supreme_bonescaller","born_in_chaos_v1:supreme_bonescaller_not_despawn",
                 "born_in_chaos_v1:supreme_bonescaller_stage_2" -> Role.CONTROL;
            case "minecraft:spider","minecraft:cave_spider","minecraft:enderman","minecraft:vex",
                 "minecraft:phantom","minecraft:silverfish","minecraft:endermite","mutantmonsters:mutant_enderman" -> Role.FLANK;
            case "minecraft:blaze","minecraft:guardian","minecraft:ghast","minecraft:shulker",
                 "mutantmonsters:mutant_skeleton" -> Role.RANGED;
            default -> rangedWeapon?Role.RANGED:Role.FRONT;
        };
    }
    record Limits(int elite,int specialists,int ranged,int blast,int control,int flank) {
        Limits {
            for(int n:new int[]{elite,specialists,ranged,blast,control,flank})
                if(n<0||n>512)throw new IllegalArgumentException("Invalid formation cap");
        }
        int limit(Role role){
            return switch(role){
                case RANGED -> ranged;
                case BLAST -> blast;
                case CONTROL -> control;
                case FLANK -> flank;
                case FRONT -> throw new IllegalArgumentException("Front uses the common population limit");
            };
        }
    }
    record Policy(int districtElite,Map<Band,Limits> bands) {
        Policy {
            if(districtElite<0||districtElite>512||!bands.keySet().equals(defaultBands()))
                throw new IllegalArgumentException("Invalid city coverage");
            bands=Map.copyOf(bands);
        }
        static Set<Band> defaultBands(){return EnumSet.of(Band.LIT,Band.QUIET,Band.STREET,Band.BUILDING,Band.DEEP);}
        static Policy defaults(){
            return new Policy(3,Map.of(
                    Band.LIT,new Limits(0,1,1,0,0,1),
                    Band.QUIET,new Limits(1,1,1,1,0,1),
                    Band.STREET,new Limits(1,3,2,1,1,2),
                    Band.BUILDING,new Limits(1,4,2,1,1,2),
                    Band.DEEP,new Limits(2,5,3,2,2,3)));
        }
    }
    record Stock(int elite,int districtElite,int ranged,int blast,int control,int flank) {
        static final Stock EMPTY=new Stock(0,0,0,0,0,0);
        Stock {
            if(elite<0||districtElite<elite||ranged<0||blast<0||control<0||flank<0)
                throw new IllegalArgumentException("Invalid city census");
        }
        int specialists(){return ranged+blast+control+flank;}
        int of(Role role){
            return switch(role){
                case FRONT -> 0;
                case RANGED -> ranged;
                case BLAST -> blast;
                case CONTROL -> control;
                case FLANK -> flank;
            };
        }
        Stock include(Unit unit,boolean near){
            if(!unit.elite&&(!near||unit.role==Role.FRONT))return this;
            return new Stock(elite+(near&&unit.elite?1:0),districtElite+(unit.elite?1:0),
                    ranged+(near&&unit.role==Role.RANGED?1:0),blast+(near&&unit.role==Role.BLAST?1:0),
                    control+(near&&unit.role==Role.CONTROL?1:0),flank+(near&&unit.role==Role.FLANK?1:0));
        }
    }
    static Verdict check(Mode mode,Verdict base,Policy policy,Stock stock,Unit next,boolean forbiddenNatural) {
        if(base.reason()!=Reason.PASS)return base;
        var cap=policy.bands.get(base.band());
        var role=next.role;
        Reason stop=forbiddenNatural?Reason.MOD_NATURAL:
                next.elite&&stock.elite>=cap.elite?Reason.ELITE:
                next.elite&&stock.districtElite>=policy.districtElite?Reason.DISTRICT_ELITE:
                role!=Role.FRONT&&stock.of(role)>=cap.limit(role)?Reason.ROLE:
                role!=Role.FRONT&&stock.specialists()>=cap.specialists?Reason.SPECIALISTS:null;
        return stop==null?base:new Verdict(base.band(),stop,mode==Mode.ENFORCE,true);
    }
}
