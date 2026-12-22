package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityPlan.Zone;
import static dev.expedition.bridge.city.CityRoom.State;

/** Admission only. No difficulty, player-count or attribute multiplier. */
public final class CityDanger {
    private CityDanger() {}
    public enum Mode { OFF, OBSERVE, ENFORCE }
    public enum Source {
        NATURAL, CAGE, SUMMON, EVENT, PATROL, STRUCTURE, TRANSFORM, MANUAL, OTHER, UNVERIFIED;
        boolean managed(){return switch(this){
            case NATURAL,CAGE,SUMMON,EVENT,PATROL -> true;
            default -> false;
        };}
        static Source of(String reason) {
            if(reason==null)return UNVERIFIED;
            return switch(reason) {
                case "NATURAL","APOTH_NATURAL","APOTH_MOUNT" -> NATURAL;
                case "SPAWNER" -> CAGE;
                case "MOB_SUMMONED","REINFORCEMENT","APOTH_SUPPORT","MUTANT_MINION","SLIME_SPLIT","INFESTED_BLOCK" -> SUMMON;
                case "EVENT" -> EVENT;
                case "PATROL" -> PATROL;
                case "CHUNK_GENERATION","STRUCTURE" -> STRUCTURE;
                case "BREEDING","CONVERSION","JOCKEY" -> TRANSFORM;
                case "SPAWN_EGG","DISPENSER","BUCKET","COMMAND","TRIGGERED" -> MANUAL;
                default -> OTHER;
            };
        }
    }
    public enum Band { OUTSIDE, QUIET, STREET, BUILDING, DEEP, LIT, SHELTER }
    static Band band(Zone zone,State state) {
        if(!zone.urban())return Band.OUTSIDE;
        if(state==State.LIVING)return Band.SHELTER;
        if(state==State.LIT)return Band.LIT;
        return switch(zone){
            case PARK,CITY_OPEN -> Band.QUIET;
            case CELLAR,RAIL,RUIN -> Band.DEEP;
            case BUILDING -> Band.BUILDING;
            default -> Band.STREET;
        };
    }
    public record Rules(Mode mode,int lit,int quiet,int street,int building,int deep,int district,
                        int natural,int cage,int summon,int event,int dimension) {
        public Rules {
            Objects.requireNonNull(mode);
            for(int n:new int[]{lit,quiet,street,building,deep,district,natural,cage,summon,event,dimension})
                if(n<1||n>512)throw new IllegalArgumentException("Invalid city limit");
        }
        static Rules defaults(){return new Rules(Mode.ENFORCE,2,3,5,7,9,22,8,4,4,5,56);}
        int local(Band band){return switch(band) {
            case LIT -> lit;
            case QUIET -> quiet;
            case STREET -> street;
            case BUILDING -> building;
            case DEEP -> deep;
            case SHELTER -> 0;
            case OUTSIDE -> -1;
        };}
        int burst(Source source){return switch(source){
            case NATURAL -> natural;
            case CAGE -> cage;
            case SUMMON -> summon;
            case EVENT,PATROL -> event;
            default -> -1;
        };}
    }
    public enum Reason { OFF, OUTSIDE, EXEMPT, PROTECTED, LOCAL, DISTRICT, SOURCE, DIMENSION, CAGE_ORIGIN, CAGE_DISTRICT, CAGE_TOTAL, MOD_NATURAL, ELITE, DISTRICT_ELITE, ROLE, SPECIALISTS, PASS }
    public record Count(int local,int district,int source,int dimension) {
        public Count {
            if(local<0||district<local||source<0||dimension<source)throw new IllegalArgumentException("Invalid pressure");
        }
        static final Count EMPTY=new Count(0,0,0,0);
    }
    public record Verdict(Band band,Reason reason,boolean deny,boolean wouldDeny) {}
    static Verdict decide(Rules rules,Band band,Source source,boolean exempt,Count count){
        Reason reason=rules.mode==Mode.OFF?Reason.OFF:
                band==Band.OUTSIDE?Reason.OUTSIDE:
                !source.managed()||exempt?Reason.EXEMPT:
                band==Band.SHELTER?Reason.PROTECTED:
                count.local>=rules.local(band)?Reason.LOCAL:
                count.district>=rules.district?Reason.DISTRICT:
                count.source>=rules.burst(source)?Reason.SOURCE:
                count.dimension>=rules.dimension?Reason.DIMENSION:Reason.PASS;
        boolean block=switch(reason){
            case PROTECTED,LOCAL,DISTRICT,SOURCE,DIMENSION -> true;
            default -> false;
        };
        return new Verdict(band,reason,block&&rules.mode==Mode.ENFORCE,block);
    }
}
