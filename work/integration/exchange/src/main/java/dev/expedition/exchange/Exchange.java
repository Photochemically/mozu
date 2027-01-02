package dev.expedition.exchange;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.AdvancementEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

@Mod("expedition_exchange")
public final class Exchange {
    static volatile Catalog.Load loaded = new Catalog.Load(Catalog.EMPTY,java.util.List.of());
    private static final RewardInbox notices=new RewardInbox();
    static Catalog catalog() { return loaded.catalog(); }
    private static final String ROOT = "mozu";
    private static final String PATH = "/mozu rewards ";
    private static final String PERSISTED = Player.PERSISTED_NBT_TAG;

    public Exchange(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext context) {
        MinecraftForge.EVENT_BUS.register(Exchange.class);
        var modBus=context.getModEventBus();
        LastLight.register(modBus);
        EchoRelic.register(modBus);
        modBus.addListener(LightSite::connect);
        MinecraftForge.EVENT_BUS.register(WorldEvents.class);
        MinecraftForge.EVENT_BUS.register(new AfterglowHunt());
        MinecraftForge.EVENT_BUS.register(new RegionVisits());
        MinecraftForge.EVENT_BUS.register(new BossCounters());
        MinecraftForge.EVENT_BUS.register(new EchoJourney());
        MinecraftForge.EVENT_BUS.register(new LightCourt());
        MinecraftForge.EVENT_BUS.register(CareerOrders.class);
        MinecraftForge.EVENT_BUS.register(WorkshopPrices.class);
        MinecraftForge.EVENT_BUS.register(TradeReceipt.class);
        MinecraftForge.EVENT_BUS.register(GearCheck.class);
        MinecraftForge.EVENT_BUS.register(FitReceipt.class);
        MinecraftForge.EVENT_BUS.register(GearReceipt.class);
        MinecraftForge.EVENT_BUS.register(EnhancementSafety.class);
        MinecraftForge.EVENT_BUS.register(ServiceAnvil.class);
        MinecraftForge.EVENT_BUS.register(ArmorBench.class);
        MinecraftForge.EVENT_BUS.register(SuitEffects.class);
        MinecraftForge.EVENT_BUS.register(FieldSurvey.class);
        MinecraftForge.EVENT_BUS.register(TripCrew.class);
        MinecraftForge.EVENT_BUS.register(JourneyLog.class);
        MinecraftForge.EVENT_BUS.register(CareDesk.class);
        MinecraftForge.EVENT_BUS.register(MarketDesk.class);
        MinecraftForge.EVENT_BUS.register(SupplyRefill.class);
        MinecraftForge.EVENT_BUS.register(DepotTransfer.class);
        MinecraftForge.EVENT_BUS.register(CampMeal.class);
        MinecraftForge.EVENT_BUS.register(RepairWatch.class);
        MinecraftForge.EVENT_BUS.register(WorkFollow.class);
        MinecraftForge.EVENT_BUS.register(SpendFollow.class);
        MinecraftForge.EVENT_BUS.register(PartEffects.class);
        MinecraftForge.EVENT_BUS.register(LimboTrial.class);
    }

