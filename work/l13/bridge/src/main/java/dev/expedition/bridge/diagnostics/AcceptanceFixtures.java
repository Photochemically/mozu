package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Engineering cases, NOT the production catalog or approved difficulty assignments. */
public final class AcceptanceFixtures {
    public static final long DEFAULT_SEED=20261104L;
    /** B3 frozen sample, independent of the packaged encounter budgets. */
    public static final EncounterBudget.Config CAMP_BUDGET_SAMPLE=new EncounterBudget.Config(10,Map.of(
            "melee",new EncounterBudget.Role("melee",1,3,6,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))));
    public record Fixture(String id,NaturalEntryPlan.Type door,DungeonCatalog.Choice choice,int minimumPocketHeight,String purpose) {
        public long defaultSeed() {
            return switch(id) {
                // (0,0), constant height. The rotation draw is followed by ticket 5 of 7 (descent).
                case "mining_1","mining_2","mining_3","mining_4","mining_5" -> 20261224L;
                case "recheck_abbey_electrician" -> 8327802557136489818L;
                case "recheck_pub_grave" -> 20263778L; // first memorial roll 0, still requires eligible land and budget
                case "loot_house_i" -> 20261104L;
                case "loot_fort_ii" -> 20261105L;
                case "loot_towers_iii" -> 20261107L;
                case "monastery_plain_iv","monastery_mech_iv" -> 20266816L;
                case "pub_iv" -> 20261106L;
                case "monastery_guard_pair_iv" -> 20266881L;
                case "monastery_guard_trio_iv" -> 20267168L;
                case "camp_symbiosis_iii","camp_adaptation_iii" -> 20260000L;
                case "camp_siamese_iii" -> 20261001L;
                case "camp_phantom_iii" -> 20261002L;
                case "camp_mutant_zombie_iv" -> 20261003L;
                case "camp_mutant_skeleton_iv" -> 20261004L;
                case "camp_nightmare_iii" -> 20261011L;
                case "camp_spirit_iii" -> 20261012L;
                case "camp_mutant_enderman_iv" -> 20261013L;
                case "camp_mutant_pair_iv" -> 20261014L;
                case "camp_demoman_iii" -> 20261021L;
                case "camp_demoman_iv" -> 20261022L;
                case "camp_firelight_iii" -> 20261023L;
                case "camp_firelight_iv" -> 20261024L;
                case "camp_mutant_creeper_iv" -> 20261025L;
                case "camp_mutant_creeper_pair_iv" -> 20261026L;
                case "camp_siamese_iv" -> 20261005L;
                case "camp_phantom_iv" -> 20261006L;
                default -> DEFAULT_SEED;
            };
        }
        PortalRecord roofRecord(PortalRecord.Site entrance,NaturalEntryPlan.Candidate proposal) {
            if(!entrance.dimension().equals(SourceDimensions.OVERWORLD)||!entrance.dimension().equals(proposal.dimension())
                    ||entrance.x()!=proposal.x()||entrance.z()!=proposal.z()||door!=proposal.type()||this!=rooftop(door))
                throw new IllegalArgumentException("楼顶验收门不匹配");
            var record=new PortalRecord(proposal.id(),door,door.tier,entrance,proposal.contentSeed());
            if(choice!=null)record.selectContent(choice);
            return record;
        }
        public PortalRecord record(PortalRecord.Site entrance,long seed) {
            if(!SourceDimensions.isManagedEntrance(entrance.dimension()))
                throw new IllegalArgumentException("验收门仅供主世界、下界或末地");
            if(door==NaturalEntryPlan.Type.CHERRY && !SourceDimensions.OVERWORLD.equals(entrance.dimension()))
                throw new IllegalArgumentException("樱花门仅在主世界测试");
            if(!door.allowedIn(entrance.dimension()))
                throw new IllegalArgumentException(door==NaturalEntryPlan.Type.EMBER?"余烬门仅供下界验收":"回响门仅供末地外岛验收");
            var key="expedition-acceptance-v1|"+id+"|"+entrance.key()+"|"+seed;
            var record=new PortalRecord(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),door,door.tier,entrance,seed);
            if(choice!=null)record.selectContent(choice);
            return record;
        }
    }
    private static final MechanicRegistry BUNDLED=loadMechanics();
    /** Fixed-seed gates for the second mechanic batch (symbiosis and adaptation), same idea as
     * the first-batch comparison gates: the structure stays the production merchant camp entry,
     * the tier runs a frozen encounter roster under the acceptance namespace. */
    private static final EncounterBudget.Config CAMP_SYMBIOSIS=new EncounterBudget.Config(14,Map.of(
            "melee",new EncounterBudget.Role("melee",1,2,6,List.of("minecraft:zombie"))),
            1,null,List.of("symbiosis"),1);
    private static final EncounterBudget.Config CAMP_ADAPTATION=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",1,2,5,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,1,2,List.of("minecraft:skeleton"))),
            1,null,List.of("adaptation"),1);
    /**
     * P1 special-mob frozen rosters (SPECIAL_MOB_COMPAT.md). Role costs price the native
     * family bodies: the siamese twin and the phantom copy pair cost two extra points over a
     * plain melee member (the split/copy premium), and the two mutants are priced as heavy
     * elites whose native abilities occupy both mechanic slots. These are engineering cases,
     * not production weights.
     */
    private static final EncounterBudget.Config CAMP_SIAMESE=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of("born_in_chaos_v1:siamese_skeletons")),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    private static final EncounterBudget.Config CAMP_PHANTOM=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of("born_in_chaos_v1:phantom_creeper")),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    // P2 frozen rosters (SPECIAL_MOB_COMPAT.md): the two spirits are daylight-vanish melee
    // members priced at three points, the mutant enderman is a nine-point heavy elite whose
    // teleport mobility and clone summons occupy both native slots.
    private static final EncounterBudget.Config CAMP_NIGHTMARE=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of("born_in_chaos_v1:nightmare_stalker")),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    private static final EncounterBudget.Config CAMP_SPIRIT=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of("born_in_chaos_v1:restless_spirit")),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    private static final EncounterBudget.Config CAMP_MUTANT_ENDERMAN=new EncounterBudget.Config(17,Map.of(
            "elite",new EncounterBudget.Role("elite",9,2,1,List.of("mutantmonsters:mutant_enderman")),
            "melee",new EncounterBudget.Role("melee",1,3,4,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))),
            1,"elite",List.of(),null,0,1);
    // Two independently capped roots and two ordinary candidates competing for paid armor.
    private static final EncounterBudget.Config CAMP_MUTANT_PAIR=new EncounterBudget.Config(24,Map.of(
            "elite",new EncounterBudget.Role("elite",9,2,2,List.of(SpecialMobCompat.MUTANT_ENDERMAN)),
            "melee",new EncounterBudget.Role("melee",1,1,2,List.of("minecraft:zombie"))),
            1,"elite",List.of("armor","guard"),1);
    // P3 frozen rosters (SPECIAL_MOB_COMPAT.md): the demoman and the firelight are three-point
    // melee members with one counted native ability each (hurt-triggered self-detonation /
    // death-fire write); the mutant creeper is a nine-point heavy elite whose jump and death
    // explosions plus combat minions occupy both native slots. Engineering cases only.
    private static final EncounterBudget.Config CAMP_DEMOMAN=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of(SpecialMobCompat.SKELETON_DEMOMAN)),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    private static final EncounterBudget.Config CAMP_FIRELIGHT=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",3,2,2,List.of(SpecialMobCompat.FIRELIGHT)),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,"melee");
    private static final EncounterBudget.Config CAMP_MUTANT_CREEPER=new EncounterBudget.Config(17,Map.of(
            "elite",new EncounterBudget.Role("elite",9,2,1,List.of(SpecialMobCompat.MUTANT_CREEPER)),
            "melee",new EncounterBudget.Role("melee",1,3,4,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))),
            1,"elite",List.of(),null,0,1);
    private static final EncounterBudget.Config CAMP_MUTANT_CREEPER_PAIR=new EncounterBudget.Config(24,Map.of(
            "elite",new EncounterBudget.Role("elite",9,2,2,List.of(SpecialMobCompat.MUTANT_CREEPER)),
            "melee",new EncounterBudget.Role("melee",1,1,2,List.of("minecraft:zombie"))),
            1,"elite",List.of("armor","guard"),1);
    // Identical paid draw for all four. The native floor leaves one slot for a split
    // elite and none for a mutant. Reserve support still costs exactly 1 + 2.
    private static EncounterBudget.Config specialElite(String mob) {
        int price=SpecialMobCompat.minimumCost("elite",mob);
        return new EncounterBudget.Config(price+10,Map.of(
                "elite",new EncounterBudget.Role("elite",price,2,1,List.of(mob)),
                "melee",new EncounterBudget.Role("melee",1,3,4,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))),
                1,"elite",List.of("armor"),1,0,1);
    }
    private static MechanicRegistry loadMechanics() {
        try(var in=AcceptanceFixtures.class.getResourceAsStream("/data/expedition_bridge/expedition_dungeons/mechanics.json")) {
            return MechanicRegistry.read(JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in),StandardCharsets.UTF_8)).getAsJsonObject());
        } catch(java.io.IOException failure){throw new IllegalStateException("Cannot read fixture mechanics",failure);}
    }
    private static final EncounterBudget.Config CAMP_MECH=new EncounterBudget.Config(12,Map.of(
            "melee",new EncounterBudget.Role("melee",1,2,5,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,2,3,List.of("minecraft:skeleton"))),
            1,null,List.of("armor","tough"),6);
    private static final EncounterBudget.Config MONASTERY_MECH=new EncounterBudget.Config(18,Map.of(
            "melee",new EncounterBudget.Role("melee",1,2,4,List.of("minecraft:zombie")),
            "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton")),
            "elite",new EncounterBudget.Role("elite",3,1,2,List.of("born_in_chaos_v1:zombie_bruiser"))),
            1,"elite",List.of("armor","tough","frenzy","guard","strong"),8);
    private static EncounterBudget.Config plain(EncounterBudget.Config c) {
        return new EncounterBudget.Config(c.budget(),c.roles(),c.retainedCost(),c.leadRole());
    }
    private static Fixture tower(ApoTowerPilot tower,String description) {
        return new Fixture(tower.gate,NaturalEntryPlan.Type.WARPED,new DungeonCatalog.Choice(4,tower.spec()),256,
                "神化 · "+description+"，四处宝石展示框与原箱");
    }
    /** Exercise the exact versioned choices without enabling a random catalog or suppressing natural starts. */
    private static List<Fixture> siteCases() {
        var result=new ArrayList<Fixture>();
        var doors=List.of(NaturalEntryPlan.Type.CHERRY,NaturalEntryPlan.Type.OAK,NaturalEntryPlan.Type.DARK_OAK,
                NaturalEntryPlan.Type.WARPED,NaturalEntryPlan.Type.CRIMSON);
        for(var route:TowerRoutes.values())if(ExternalSiteBatch.includes(route,true)||route==TowerRoutes.HOUNDS) {
            var spec=ExternalSiteBatch.spec(route,!ExternalSiteBatch.includes(route),route==TowerRoutes.HOUNDS);
            for(var door:doors) {
                var choice=new DungeonCatalog.Choice(door.tier,spec).pin(BUNDLED);
                result.add(new Fixture("site_"+route.name().toLowerCase(Locale.ROOT)+"_"+door.tier,door,choice,256,
                        "扩展候选对照 · "+spec.target()+" · "+door.tier+" 级，核对居民、分区与战斗预算"));
            }
        }
        for(var door:doors){
            result.add(new Fixture("pumpkin_"+door.tier,door,
                    new DungeonCatalog.Choice(door.tier,ExternalSiteBatch.pumpkin()).pin(BUNDLED),256,
                    "地狱南瓜 · "+door.tier+" 级，"+(door.tier==5?"真人触发爵士或领主，核对仆从与终态":"核对守卫和封存祭坛")));
            result.add(new Fixture("kayra_"+door.tier,door,
                    new DungeonCatalog.Choice(door.tier,KayraSite.spec()).pin(BUNDLED),512,
                    "凯拉要塞 · "+door.tier+" 级，核对跨层梯井、驻军、原笼和整栋回收"));
            for(var ship:SkySite.values())result.add(new Fixture("sky_"+ship.name+"_"+door.tier,door,
                    new DungeonCatalog.Choice(door.tier,ship.spec()),256,
                    "空中舰船 "+ship.name+" · "+door.tier+" 级，核对登船、跨层、撤离、骑乘和货舱"));
            result.add(new Fixture("aviary_"+door.tier,door,new DungeonCatalog.Choice(door.tier,AviarySite.spec()),256,
                    "云端鸟舍 · "+door.tier+" 级，核对天井、廊桥、笼群、水晶与四层出口"));
            result.add(new Fixture("mining_"+door.tier,door,new DungeonCatalog.Choice(door.tier,MiningSite.spec()),256,
                    "地下矿井 · "+door.tier+" 级，核对矿轨、跨层通路、运输矿车、骨笼和整栋收益"));
            result.add(new Fixture("foundry_"+door.tier,door,new DungeonCatalog.Choice(door.tier,FoundrySite.spec()),256,
                    "地下铸造厂 · "+door.tier+" 级，核对双层三出口、熔岩、梯井、刷怪笼和原料配额"));
            var choice=new DungeonCatalog.Choice(door.tier,ExternalSiteBatch.dark()).pin(BUNDLED);
            result.add(new Fixture("site_dark_"+door.tier,door,choice,256,"黑暗塔 · "+door.tier+" 级，核对楼层常驻、八笼、召唤和整栋费用"));
        }
        for(var site:FleetSite.values())for(var door:doors){
            var choice=new DungeonCatalog.Choice(door.tier,ExternalSiteBatch.fleet(site)).pin(BUNDLED);
            result.add(new Fixture(site.gate+"_"+door.tier,door,choice,256,
                    "瞭望塔与船队 · "+site.target+" · "+door.tier+" 级，核对原笼、驻军、通路及整栋账本"));
        }
        for(String job:FieldEdition.JOBS)result.add(field("small_prairie_house",doors.get(0),job,"field_"+job));
        // The inn is not in the cherry pool. Freeze the tier-I unstable outcome, without a career annex.
        result.add(field("merchant_campsite",doors.get(0),"engineer","resident_camp"));
        result.add(field("monastery",doors.get(0),"machinist","resident_abbey"));
        // Fresh identities for the failed natural entrance and a separate positive ground control.
        result.add(field("monastery",doors.get(0),"electrician","recheck_abbey_electrician"));
        result.add(field("greenwood_pub",doors.get(1),FieldEdition.VERSION,"recheck_pub_grave"));
        var inn=field("greenwood_pub",doors.get(0),FieldEdition.VERSION,"resident_pub");
        result.add(new Fixture(inn.id(),NaturalEntryPlan.Type.UNSTABLE,inn.choice(),256,"酒馆 I · 不稳定门，核对原居民及其岗位"));
        result.add(field("merchant_campsite",doors.get(1),FieldEdition.VERSION,"resident_camp_ii"));
        result.add(field("monastery",doors.get(1),FieldEdition.VERSION,"resident_abbey_ii"));
        result.add(field("greenwood_pub",doors.get(1),FieldEdition.VERSION,"resident_pub_ii"));
        for(String name:List.of("merchant_campsite","monastery","greenwood_pub","infested_temple","plague_asylum",
                "ceryneian_hind","shiraz_palace","thornborn_towers"))
            for(var door:doors)if(FieldGarrison.forMap("dungeons_arise:"+name,door.tier)!=null)
                result.add(field(name,door,FieldEdition.VERSION,"field_"+name+"_"+door.tier));
        return List.copyOf(result);
    }
    private static Fixture field(String name,NaturalEntryPlan.Type type,String field,String id){
        var spec=wdaCatalogEntry(id,type,type.tier,name,"").choice().content();
        var choice=new DungeonCatalog.Choice(type.tier,spec,null,field).pin(BUNDLED);
        String purpose=id.startsWith("resident_")?"原居民和岗位 · "+name+" · "+type.tier+" 级":
                choice.hasHouse()?"樱花职业房 · "+field:"分区驻军 · "+name+" · "+type.tier+" 级";
        return new Fixture(id,type,choice,name.equals("infested_temple")||name.equals("thornborn_towers")?512:256,purpose);
    }
    private static final List<Fixture> SITE_CASES=siteCases();
    public static List<Fixture> withSiteCases(){
        return java.util.stream.Stream.concat(all().stream(),SITE_CASES.stream()).toList();
    }

    private static final List<Fixture> ALL=List.of(
            tower(ApoTowerPilot.SPRUCE,"云杉塔"),
            tower(ApoTowerPilot.LEAF,"藤蔓塔"),
            tower(ApoTowerPilot.MAIN,"石砖塔，注意陷阱箱"),
            tower(ApoTowerPilot.SAND,"砂岩塔，注意陷阱箱"),
            new Fixture(BicPilot.CARAVAN.gate,NaturalEntryPlan.Type.CHERRY,new DungeonCatalog.Choice(1,BicPilot.CARAVAN.spec()),256,
                    "Born in Chaos · 平原马戏商队，原生小丑、两匹僵尸马、熊猫、两只战利品箱及返回"),
            new Fixture(BicPilot.HOUNDS.gate,NaturalEntryPlan.Type.DARK_OAK,new DungeonCatalog.Choice(3,BicPilot.HOUNDS.spec()),256,
                    "猎犬丘，三只常驻猎犬、原生猎犬笼及砂岩遮光回廊"),
            new Fixture(BicPilot.LOOKOUT.gate,NaturalEntryPlan.Type.WARPED,new DungeonCatalog.Choice(4,BicPilot.LOOKOUT.spec()),256,
                    "Born in Chaos · 平原瞭望塔，螺旋楼梯、三处刷怪笼、五箱、四只预置怪及返回"),
            new Fixture(BicPilot.FIREWELL.gate,NaturalEntryPlan.Type.WARPED,new DungeonCatalog.Choice(4,BicPilot.FIREWELL.spec()),256,
                    "Born in Chaos · 火井，三只常驻萤火、八格岩浆源、井壁暗箱与干燥外环"),
            new Fixture(BicPilot.PUMPKIN.gate,NaturalEntryPlan.Type.CRIMSON,new DungeonCatalog.Choice(5,BicPilot.PUMPKIN.spec()),256,
                    "地狱南瓜，手挖或机械手召爵士，转化药剂召领主。每扇门仅选一路，阶段与奖励待专项验证"),
            new Fixture(BicPilot.DARK_TOWER.gate,NaturalEntryPlan.Type.CRIMSON,new DungeonCatalog.Choice(5,BicPilot.DARK_TOWER.spec()),256,
                    "Born in Chaos · 平原黑暗塔，螺旋楼梯、八处刷怪笼、九箱及高阶唤骨者两阶段"),
            nativeRoom("cherry_native",NaturalEntryPlan.Type.CHERRY,1,"dungeon/cage_monolithless","小房间、原生宝箱与重入"),
            wda("oak_camp",NaturalEntryPlan.Type.OAK,"merchant_campsite",1,256,96,16,IslandPlan.Surface.GRASS,"小型拼图、实体与原战利品"),
            nativeRoom("dark_oak_exits",NaturalEntryPlan.Type.DARK_OAK,3,"dungeon/chain_t","原生三裂隙统一返回"),
            wda("warped_windmill",NaturalEntryPlan.Type.WARPED,"illager_windmill",2,256,96,24,IslandPlan.Surface.GRASS,"多片段建筑、草地岛屿与双出口"),
            wda("crimson_keep",NaturalEntryPlan.Type.CRIMSON,"keep_kayra",4,512,65,32,IslandPlan.Surface.ROCK,"超高完整建筑、岩岛与首次生成负载"),
            new Fixture("gold_reward",NaturalEntryPlan.Type.GOLD,null,256,"专用原生奖励房、多人离开与关闭"),
            nativeRoom("bamboo_unstable",NaturalEntryPlan.Type.UNSTABLE,3,"dungeon/chain_t","竹门外观、固定测试等级III与多人关闭"),
            nativeRoom("jungle_riddle",NaturalEntryPlan.Type.DARK_OAK,3,"dungeon/jungle_riddle_fixed","42 黏性活塞谜题房、机械档案验证与受信任运动"),
            nativeRoom("telecom_lab",NaturalEntryPlan.Type.OAK,2,"lab/telecommunication","48 活塞/观察者/校音传感器通信机关、四裂隙与内部连接"),
            wdaCatalogEntry("camp_i",NaturalEntryPlan.Type.CHERRY,1,"merchant_campsite","I级对照：本轮候选配置、原友好/中立NPC、地图箱与通路"),
            wdaCatalogEntry("camp_ii",NaturalEntryPlan.Type.OAK,2,"merchant_campsite","II级对照：同结构种子下NPC被替代为核对位置的僵尸"),
            wdaCatalogEntry("camp_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite","III级对照：同种子营地补远程/小队混合替代（僵尸+骷髅），I/II 样例不变"),
            wdaCatalogEntry("monastery_ii",NaturalEntryPlan.Type.OAK,2,"monastery","复用验证：修道院II级沿用已验收僵尸替代规则（村民/铁傀儡位），I级保留原NPC"),
            fortSites(),
            wdaCatalogEntry("ember_fort",NaturalEntryPlan.Type.EMBER,3,"illager_fort","下界余烬门、四态渐亮与返回下界"),
            wdaCatalogEntry("echo_towers",NaturalEntryPlan.Type.ECHO,4,"bandit_towers","末地外岛回响门、开眼特效与返回末地"),
            wdaCatalogEntry("loot_house_i",NaturalEntryPlan.Type.CHERRY,1,"mushroom_house","缺表核对：蘑菇屋底层 3 的单箱与木桶"),
            wdaCatalogEntry("loot_fort_ii",NaturalEntryPlan.Type.OAK,2,"illager_fort","缺表核对：灾厄堡垒原木桶和通路"),
            wdaCatalogEntry("loot_towers_iii",NaturalEntryPlan.Type.DARK_OAK,3,"bandit_towers","缺表核对：强盗塔原箱桶及跨层通路"),
            wdaCatalogEntry("camp_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite","营地 IV 正式预算，精英领队与远近组合"),
            wdaCatalogEntry("camp_v",NaturalEntryPlan.Type.CRIMSON,5,"merchant_campsite","营地 V 正式预算，首领优先、护卫和预置敌人折减"),
            wdaCatalogEntry("monastery_iii",NaturalEntryPlan.Type.DARK_OAK,3,"monastery","修道院 III 正式预算，近战、远程与机动"),
            wdaCatalogEntry("monastery_iv",NaturalEntryPlan.Type.WARPED,4,"monastery","修道院 IV 正式预算，劫徒领队与召唤额度"),
            wdaCatalogEntry("monastery_v",NaturalEntryPlan.Type.CRIMSON,5,"monastery","修道院 V 正式预算，核对首领、预算护卫与召唤额度"),
            wdaCatalogEntry("hind_iv",NaturalEntryPlan.Type.WARPED,4,"ceryneian_hind","大型遗骸 IV 分三处驻守，核对双精英与一波援军"),
            wdaCatalogEntry("hind_v",NaturalEntryPlan.Type.CRIMSON,5,"ceryneian_hind","大型遗骸 V 分三处驻守，首领与两波援军"),
            wdaCatalogEntry("material_palace_ii",NaturalEntryPlan.Type.OAK,2,"shiraz_palace","宫殿 II 实放矿块与低阶材料替换"),
            wdaCatalogEntry("material_nest_ii",NaturalEntryPlan.Type.OAK,2,"mechanical_nest","机械巢穴 II 实放方块与展示框分级对照"),
            wdaCatalogEntry("display_bath_ii",NaturalEntryPlan.Type.OAK,2,"bathhouse","浴场 II 低阶展示框、盔甲架与整栋扣账"),
            wdaCatalogEntry("display_bath_v",NaturalEntryPlan.Type.CRIMSON,5,"bathhouse","浴场 V 展示物与箱表稀有份额共用"),
            wdaCatalogEntry("material_nest_iv",NaturalEntryPlan.Type.WARPED,4,"mechanical_nest","机械巢穴 IV 结构与箱表共用整栋余额"),
            wdaCatalogEntry("palace_iv",NaturalEntryPlan.Type.WARPED,4,"shiraz_palace","巨型宫殿 IV 分四处驻守，保留原刷怪笼"),
            wdaCatalogEntry("palace_v",NaturalEntryPlan.Type.CRIMSON,5,"shiraz_palace","巨型宫殿 V 分四处驻守，核对首领与原生压力"),
            wdaCatalogEntry("infested_iv",NaturalEntryPlan.Type.WARPED,4,"infested_temple","感染神殿 IV 分四层驻守，蜘蛛与洞穴蜘蛛机动，核对双精英与一波援军"),
            wdaCatalogEntry("infested_v",NaturalEntryPlan.Type.CRIMSON,5,"infested_temple","感染神殿 V 分四层驻守，首领、机动名册与原生刷怪叠加"),
            wdaCatalogEntry("plague_ii",NaturalEntryPlan.Type.OAK,2,"plague_asylum","B4 同种子瘟疫收容所 II，核对原生药水箱和低阶材料限制"),
            wdaCatalogEntry("plague_iii",NaturalEntryPlan.Type.DARK_OAK,3,"plague_asylum","B4 同种子瘟疫收容所 III，核对成长组机会、份额与重载"),
            wdaCatalogEntry("plague_iv",NaturalEntryPlan.Type.WARPED,4,"plague_asylum","瘟疫收容所 IV 按已拼装房间分区驻守，重装精英与狭窄走廊压力"),
            wdaCatalogEntry("plague_v",NaturalEntryPlan.Type.CRIMSON,5,"plague_asylum","瘟疫收容所 V 按已拼装房间分区驻守，首领与原生尸壳群/尖牙叠加"),
            wdaCatalogEntry("thornborn_iv",NaturalEntryPlan.Type.WARPED,4,"thornborn_towers","荆棘塔 IV 分层驻守：主塔上下层与塔顶，远程压制与一波援军"),
            wdaCatalogEntry("thornborn_v",NaturalEntryPlan.Type.CRIMSON,5,"thornborn_towers","荆棘塔 V 分层驻守：首领在底层塔厅，高位远程与两波援军"),
            wdaCatalogEntry("pub_ii",NaturalEntryPlan.Type.OAK,2,"greenwood_pub","酒馆 II 正式预算：预置敌人扣点，最多五只僵尸，落点不足时少刷"),
            wdaCatalogEntry("pub_iii",NaturalEntryPlan.Type.DARK_OAK,3,"greenwood_pub","酒馆 III 正式预算：室内近战、远程与机动组合"),
            wdaCatalogEntry("pub_iv",NaturalEntryPlan.Type.WARPED,4,"greenwood_pub","酒馆 IV 正式预算：劫徒领队、室内协同与原生预置威胁折减"),
            wdaCatalogEntry("pub_v",NaturalEntryPlan.Type.CRIMSON,5,"greenwood_pub","酒馆 V 正式预算：优先检查转阶段首领，剩余点数分配给护卫"),
            budgetGate("camp_respawn",NaturalEntryPlan.Type.OAK,2,"merchant_campsite",null,
                    "II级补刷基线：过滤模板NPC，不预置替代怪，保留自然补刷"),
            budgetGate("camp_elite",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",
                    new EncounterBudget.Config(8,Map.of("elite",new EncounterBudget.Role("elite",4,1,2,
                            List.of("born_in_chaos_v1:skeleton_thrasher")))),
                    "IV级双精英：两只骨骼重装精英，核对并发额度与持久化"),
            budgetGate("camp_boss",NaturalEntryPlan.Type.CRIMSON,5,"merchant_campsite",
                    new EncounterBudget.Config(10,Map.of("boss",new EncounterBudget.Role("boss",10,1,1,
                            List.of(BossEncounter.CALLER)))),
                    "V级召骨首领：阶段继承、召唤上限、最终击败与重载"),
            budgetGate("camp_budget",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_BUDGET_SAMPLE,
                    "III级预算对照：同种子营地走点数预算样例（僵尸/骷髅角色池+上限），camp_iii 普通名册保持不变"),
            budgetGate("camp_plain_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",plain(CAMP_MECH),
                    "III级同预算对照：无附加机制"),
            budgetGate("camp_mech_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_MECH,
                    "III级机制对照：护甲、坚韧与重载"),
            budgetGate("monastery_plain_iv",NaturalEntryPlan.Type.WARPED,4,"monastery",plain(MONASTERY_MECH),
                    "IV级同预算对照：无附加机制，种子 20266816"),
            budgetGate("monastery_mech_iv",NaturalEntryPlan.Type.WARPED,4,"monastery",MONASTERY_MECH,
                    "IV级机制对照：守护、强壮、狂乱分属不同成员，种子 20266816"),
            budgetGate("monastery_guard_pair_iv",NaturalEntryPlan.Type.WARPED,4,"monastery",MONASTERY_MECH,
                    "IV级守护跟随：一名守护者及两名受护队友，种子 20266881，以实放报告为准"),
            budgetGate("monastery_guard_trio_iv",NaturalEntryPlan.Type.WARPED,4,"monastery",MONASTERY_MECH,
                    "IV级守护跟随：三名受护队友、第三人加价，种子 20267168，以实放报告为准"),
            budgetGate("camp_symbiosis_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_SYMBIOSIS,
                    "III级共生对照：两只僵尸互为搭档分摊伤害，分离或集火反制，种子 20260000"),
            budgetGate("camp_adaptation_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_ADAPTATION,
                    "III级适应对照：三只僵尸按伤害类型累积抗性并衰减，换伤害类型反制，种子 20260000"),
            budgetGate("camp_siamese_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_SIAMESE,
                    "III级孪生骷髅：分裂家族、双子继承人、共享召唤额度不介入，种子 20261001"),
            budgetGate("camp_phantom_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_PHANTOM,
                    "III级幻影苦力怕：首击替换双副本、家族身份继承、无援军对照，种子 20261002"),
            budgetGate("camp_siamese_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.SIAMESE),
                    "IV级孪生骷髅：付费护甲继承、同一家族只贡献一次援军进度"),
            budgetGate("camp_phantom_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.PHANTOM_CREEPER),
                    "IV级幻影苦力怕：付费护甲继承、同一家族只贡献一次援军进度"),
            budgetGate("camp_mutant_zombie_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.MUTANT_ZOMBIE),
                    "IV级突变僵尸：倒地/复活循环、复活僵尸上限、震波地形保护与单次结算，种子 20261003"),
            budgetGate("camp_mutant_skeleton_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.MUTANT_SKELETON),
                    "IV级突变骷髅：多臂连射压力、部件退场与单体结算，种子 20261004"),
            budgetGate("camp_nightmare_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_NIGHTMARE,
                    "III级夜魇追踪者：白昼消失抑制、口袋根体身份与重载，种子 20261011"),
            budgetGate("camp_spirit_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_SPIRIT,
                    "III级不安之魂：白昼消失与燃烧抑制、药水/云免疫与单次结算，种子 20261012"),
            budgetGate("camp_mutant_enderman_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",CAMP_MUTANT_ENDERMAN,
                    "IV级突变末影人：末影魂体克隆限额、传送口袋边界与单次援军进度，种子 20261013"),
            budgetGate("camp_mutant_pair_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",CAMP_MUTANT_PAIR,
                    "IV级双突变末影人：独立分身名额、双槽排斥付费机制、普通成员护甲对照，种子 20261014"),
            budgetGate("camp_demoman_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_DEMOMAN,
                    "III级骷髅爆破工：受伤自爆反馈、无源爆炸地形保护与单次结算，种子 20261021"),
            budgetGate("camp_demoman_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.SKELETON_DEMOMAN),
                    "IV级骷髅爆破工：付费护甲继承、自爆地形保护与援军进度，种子 20261022"),
            budgetGate("camp_firelight_iii",NaturalEntryPlan.Type.DARK_OAK,3,"merchant_campsite",CAMP_FIRELIGHT,
                    "III级萤火：攻击可点燃未格挡的受击者，死亡保留粒子并拦截袋内写火，种子 20261023"),
            budgetGate("camp_firelight_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",specialElite(SpecialMobCompat.FIRELIGHT),
                    "IV级萤火：付费护甲、死亡火焰抑制与援军进度，种子 20261024"),
            budgetGate("camp_mutant_creeper_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",CAMP_MUTANT_CREEPER,
                    "IV级突变苦力怕：跳跃/死亡爆炸地形保护、仆从限额与单次援军进度，种子 20261025"),
            budgetGate("camp_mutant_creeper_pair_iv",NaturalEntryPlan.Type.WARPED,4,"merchant_campsite",CAMP_MUTANT_CREEPER_PAIR,
                    "IV级双突变苦力怕：独立仆从名额、双槽排斥付费机制、普通成员护甲对照，种子 20261026"));
    private AcceptanceFixtures(){}
    public static List<Fixture> all(){return ALL;}
    static Fixture rooftop(NaturalEntryPlan.Type type) {
        String id=switch(type){
            case CRIMSON->"camp_v";
            case GOLD->"gold_reward";
            case UNSTABLE->"bamboo_unstable";
            default->throw new IllegalArgumentException("不支持的楼顶验收门型");
        };
        return ALL.stream().filter(f->f.id().equals(id)&&f.door()==type).findFirst().orElseThrow();
    }
    private static Fixture nativeRoom(String id,NaturalEntryPlan.Type type,int tier,String target,String purpose) {
        var spec=new DungeonSpec("expedition_bridge:acceptance/"+id,DungeonSpec.Provider.NATIVE,"dimdoors:"+target,Set.of(tier),1,null,0);
        return new Fixture(id,type,new DungeonCatalog.Choice(tier,spec),256,purpose);
    }
    private static Fixture wda(String id,NaturalEntryPlan.Type type,String target,int exits,int height,int firstFreeY,int depth,IslandPlan.Surface surface,String purpose) {
        var spec=new DungeonSpec("expedition_bridge:acceptance/"+id,DungeonSpec.Provider.WDA,"dungeons_arise:"+target,Set.of(type.tier),1,
                new DungeonSpec.Environment(firstFreeY,8,6,depth,surface),exits);
        return new Fixture(id,type,new DungeonCatalog.Choice(type.tier,spec),height,purpose);
    }
    /** Engineering-only override. Reuse the bundled fort geometry, never replace the live catalog. */
    private static Fixture fortSites() {
        var id="fort_sites_iv";
        try(var in=AcceptanceFixtures.class.getResourceAsStream("/data/expedition_bridge/acceptance/"+id+".json")) {
            if(in==null)throw new IllegalStateException("Missing fort encounter fixture");
            var data=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            var spec=DungeonSpecJson.read("expedition_bridge:acceptance/"+id,data);
            return new Fixture(id,NaturalEntryPlan.Type.WARPED,new DungeonCatalog.Choice(4,spec).pin(BUNDLED),256,
                    "四级堡垒双翼站位、原守军扣点和受阻退款");
        } catch(java.io.IOException failure) {
            throw new IllegalStateException("Cannot read fort encounter fixture",failure);
        }
    }

    /**
     * Pins the current production catalog entry for this building: the fixture then exercises
     * the exact candidate configuration (weights, encounters and replacements) of this round.
     * Both comparison gates share {@link #DEFAULT_SEED}, so the same structure graph generates
     * in both and only the tier-dependent encounter treatment differs.
     */
    private static Fixture wdaCatalogEntry(String id,NaturalEntryPlan.Type type,int tier,String entryFile,String purpose) {
        DungeonSpec spec;
        try(var in=AcceptanceFixtures.class.getResourceAsStream("/data/expedition_bridge/expedition_dungeons/"+entryFile+".json")) {
            if(in==null)throw new IllegalStateException("Missing catalog entry for fixture "+id+": "+entryFile);
            spec=DungeonSpecJson.read("expedition_bridge:"+entryFile,
                    JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
        } catch(java.io.IOException failure) {
            throw new IllegalStateException("Cannot read catalog entry for fixture "+id+": "+entryFile,failure);
        }
        if(!spec.tiers().contains(tier))throw new IllegalStateException("Fixture tier "+tier+" is not in the catalog entry "+entryFile);
        return new Fixture(id,type,new DungeonCatalog.Choice(tier,spec).pin(BUNDLED),256,purpose);
    }
    /**
     * Budget comparison gate: same production structure entry as the camp gates, but the tier
     * exercises a frozen comparison roster under the acceptance namespace. The new
     * catalog-entry fixtures above load the packaged budgets without these overrides.
     */
    private static Fixture budgetGate(String id,NaturalEntryPlan.Type type,int tier,String entryFile,
                                      EncounterBudget.Config budget,String purpose) {
        return budgetGate(id,type,tier,entryFile,budget,purpose,budget==null?Map.of():Map.of(tier,budget));
    }

    private static Fixture budgetGate(String id,NaturalEntryPlan.Type type,int tier,String entryFile,
                                      EncounterBudget.Config budget,String purpose,Map<Integer,EncounterBudget.Config> budgets) {
        DungeonSpec base;
        try(var in=AcceptanceFixtures.class.getResourceAsStream("/data/expedition_bridge/expedition_dungeons/"+entryFile+".json")) {
            if(in==null)throw new IllegalStateException("Missing catalog entry for fixture "+id+": "+entryFile);
            base=DungeonSpecJson.read("expedition_bridge:"+entryFile,
                    JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
        } catch(java.io.IOException failure) {
            throw new IllegalStateException("Cannot read catalog entry for fixture "+id+": "+entryFile,failure);
        }
        if(!base.tiers().contains(tier))throw new IllegalStateException("Fixture tier "+tier+" is not in the catalog entry "+entryFile);
        if(budget!=null) {
            EncounterPolicy.validateBudget(budget);
            if(SpecialMobCompat.in(budget))EncounterScale.validatePool(tier,budget);
        }
        var spec=new DungeonSpec("expedition_bridge:acceptance/"+id,base.provider(),base.target(),base.tiers(),base.weight(),
                base.environment(),base.exits(),base.tierWeights(),
                Map.of(tier,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(),budgets);
        return new Fixture(id,type,new DungeonCatalog.Choice(tier,spec).pin(BUNDLED),256,purpose);
    }
}