    @SubscribeEvent public static void reload(AddReloadListenerEvent event) {
        event.addListener(new SimpleJsonResourceReloadListener(new Gson(),"expedition_exchange") {
            @Override protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
                FitReceipt.clear();
                GearReceipt.clear();
                loaded=Catalog.load(
                    name->files.get(ResourceLocation.parse("expedition:"+name)),
                    name->manager.getResource(ResourceLocation.parse("expedition:expedition_exchange/"+name+".json")).isPresent(),
                    (name,error)->LogUtils.getLogger().error("Expedition Exchange disabled "+name,error));
                RepairWatch.stop();
                WorkFollow.reset();
                SpendFollow.reset();
                notices.reset();
                FieldSurvey.stop();
                MarketDesk.reset();
                TripCrew.reset();
                SupplyRefill.reset();
                GoalSurvey.reload(manager);
                LimboTrial.configure(files.get(ResourceLocation.parse("expedition:limbo")));
                var parsed=catalog();
                LogUtils.getLogger().info("Expedition Exchange loaded {} orders, {} requests, {} reward nodes and {} service targets",
                    parsed.orders().size(),parsed.demand().size(),parsed.nodes().size(),loaded.service().targets().size());
            }
        });
    }

    @SubscribeEvent public static void monitor(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if(event.phase==net.minecraftforge.event.TickEvent.Phase.END &&
                net.minecraftforge.fml.ModList.get().isLoaded("immersiveengineering"))PlantMeter.tick(event.getServer());
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        if(net.minecraftforge.fml.ModList.get().isLoaded("immersiveengineering"))PlantMeter.stop();
        LimboTrial.stop();
        GoalSurvey.reset();
        FieldSurvey.stop();
        MarketDesk.reset();
        TripCrew.reset();
        SupplyRefill.reset();
        RepairWatch.stop();
        WorkFollow.reset();
        SpendFollow.reset();
        notices.reset();
        loaded=new Catalog.Load(Catalog.EMPTY,java.util.List.of());
    }

    static ItemStack stack(Catalog.Bundle spec) {
        var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(spec.item()));
        if (item.isEmpty()) return ItemStack.EMPTY;
        var result=new ItemStack(item.get(),spec.count());
        if(spec.grade()!=Weaves.Quality.NONE)result.getOrCreateTag().putString(GradedMarket.KEY,spec.grade().name());
        return spec.count()<=result.getMaxStackSize()?result:ItemStack.EMPTY;
    }

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        var node=argument("node",StringArgumentType.word())
            .suggests((c,b)-> SharedSuggestionProvider.suggest(catalog().nodes().stream().map(Catalog.Node::id),b))
            .executes(c->details(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"node"),false))
            .then(literal("all").executes(c->details(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"node"),true)));
        for (String variant : new String[]{"gear","materials"}) {
            node.then(literal(variant).then(literal("confirm").executes(c->
                claim(c.getSource(),StringArgumentType.getString(c,"node"),variant))));
        }
        var gear=literal("gear").executes(c->AdventureDesk.gear(c.getSource().getPlayerOrException()));
        gear.then(literal("show").executes(c->GearCheck.inspect(c.getSource().getPlayerOrException(),"show")));
        gear.then(LoadoutDesk.commands());
        gear.then(PartFit.commands());
        gear.then(GearPlanMenu.commands());
        gear.then(literal("parts").executes(c->PartGuide.show(c.getSource().getPlayerOrException(),false))
            .then(literal("bag").executes(c->PartGuide.bag(c.getSource().getPlayerOrException())))
            .then(literal("list").executes(c->PartGuide.show(c.getSource().getPlayerOrException(),true))));
        gear.then(literal("set").executes(c->SuitGuide.show(c.getSource().getPlayerOrException(),false))
            .then(literal("bag").executes(c->SuitBag.show(c.getSource().getPlayerOrException())))
            .then(literal("list").executes(c->SuitGuide.show(c.getSource().getPlayerOrException(),true))));
        gear.then(literal("field").executes(c->FieldSurvey.show(c.getSource().getPlayerOrException()))
            .then(literal("clear").executes(c->FieldSurvey.clear(c.getSource().getPlayerOrException()))));
        gear.then(literal("enhance").executes(c->ArmorBench.preview(c.getSource().getPlayerOrException())));
        for (String action : new String[]{"mark","compare","clear"})
            gear.then(literal(action).executes(c->GearCheck.inspect(c.getSource().getPlayerOrException(),action)));
        event.getDispatcher().register(literal(ROOT)
            .executes(c->AdventureDesk.home(c.getSource().getPlayerOrException()))
            .then(literal("menu").executes(c->AdventureDesk.home(c.getSource().getPlayerOrException())))
            .then(literal("boss").executes(c->AdventureDesk.boss(c.getSource().getPlayerOrException())))
            .then(literal("tools").executes(c->AdventureDesk.tools(c.getSource().getPlayerOrException()))
                .then(literal("on").executes(c->AdventureDesk.switchMode(c.getSource().getPlayerOrException(),true)))
                .then(literal("off").executes(c->AdventureDesk.switchMode(c.getSource().getPlayerOrException(),false)))
                .then(literal("all").executes(c->menu(c.getSource().getPlayerOrException())))
                .then(literal("guide").executes(c->home(c.getSource().getPlayerOrException()))))
            .then(literal("path").executes(c->FieldPath.show(c.getSource().getPlayerOrException()))
                .then(literal("all").executes(c->FieldPath.show(c.getSource().getPlayerOrException(),true)))
                .then(MidDesk.commands()).then(MasterDesk.commands()))
            .then(FirstDesk.commands())
            .then(gear)
            .then(RationShelf.commands())
            .then(FindShelf.commands())
            .then(BestiaryDesk.commands())
            .then(DiscoveryDesk.commands())
            .then(DepartureDesk.commands())
            .then(LimboTrial.commands())
            .then(ShelfGuide.commands())
            .then(ForgeDesk.commands())
            .then(PrecisionDesk.commands())
            .then(MachineDesk.commands())
            .then(PlantDesk.commands())
            .then(AtlasDesk.commands())
            .then(BrewDesk.commands())
            .then(CareDesk.commands())
            .then(MarketDesk.commands())
            .then(DepotDesk.commands())
            .then(literal("yield").executes(c->YieldPreview.inspect(c.getSource().getPlayerOrException())))
            .then(RepairDesk.commands())
            .then(literal("check").executes(c->check(c.getSource().getPlayerOrException())))
            .then(literal("orders").executes(c->TradeDesk.show(c.getSource().getPlayerOrException(),null))
                .then(argument("job",StringArgumentType.word())
                    .suggests((c,b)->SharedSuggestionProvider.suggest(java.util.stream.Stream.concat(catalog().professions().stream(),FarmOrders.enabled(catalog())?java.util.stream.Stream.of("bag","hand","master","farm"):java.util.stream.Stream.of("bag","hand","master")),b))
                    .executes(c->TradeDesk.show(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"job")))))
            .then(literal("rewards").executes(c->list(c.getSource().getPlayerOrException())).then(node)));
    }

    static boolean done(ServerPlayer player, String id) {
        var advancement=player.server.getAdvancements().getAdvancement(ResourceLocation.parse(id));
        return advancement!=null && player.getAdvancements().getOrStartProgress(advancement).isDone();
    }

    static CompoundTag ledger(ServerPlayer player) {
        CompoundTag root=player.getPersistentData();
        if (root.contains(PERSISTED) && !root.contains(PERSISTED,Tag.TAG_COMPOUND)) return null;
        return root.getCompound(PERSISTED);
    }

    private static Claims.Status status(ServerPlayer player, Catalog.Node node) {
        var data=ledger(player);
        return data==null ? Claims.Status.INVALID : Claims.status(data,node,id->done(player,id));
    }

    static Catalog.Node reward(String id){
        return catalog().nodes().stream().filter(n->n.id().equals(id)).findFirst().orElse(null);
    }
    static Claims.Status rewardState(ServerPlayer p,String id){
        var node=reward(id);
        return node==null?null:status(p,node);
    }
    private static void seen(ServerPlayer p,String key){
        notices.seen(p.getUUID(),key);
    }
    // Only acknowledge a concrete choice presented to this player, never a generic link.
    static MutableComponent rewardLink(ServerPlayer p,String id){
        var state=rewardState(p,id);
        if(state==null)return Component.empty();
        if(state==Claims.Status.READY)seen(p,id);
        return action(Growth.label(state),"rewards "+id);
    }
    static MutableComponent researchReceipt(ServerPlayer p,boolean complete){
        var state=rewardState(p,"master");
        if(state==null)return Component.empty();
        if(state==Claims.Status.READY && !notices.known(p.getUUID(),"master"))return rewardLink(p,"master");
        if(!complete)return Component.empty();
        // A previous prompt can still be used. Keep this receipt focused on the newly registered items.
        return state==Claims.Status.READY?action("进度","rewards master"):rewardLink(p,"master");
    }
    private static boolean uses(Catalog.Node node,String key){
        return node.requirements().stream().anyMatch(group->group.contains(key));
    }
    @SubscribeEvent public static void earned(AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        if(!AdventureDesk.assists(player))return;
        String key=event.getAdvancement().getId().toString();
        if (key.startsWith(Discovery.PREFIX)) { DiscoveryDesk.found(player,key); return; }
        if (!key.startsWith(FieldPath.BASE))return;
        for(var n:catalog().nodes())if(uses(n,key))
            notices.queue(player.getUUID(),player.server.getTickCount(),n.id());
    }
    @SubscribeEvent public static void revoked(AdvancementEvent.AdvancementProgressEvent event){
        if(event.getProgressType()!=AdvancementEvent.AdvancementProgressEvent.ProgressType.REVOKE ||
                !(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer)return;
        String key=event.getAdvancement().getId().toString();
        if(!AdventureDesk.assists(p) || !key.startsWith(FieldPath.BASE))return;
        for(var n:catalog().nodes())if(uses(n,key) && status(p,n)==Claims.Status.LOCKED)
            notices.locked(p.getUUID(),n.id());
    }
    @SubscribeEvent public static void leaveWorkshop(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p){
            notices.leave(p.getUUID());
            if(net.minecraftforge.fml.ModList.get().isLoaded("immersiveengineering"))PlantMeter.logout(p);
        }
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && AdventureDesk.assists(p))
            for(var n:catalog().nodes())notices.queue(p.getUUID(),p.server.getTickCount(),n.id());
    }
    // Let a workshop receipt on this tick show its own reward action first.
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void reminders(net.minecraftforge.event.TickEvent.PlayerTickEvent event){
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)
                || !notices.waiting(p.getUUID()) || !p.isAlive() || p.isRemoved() || p instanceof FakePlayer
                || p.server.getPlayerList().getPlayer(p.getUUID())!=p)return;
        var keys=notices.drain(p.getUUID(),p.server.getTickCount(),JourneyDesk.clearHands(p),
                id->rewardState(p,id)==Claims.Status.READY);
        if(keys.isEmpty())return;
        var one=keys.size()==1?reward(keys.get(0)):null;
        p.sendSystemMessage(Component.literal(one==null?keys.size()+" 份补给待选":one.title()+" · 补给待选")
                .withStyle(ChatFormatting.GOLD).append(action("挑选",one==null?"rewards":"rewards "+one.id())));
    }

    private static int check(ServerPlayer player) {
        var state=loaded;
        Catalog active=state.catalog();
        int rows=0,valid=0;
        java.util.Set<String> criteria=new java.util.TreeSet<>();
        for(var row:active.orders()) {
            if (!stack(row.input()).isEmpty() && !ArmorBench.product(row).isEmpty()
                    && BuiltInRegistries.VILLAGER_PROFESSION.containsKey(
                        ResourceLocation.parse("immersiveengineering:"+row.job()))) rows++;
        }
        int requests=0;
        for(var row:active.demand()) {
            if (!stack(row.support()).isEmpty() && !stack(row.goods()).isEmpty() && GradedMarket.recognized(row.goods())
                    && BuiltInRegistries.VILLAGER_PROFESSION.containsKey(
                        ResourceLocation.parse("immersiveengineering:"+row.job()))) requests++;
        }
        for(var node:active.nodes()) {
            if (!stack(node.gear()).isEmpty() && !stack(node.materials()).isEmpty()) valid++;
            node.requirements().forEach(criteria::addAll);
        }
        long present=criteria.stream().filter(id->player.server.getAdvancements()
                .getAdvancement(ResourceLocation.parse(id))!=null).count();
        int expected=state.service().targets().size();
        long supported=ServiceAnvil.supported(state.service());
        int paths=state.tempering().targets().values().stream().mapToInt(java.util.List::size).sum();
        int available=ArmorBench.supported(state.tempering());
        String summary="委托 "+rows+"/"+active.orders().size()+" · 收购 "+requests+"/"+active.demand().size()+" · 选择 "+valid+"/"+active.nodes().size()
            +" · 维护 "+supported+"/"+expected+" · 进度 "+present+"/"+criteria.size()+" · 强化 "+available+"/"+paths;
        var graded=GradedCare.coverage(active,state.service());
        if(graded.expected()>0)summary+=" · 分级维护 "+graded.valid()+"/"+graded.expected();
        int pieces=state.sets().parts().size();
        long armor=SuitEffects.supported(state.sets());
        boolean consistent=SuitEffects.consistent(player,state.sets());
        if(pieces>0)summary+=" · 混搭 "+armor+"/"+pieces;
        int specialties=state.weaves().rules().size();
        int ready=SilentParts.available(state.weaves());
        if(specialties>0)summary+=" · 部件专长 "+ready+"/"+specialties;
        int surveys=state.field().modes().size(),matched=FieldWear.supported(state.field());
        if(surveys>0)summary+=" · 观测 "+matched+"/"+surveys;
        if(state.departure().enabled())summary+=" · 出发清单 "+state.departure().profiles().size()+"/4";
        int sites=DiscoveryDesk.enabled()?DiscoveryDesk.count(player):0;
        if(DiscoveryDesk.enabled())summary+=sites<0?" · 拾遗补给物品缺失":" · 拾遗录 "+sites+"/"+Discovery.Site.values().length;
        if(BestiaryDesk.enabled())summary+=" · 异闻录 "+BestiaryDesk.count()+"/"+Bestiary.IDS.size();
        if(OutlookDesk.enabled())summary+=" · 下一趟远征";
        if(TravelDesk.enabled())summary+=" · 远征见闻";
        if(CrewDesk.enabled())summary+=" · 小队约定";
        if(GoalDesk.enabled())summary+=" · 探索目标 "+state.goalPage()+" 行";
        if(HaulDesk.enabled())summary+=" · 回程整理 "+state.haulPage()+" 行";
        if(JourneyLog.enabled())summary+=" · 行程与开箱补货 "+state.refillSeconds()+" 秒";
        var machines=state.logistics().enabled()?FieldMachines.check(player):null;
        if(machines!=null)summary+=machines.summary();
        var finds=state.finds()?FindShelf.check(player):null;
        if(finds!=null)summary+=finds.summary();
        var rations=state.rations()?RationShelf.check(player):null;
        if(rations!=null)summary+=rations.summary();
        boolean orchardOk=!state.orchard() || OrchardDesk.check(player);
        boolean coastOk=true;
        if(state.coast()){
            try{
                var shore=CoastRoutes.live(player);
                int mixes=(shore.cod()?1:0)+(shore.salmon()?1:0);
                int smoke=(shore.smokeCod()?1:0)+(shore.smokeSalmon()?1:0)+(shore.smokeKelp()?1:0);
                coastOk=mixes==2 && smoke==3 && shore.split();
                summary+=" · 沿海行粮 "+mixes+"/2 · 烟熏 "+smoke+"/3 · 拆海带块"+(shore.split()?"正常":"异常");
                LogUtils.getLogger().info("Expedition Exchange coast mix={}/2 smoke={}/3 unpack={}",mixes,smoke,shore.split());
            }catch(RuntimeException|LinkageError unavailable){
                coastOk=false;
                summary+=" · 未能核实沿海配方";
            }
        }
        if(state.loadout())summary+=" · 换装对照已启用";
        boolean recipeReady=!state.fitting() || !PartFit.enabled() || PartRecipe.ready(player);
        if(state.fitting())summary+=!PartFit.enabled()?" · 部件试装缺少换装或专长模块":recipeReady?
            " · 寂静换件配方已登记":" · 寂静换件配方缺失或被替换";
        if(state.receipts())summary+=GearReceipt.enabled()?" · 维修与整件替换核对":" · 核对需启用装备三案对照";
        if(state.decisions())summary+=GearPlanMenu.enabled()?
            (PartFit.enabled()?" · 装备三案对照":" · 维修与整件替换对照"):" · 装备方案缺少整套维修或换装模块";
        if(state.roster())summary+=" · 整套备料已启用";
        if(!consistent)summary+=" · 防具属性与穿戴不符";
        if (!state.invalid().isEmpty()) summary+=" · 数据未通过校验 "+String.join(", ",state.invalid());
        boolean ok=orchardOk && coastOk && (!DiscoveryDesk.enabled() || sites==Discovery.Site.values().length) && (machines==null || machines.ok()) && (finds==null || finds.ok()) && (rations==null || rations.ok()) && recipeReady && matched==surveys && graded.expected()==graded.valid() && ready==specialties && consistent && armor==pieces && state.invalid().isEmpty() && supported==expected && available==paths && (sites+rows+valid+requests+expected+paths+pieces+specialties+surveys+state.departure().profiles().size()+(machines==null?0:machines.bottles()+machines.hands())+(finds==null?0:finds.items())+(rations==null?0:rations.foods())+(state.loadout()?1:0)+(state.roster()?1:0))>0 && requests==active.demand().size()
                && rows==active.orders().size() && valid==active.nodes().size() && present==criteria.size();
        player.sendSystemMessage(Component.literal(summary).withStyle(ok?ChatFormatting.GREEN:ChatFormatting.RED));
        LogUtils.getLogger().info("Expedition Exchange check orders={}/{} demand={}/{} choices={}/{} advancements={}/{} service={}/{}",
                rows,active.orders().size(),requests,active.demand().size(),valid,active.nodes().size(),present,criteria.size(),supported,expected);
        if(graded.expected()>0)LogUtils.getLogger().info("Expedition Exchange graded maintenance={}/{}",graded.valid(),graded.expected());
        if(machines!=null)LogUtils.getLogger().info("Expedition Exchange field bottlers={}/3 deployers={}/2",machines.bottles(),machines.hands());
        if(finds!=null)LogUtils.getLogger().info("Expedition Exchange field powders={}/4 mills={}/12 crushers={}/12",finds.items(),finds.mills(),finds.crushers());
        if(rations!=null)LogUtils.getLogger().info("Expedition Exchange field food={}/4 recipes={}/8",rations.foods(),rations.routes());
        if(surveys>0)LogUtils.getLogger().info("Expedition Exchange field kits={}/{}",matched,surveys);
        if(specialties>0)LogUtils.getLogger().info("Expedition Exchange specialties={}/{}",ready,specialties);
        if(pieces>0 || !consistent)LogUtils.getLogger().info("Expedition Exchange suits={}/{} attributesMatch={}",armor,pieces,consistent);
        if(paths!=0)LogUtils.getLogger().info("Expedition Exchange armor paths={}/{}",available,paths);
        return ok?1:0;
    }

    static MutableComponent offerLabel(Catalog.Bundle bundle) {
        var stack=stack(bundle);
        return stack.isEmpty()? Component.literal("物品未加载").withStyle(ChatFormatting.RED)
                : Component.empty().append(stack.getHoverName()).append(bundle.grade().suffix()+" ×"+stack.getCount());
    }

    static MutableComponent action(String label,String command) {
        return action(Component.literal(label),command);
    }
    static MutableComponent action(Component label,String command) {
        return Component.literal(" [").append(label).append("]").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,command.isEmpty()?"/mozu":"/mozu "+command)));
    }

    private static MutableComponent choices(Catalog.Node n){
        // Neutral parent. No blank space or neighboring control inherits the first payout command.
        return Component.empty().append(button(n,"gear",true)).append(" ").append(button(n,"materials",true));
    }
    private static String routeCommand(ServerPlayer p,Catalog.Node node){
        if(FirstDesk.enabled(p)){
            if(node.id().equals("field"))return "start door";
            if(node.id().equals("craft")&&node.requirements().stream().anyMatch(g->g.contains(FieldPath.BASE+"handwork")))return "start craft";
        }
        return Growth.continuation(node.id(),MidDesk.available(p),MasterDesk.available(p),loaded.departure().enabled());
    }
    private static MutableComponent routeLink(String command){
        return action(switch(command){
            case "path mid","path master" -> "比路线";
            case "trip","start door" -> "备行装";
            case "start craft" -> "看做法";
            default -> "条件";
        },command);
    }

    private static int home(ServerPlayer player) {
        var active=catalog();
        var stage=Catalog.stage(key->done(player,key));
        var header=Component.literal("远征 · "+stage.title).withStyle(ChatFormatting.GOLD);
        int ready=0,claimed=0,invalid=0;
        Catalog.Node choice=null;
        var work=WorkFollow.summary(player);
        Growth.Milestone next=null;
        for(var n:active.nodes()){
            switch(status(player,n)){
                case READY -> {ready++; if(choice==null)choice=n;seen(player,n.id());}
                case CLAIMED -> claimed++;
                case INVALID -> invalid++;
                case LOCKED -> {
                    if(work==null && choice==null && !FirstDesk.defer(player,n))next=Growth.consider(next,stage,n,Trail.routes(player,n));
                }
                default -> { }
            }
        }
        if(!active.nodes().isEmpty()) {
            header.append(" · 已领 "+claimed+"/"+active.nodes().size());
            header.append(action(ready>0?ready+" 份待选":"奖励与进度","rewards"));
            if(invalid>0)header.append(Component.literal(" · 有异常记录").withStyle(ChatFormatting.RED));
        }
        header.append(action("全部工具","tools all"));
        player.sendSystemMessage(header);
        var paths=choice==null && work==null && stage==Catalog.Stage.START?FieldPath.read(player):java.util.List.<Trail.Route>of();
        var task=Growth.task(stage,paths,next);
        var opening=choice==null && work==null?FirstDesk.home(player,stage,next,task):null;
        if(choice!=null) {
            player.sendSystemMessage(Component.literal(choice.title()+" · 二选一，回车确认 ").append(choices(choice))
                .append(FirstDesk.useful(player,choice)?action("怎么用","start kit "+choice.id()):
                        choice.id().equals("master")&&MasterDesk.available(player)?StudyUseDesk.link():Component.empty()));
        } else if(work!=null) {
            player.sendSystemMessage(work);
        } else if(opening!=null) {
            player.sendSystemMessage(opening);
        } else if(task!=null) {
            player.sendSystemMessage(Component.literal("可先试试  ").append(FieldPath.describe(player,task))
                    .append(action("看做法","path")));
        } else if(next!=null) {
            var command=routeCommand(player,next.node());
            var row=Component.literal("可先试试  ");
            if(next.route().achieved()==0 && command.equals("path master"))
                row.append("高阶研习 · 按现有材料选一条路线");
            else row.append(Trail.describe(player,next.route(),false));
            player.sendSystemMessage(row.append(routeLink(command)));
        } else {
            var links=Component.empty();
            if(FieldPath.available(player))links.append(action("生活手记","path"));
            if(DepotDesk.enabled())links.append(action("基地配送","depot"));
            if(loaded.departure().enabled())links.append(action("出发清单","trip"));
            group(player,"自由探索",links);
        }
        return 1;
    }

    private static void group(ServerPlayer player,String name,MutableComponent links) {
        if(!links.getSiblings().isEmpty())player.sendSystemMessage(Component.literal(name).withStyle(ChatFormatting.GOLD).append(links));
    }

    static void clearNotices(ServerPlayer p){notices.leave(p.getUUID());}
    static int menu(ServerPlayer player) {
        var active=catalog();
        var title=Component.literal("全部工具").append(action("回首页","")).append(action("旧引导","tools guide"));
        if(AdventureDesk.assists(player))title.append(action("关闭辅助","tools off"));
        if(!active.nodes().isEmpty())title.append(action("奖励与进度","rewards"));
        player.sendSystemMessage(title);
        var links=Component.empty();
        if(FieldPath.available(player))links.append(action("生活手记","path"));
        if(FirstDesk.enabled(player)){
            links.append(action("起步与行程","start"));
            if(!JourneyDesk.active(player))links.append(action("整理背包",ReturnDesk.BAG));
        }
        if(MidDesk.available(player))links.append(action("中期路线","path mid"));
        if(MasterDesk.available(player))links.append(action("高阶研习","path master"));
        var personal=ledger(player);
        if(JourneyLog.enabled() && personal!=null && personal.contains(SupplyJob.KEY))links.append(action("工坊下一步","trip next"));
        group(player,"成长",links);
        links=Component.empty();
        if(DepotDesk.enabled())links.append(action("基地配送","depot"));
        if(!active.professions().isEmpty())links.append(action("查背包","orders bag")).append(action("查主手","orders hand"));
        if(loaded.marketMinutes()>0)links.append(action("问价","market"));
        if(BrewDesk.enabled())links.append(action("备药","brew"));
        if(loaded.care().enabled())links.append(action("解毒备品","care"));
        if(loaded.rations())links.append(action("行粮","food"));
        group(player,"日常",links);
        links=Component.empty();
        if(loaded.departure().enabled())links.append(action("出发清单","trip"));
        if(AtlasDesk.enabled())links.append(action("测绘手记","atlas"));
        if(loaded.finds())links.append(action("显迹粉","finds"));
        if(DiscoveryDesk.enabled())links.append(action("拾遗录","traces"));
        if(BestiaryDesk.enabled())links.append(action("异闻录","notes"));
        if(LimboField.shore())links.append(action("边狱","limbo"));
        group(player,"远征",links);
        links=Component.empty();
        links.append(action("装备","gear show"));
        if(FieldWear.available())links.append(action("远征观测","gear field"));
        if(SilentParts.active())links.append(action("部件专长","gear parts"));
        if(!loaded.sets().parts().isEmpty())links.append(action("防具混搭","gear set"));
        if(loaded.loadout())links.append(action("换装对照","gear swap"));
        if(GearPlanMenu.enabled())links.append(action("维修或换装","gear plan"));
        group(player,"装备",links);
        links=Component.empty();
        if(!loaded.service().targets().isEmpty() || SilentParts.active())links.append(action("维修估价","service"));
        if(loaded.roster())links.append(action("整套备料","service set"));
        links.append(action("加工预估","yield"));
        if(net.minecraftforge.fml.ModList.get().isLoaded("create"))links.append(action("精密装配","precision")).append(action("整机","machines")).append(action("厂房","plants"));
        if(ForgeGuide.available(player))links.append(action("以太备料","forge"));
        if(ShelfGuide.available(player))links.append(action("附魔备料","shelves"));
        group(player,"工坊",links);
        return 1;
    }

    static MutableComponent profession(String name) {
        return Component.literal(switch(name) {
            case "all" -> "任一职业房";
            case "engineer" -> "结构工程师";
            case "machinist" -> "机械师";
            case "electrician" -> "电工";
            case "outfitter" -> "皮肤商";
            case "gunsmith" -> "军火商";
            default -> name;
        });
    }

    private static MutableComponent button(Catalog.Node node, String option, boolean ready) {
        var stack=stack(node.reward(option));
        if (stack.isEmpty()) return Component.literal("[缺少物品]").withStyle(ChatFormatting.RED);
        var text=Component.literal(option.equals("gear")?"[装备 ":"[材料 ").append(stack.getHoverName())
            .append(" ×"+stack.getCount()+"]");
        if(loaded.firstSteps().enabled() && (node.id().equals("craft")||node.id().equals("field"))){
            var use=FirstSteps.use(node.reward(option).item());
            if(!use.isEmpty())text.withStyle(s->s.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,Component.literal(use))));
        }
        if(StudyUse.standard(node)){
            String hint=StudyUseDesk.hint(node.reward(option).item());
            MidDesk.hover(text,Component.literal(hint));
        }
        if (!ready) return text.withStyle(ChatFormatting.GRAY);
        return text.withStyle(s->s.withColor(ChatFormatting.AQUA).withClickEvent(
            new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,PATH+node.id()+" "+option+" confirm")));
    }
    private static String claimed(ServerPlayer p,Catalog.Node n){
        return ledger(p).getCompound(Claims.KEY).getString(n.id()).equals("gear")?"已领装备":"已领材料";
    }
    private static int details(ServerPlayer player,String id,boolean all) {
        var node=reward(id);
        if(node==null)return fail(player,"该节点未启用。");
        var state=status(player,node);
        var groups=Trail.routes(player,node);
        var header=Component.literal(node.title()+" · "+switch(state) {
            case INVALID -> Growth.label(state);
            case CLAIMED -> claimed(player,node);
            case READY -> "二选一，回车确认";
            default -> Growth.remaining(groups);
        }).withStyle(ChatFormatting.GOLD);
        if(state==Claims.Status.READY)seen(player,id);
        if(FirstDesk.useful(player,node))header.append(action("怎么用","start kit "+node.id()));
        if(node.id().equals("master")&&MasterDesk.available(player))header.append(StudyUseDesk.link());
        if(!all)header.append(action("全部路线","rewards "+id+" all"));
        player.sendSystemMessage(header.append(action("全部奖励","rewards")));
        if(state==Claims.Status.READY)player.sendSystemMessage(choices(node));
        if(!all){
            if(state==Claims.Status.LOCKED){
                var first=Trail.preferred(groups);
                var line=Component.literal("可先试试  ");
                if(first!=null)line.append(Trail.describe(player,first,false));
                String command=routeCommand(player,node);
                if(!command.equals("rewards "+id))line.append(routeLink(command));
                player.sendSystemMessage(line);
                player.sendSystemMessage(Component.literal("解锁后任选 ").append(button(node,"gear",false))
                        .append(" ").append(button(node,"materials",false)));
            }else if(state==Claims.Status.CLAIMED){
                String text=groups.stream().anyMatch(g->g.size()>1)?"其余路线共用这份补给。":"这份补给已领过。";
                player.sendSystemMessage(Component.literal(text).append(action("下一步","")));
            }
            return 1;
        }
        for(int i=0;i<groups.size();i++){
            var group=groups.get(i);
            if(group.size()>1 || groups.size()>1) {
                String prefix=groups.size()>1?"第 "+(i+1)+" 组 · ":"";
                boolean done=group.stream().anyMatch(Trail.Route::finished);
                player.sendSystemMessage(Component.literal(prefix+(done?"已达成":group.size()>1?"任选一条":"必需"))
                    .withStyle(ChatFormatting.GRAY));
            }
            for(var route:group) {
                var line=Trail.describe(player,route,true);
                if(route.finished())line.withStyle(ChatFormatting.GREEN);
                player.sendSystemMessage(line);
            }
        }
        return 1;
    }

    private static int list(ServerPlayer player) {
        if (catalog().nodes().isEmpty()) return fail(player,"当前没有启用节点奖励。");
        var nodes=new java.util.ArrayList<>(catalog().nodes());
        var states=new java.util.HashMap<Catalog.Node,Claims.Status>();
        for(var n:nodes)states.put(n,status(player,n));
        nodes.sort(java.util.Comparator.comparingInt(n->switch(states.get(n)) {
            case READY -> 0;
            case INVALID -> 1;
            case LOCKED -> 2;
            default -> 3;
        }));
        player.sendSystemMessage(Component.literal(states.containsValue(Claims.Status.READY)
                ?"每行二选一，回车确认":"补给 · 每行限领一次").withStyle(ChatFormatting.GOLD).append(action("回首页","")));
        for (var node : nodes) {
            var state=states.get(node);
            var line=Component.literal(node.title()+" · ");
            if(state==Claims.Status.READY){
                seen(player,node.id());
                line.append(choices(node));
            }else if(state==Claims.Status.INVALID)line.append(Component.literal(Growth.label(state)).withStyle(ChatFormatting.RED));
            else if(state==Claims.Status.CLAIMED)line.append(claimed(player,node)).withStyle(ChatFormatting.GRAY)
                    .append(action("路线","rewards "+node.id()+" all"));
            else {
                var groups=Trail.routes(player,node);
                line.append(Growth.remaining(groups));
                var preview=Component.literal("解锁后任选 ").append(button(node,"gear",false)).append(" ").append(button(node,"materials",false));
                line.append(action("条件","rewards "+node.id()).withStyle(s->s.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,preview))));
            }
            player.sendSystemMessage(line);
        }
        return 1;
    }
    static int fail(ServerPlayer player,String message) {
        player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.RED));
        return 0;
    }

    private static int claim(CommandSourceStack source,String id,String option) throws CommandSyntaxException {
        ServerPlayer player=source.getPlayerOrException();
        if (player instanceof FakePlayer || player.isSpectator() || !player.isAlive() || player.isRemoved()
                || player.containerMenu!=player.inventoryMenu || player.server.getPlayerList().getPlayer(player.getUUID())!=player)
            return fail(player,"请以本人身份关闭容器后重试。");
        var node=catalog().nodes().stream().filter(n->n.id().equals(id)).findFirst().orElse(null);
        if (node==null) return fail(player,"该节点未启用。");
        return deliver(player,node,option,key->done(player,key));
    }

    static int deliver(ServerPlayer player,Catalog.Node node,String option,java.util.function.Predicate<String> completed) {
        return deliver(player,node,option,completed,stack(node.reward(option)));
    }

    static int deliver(ServerPlayer player,Catalog.Node node,String option,java.util.function.Predicate<String> completed,ItemStack payout) {
        var base=stack(node.reward(option));
        if(base.isEmpty() || !payout.is(base.getItem()) || payout.getCount()!=base.getCount())
            return fail(player,"物品或数量与奖励记录不符。");
        if (payout.isEmpty()) return fail(player,"物品缺失或数量异常，未发放。");
        var inventory=player.getInventory();
        var slots=new Claims.Inventory<ItemStack>() {
            public int size() { return Math.min(36,inventory.items.size()); }
            public ItemStack get(int i) { return inventory.items.get(i); }
            public boolean empty(ItemStack slot) { return slot.isEmpty(); }
            public int capacity(ItemStack slot) {
                if (!slot.isEmpty() && !ItemStack.isSameItemSameTags(slot,payout)) return 0;
                return Math.min(payout.getMaxStackSize(),inventory.getMaxStackSize()) - slot.getCount();
            }
            public ItemStack fill(ItemStack before,int n) {
                return (before.isEmpty()?payout:before).copyWithCount(before.getCount()+n);
            }
            public void set(int i,ItemStack stack) { inventory.items.set(i,stack); }
        };
        Claims.Status result;
        try {
            result=Claims.deliverTo(player.getPersistentData(),PERSISTED,node,option,completed,slots);
        } catch(RuntimeException failure) {
            LogUtils.getLogger().error("Expedition reward transaction failed for node {}",node.id(),failure);
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
            return fail(player,status(player,node)==Claims.Status.INVALID
                ?"背包恢复异常，该节点已暂停，请联系管理员核对。":"写入背包失败，已取消发放。");
        }
        // Limbo also uses deliver(). Only the catalog's survival choices belong to this inbox.
        boolean milestone=catalog().nodes().contains(node);
        if(milestone && result==Claims.Status.FULL){
            seen(player,node.id());
            player.sendSystemMessage(Component.literal("背包空间不足，补给已保留。整理后").withStyle(ChatFormatting.RED)
                    .append(action("重新选择","rewards "+node.id())));
            return 0;
        }
        if (result!=Claims.Status.PAID) return fail(player,switch (result) {
            case CLAIMED -> "这个节点已经领取过了。";
            case FULL -> "背包空间不足。没有扣除奖励，整理后可重试。";
            case LOCKED -> "个人进度尚未满足。";
            default -> "领奖记录异常，未发放。";
        });
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
        var receipt=Component.literal("已领取 "+node.title()+" · ").append(payout.getHoverName())
                .append(" ×"+payout.getCount()).withStyle(ChatFormatting.GREEN);
        if(milestone){
            seen(player,node.id());
            if(FirstDesk.useful(player,node))receipt.append(action("怎么用","start kit "+node.id()));
            if(node.id().equals("master")&&MasterDesk.available(player))receipt.append(StudyUseDesk.link());
            var remaining=catalog().nodes().stream().filter(n->status(player,n)==Claims.Status.READY).toList();
            if(!remaining.isEmpty()){
                remaining.forEach(n->seen(player,n.id()));
                receipt.append(action("还有 "+remaining.size()+" 份待选",remaining.size()==1?"rewards "+remaining.get(0).id():"rewards"));
            }else receipt.append(action("下一步",""));
        }
        player.sendSystemMessage(receipt);
        return 1;
    }
}
