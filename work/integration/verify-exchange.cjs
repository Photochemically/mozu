'use strict';
// Cross-check the reobfuscated companion and built server data without loading Forge.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const cfg=require('./config.json');
const hash=bytes=>crypto.createHash('sha256').update(bytes).digest('hex');

function inspect(config=cfg) {
  const {version}=config;
  assert(/^\d+\.\d+\.\d+$/.test(version));
  const base=path.resolve(__dirname,'../../outputs/联动试用版-v'+version);
  const file='expedition-exchange-'+version+'.jar';
  const jar=archive(path.join(__dirname,'exchange/build/libs',file));
  const text=key=>jar.read(key).toString('utf8');
  const metadata=text('META-INF/mods.toml');
  assert(metadata.includes('modId="expedition_exchange"') && metadata.includes('version="'+version+'"'));
  assert(metadata.includes('versionRange="[1.20.1,1.20.2)"'));
  const classes=jar.names.filter(k=>k.endsWith('.class'));
  const prefix='dev/expedition/exchange/';
  for (const name of classes){
    assert(name.startsWith(prefix) && !name.includes('Test'),name);
    const bytes=jar.read(name);
    assert.equal(bytes.readUInt16BE(6),61,name);
    const pool=bytes.toString('latin1');
    assert(!pool.includes('dev/expedition/bridge/'),name);
    const render=name===prefix+'client/LightRenderer.class'||name===prefix+'client/LimboRenderer.class'||name===prefix+'mixin/client/LimboDisplayMixin.class';
    const mesh=name===prefix+'client/LightShape.class'||/^client\/Limbo(?:Shapes|Motion|Scenery)(?:\$\w+)?\.class$/.test(name.slice(prefix.length));
    if(name.includes('/client/'))assert(render||mesh,name);
    if(!render)assert(!/net\/minecraft\/client\/|com\/mojang\/blaze3d\//.test(pool),name);
    if(!render&&!mesh)assert(!/dev\/expedition\/exchange\/(?:mixin\/)?client\//.test(pool),name);
  }
  function contains(cls,needles){
    const pool=jar.read(prefix+cls+'.class').toString('latin1');
    for (const word of needles)assert(pool.includes(word),cls+' missing '+word);
  }
  contains('CareerOrders',['expedition_bridge.field_resident','dimdoors:dungeon_pockets',
    'PlayerInteractEvent$EntityInteract','m_6616_','m_45352_','m_45364_','m_45368_']);
  contains('Exchange',['mozu','orders','rewards','check','PlayerPersisted','m_136041_','m_135996_',
    'AdvancementEarnEvent','PlayerLoggedInEvent','RegisterCommandsEvent','AddReloadListenerEvent']);
  contains('Exchange$1',['expedition:expedition_exchange/','Catalog','m_213713_']);
  contains('Catalog',['careers','choices','withRoutes','routes','demand','Unreadable exchange resource']);
  contains('GearCheck',['getEnchantmentValue','compare','PlayerLoggedOutEvent','ServerStoppedEvent']);
  contains('GearCheck$Sample',['affix_data','Enchantments','RepairCost','Damage']);
  contains('TradeReceipt',['TradeWithVillagerEvent','PlayerContainerEvent$Close','getMerchantOffer','getAbstractVillager','getContainer','m_45368_']);
  contains('TradeReceipt$Totals',['paidDifference','total','HoverEvent']);
  contains('GearFeedback',['m_41638_','m_147233_','filled','levels','HoverEvent','previewSlot']);
  contains('GearFeedback$Apoth',['enableAdventure','getSockets','getRarity','isBound','toComponent']);
  contains('YieldPreview',['immersiveengineering','create','protectedInput']);
  contains('YieldPreview$Wheel',['CRUSHING','MILLING','find','getChance','getRollableResults','getCraftingRemainingItem']);
  contains('YieldPreview$Arc',['ArcRecyclingRecipe','findRecipe','generateActualOutput','getTotalProcessEnergy','getCount']);
  for(const [cls,pattern] of [['YieldPreview$Wheel',/rollResults|rollOutput|enforceNextResult/],
      ['YieldPreview',/com\/simibubi|blusunrize/],['GearFeedback',/dev\/shadowsoffire/]]){
    assert(!pattern.test(jar.read(prefix+cls+'.class').toString('latin1')),cls);
  }
  contains('WorkshopPrices',['PlayerContainerEvent$Open','getContainer','apply','WorkshopPrices$Pending']);
  contains('IndustrialRoutes',['SawmillRecipe','CrusherRecipe','BlastFurnaceFuel','CokeOvenRecipe',
    'getTotalProcessEnergy','sawmill_bladeDamage','secondaryStripping','secondaryOutputs','coalBlocks','sawEnergy']);
  contains('FeedPlan',['getMatchingStacks','getBaseIngredient','inputs']);
  contains('FluidLines',['getUsedSlots','findRecipe','MixerRecipe','FermenterRecipe','SqueezerRecipe','draw']);
  contains('ArcLine',['getBaseOutputs','secondaryOutputs','getConsumedAdditives','findRecipe','LineCost','getRecipes','HoverEvent']);
  assert(!/generateActualOutput|nextFloat|nextDouble|RandomSource|setStackInSlot/.test(jar.read(prefix+'ArcLine.class').toString('latin1')));
  contains('ScrapFeed',['brass_ingot_from_compacting','SupplyPlan','HoverEvent']);
  contains('ScrapFeed$Stamp',['MetalPressRecipe','findRecipe','getTotalProcessEnergy']);
  contains('WorkshopPrices$Offer',['supplyFloor']);
  contains('MarketLimits',['supplyFloor','coal_coke','treated_wood_horizontal','treated_wood_vertical','treated_wood_packaged']);
  for(const cls of ['YieldPreview$Wheel','YieldPreview$Arc'])contains(cls,['ScrapFeed','attach']);
  assert(!/getActualItemOutputs|nextFloat|nextDouble|RandomSource/.test(jar.read(prefix+'IndustrialRoutes.class').toString('latin1')));
  contains('MarketLimits',['ingotFloor','resaleFloor','resaleMetal','minecraft:armorer']);
  contains('ArcResale',['ArcRecyclingRecipe','generateActualOutput','resaleFloor']);
  contains('MetalRoutes',['MetalPressRecipe','BlastFurnaceRecipe','ArcFurnaceRecipe','KineticRoute']);
  contains('KineticRoute',['CuttingRecipe','PressingRecipe','getRollableResults']);
  contains('StockQuote',['after','hint']);
  contains('ProductionCost',['MetalPressRecipe','findRecipe','getTotalProcessTime','getTotalProcessEnergy','HoverEvent']);
  contains('TradeReceipt$Totals',['StockQuote','hint']);
  contains('Claims',['expedition_exchange:choices','deliverTo','pending_']);
  contains('Exchange',['details','deliverTo','preferred','describe']);
  const built=assemble(config), records={};
  const manifest=JSON.parse(fs.readFileSync(path.join(base,'文件清单.json'),'utf8'));
  assert.equal(manifest.version,version);
  const payload=rel=>{
    const pathInPack='kubejs/data/expedition/'+rel+'.json';
    const bytes=fs.readFileSync(path.join(base,'安装内容',pathInPack));
    assert.equal(bytes.toString('utf8'),built.files.get(pathInPack).content);
    const digest=hash(bytes);
    assert.equal(manifest.files.find(row=>row.path===pathInPack).sha256,digest);
    records[rel]=digest;
    return JSON.parse(bytes);
  };
  assert(text('META-INF/MANIFEST.MF').includes('MixinConfigs: expedition_exchange.mixins.json'));
  assert.deepEqual(JSON.parse(text('expedition_exchange.mixins.json')).mixins,['PartSwapMixin','PartWearMixin','PartUpgradeMixin','TraitRebuildMixin','ArcKitMixin','ArcRatesMixin','ArcWearMixin','DieselStateMixin','DieselPowerMixin','PlantWorkMixin','PlantFluidMixin','ProcessFlowMixin','ProcessStepsMixin','OutletFlowMixin','WireFlowMixin','PortFlowMixin','ConnectorLoadMixin','ConnectorDrawMixin','PumpFlowMixin','PumpPortMixin','ClocheSaveMixin','TankQueueMixin','FermenterQueueMixin','ArcReservationMixin','MixerPowerMixin','LinePortsMixin','LinePartMixin','MixerOutletMixin','GearSalvagerMixin','ReforgePreviewMixin','ReforgeTakeMixin','SalvageMenuMixin','SalvageAutomationMixin','AnvilShiftMixin','MonolithTrialMixin']);
  contains('PartContinuity',['affix_data','SGearTrait','Enchantments']);
  contains('EnhancementSafety',['gems','sockets','affix_data','affixes','protectedInput','preserves']);
  for(const id of ['ReforgePreviewMixin','ReforgeTakeMixin'])
    contains('mixin/'+id,['getSockets','preview']);
  contains('mixin/SalvageAutomationMixin',['getBestPossibleSalvageResults','salvageItem','insertItem']);
  contains('KitStorage',['Storage','silentgear:azure_repair_kit']);
  contains('Catalog',['refit','withRefit','Direct refit buyback']);
  const extra=payload('expedition_exchange/refit').orders;
  assert.equal(extra.length,5);
  const outfits=payload('expedition_exchange/outfits').orders;
  const rules=payload('expedition_exchange/tempering').rules;
  const paths=rules.flatMap(rule=>rule.targets);
  assert.deepEqual([outfits.length,rules.length,new Set(paths).size,paths.length],[5,5,8,15]);
  contains('ArmorBench',['AnvilUpdateEvent','setOutput','setMaterialCost','setCost','canApplyAtEnchantingTable',
    'isBookEnchantable','getAllEnchantments','getEnchantmentLevel','masterMark','product']);
  contains('ArmorTags',['Damage','RepairCost','Enchantments','affix_data']);
  contains('WorkshopPrices',['masterMark','discount']);
  contains('TradeReceipt',['masterMark']);
  contains('CareerOrders',['product']);
  const books=payload('expedition_exchange/manuals').books;
  contains('Exchange',['ShelfGuide','ForgeDesk']);
  contains('ForgeDesk',['ForgeProjects','ForgePlan','ForgeSupply','ForgeMachines','ServiceAnvil','prizePending','prizes','supply','repairs','craft','stock']);
  contains('ForgePlan',['shortfall','WorkshopCare','suggest','restoration']);
  contains('ForgeProjects',['enigmaticlegacy:extradimensional_eye','sightshelf_t2','BenchPlan','project']);
  contains('ForgeSupply',['tyrian_arc','tyrian_superheated','etherium_arc','shell_compacting','crimson_steel_arc','azure_electrum_mixing']);
  contains('ForgeMachines$Basin',['MixingRecipe','CompactingRecipe','getRequiredHeat','getRollableResults']);
  contains('ForgeMachines$Arc',['ArcFurnaceRecipe','findRecipe','getConsumedAdditives','getTotalProcessEnergy']);
  contains('ServiceAnvil',['visits','forge care']);
  contains('ShelfGuide',['BenchPlan','Ingredient','ShapedRecipe','sightshelf_t2','library','SGear_Grade','shelves','together']);
  contains('ShelfGuide$Family',['expedition:workshop_','apotheosis:']);
  contains('BenchPlan',['price','assign','expand','together']);
  contains('ForgeGuide',['enigmaticlegacy:etherium_ingot','SGear_Grade','suggest','ShapedRecipe']);
  if(config.modules.limbo_trial){
    assert.deepEqual(payload('expedition_exchange/limbo'),require('./relic-forging.cjs').ticket);
    contains('Exchange',['LimboTrial','ForgeGuide']);
    contains('Exchange$1',['LimboTrial','expedition:limbo']);
    contains('LimboTrial',['dimdoors:limbo','PlayerChangedDimensionEvent','PlayerLoggedOutEvent','LivingDeathEvent','ServerTickEvent','ServerBossEvent','deliver']);
    contains('LimboEncounter',['step','join','cue','acceptingHelp','assist','onlyHelpers']);
    contains('LimboRecord',['dimdoors:rift_pearl','create:precision_mechanism','silentgear:tyrian_steel_ingot','expedition_exchange:limbo']);
  }
  const glyphs='assets/expedition_exchange/';
  const font=JSON.parse(text(glyphs+'font/limbo.json'));
  const chars=Array.from({length:12},(_,j)=>String.fromCharCode(...[0,1,2,3].map(i=>0xe200+4*j+i)));
  assert.deepEqual(font,{providers:[{type:'bitmap',file:'expedition_exchange:font/limbo.png',ascent:7,height:8,chars}]});
  for(const name of ['font/limbo.json','textures/font/limbo.png'])
    assert.deepEqual(jar.read(glyphs+name),fs.readFileSync(path.join(__dirname,'exchange/src/main/resources',glyphs,name)),name);
  contains('LimboField',['dimdoors:limbo','Observation','LimboSurvey','deliver','pages','generation','LimboImages']);
  contains('LimboImages',['ClientboundTeleportEntityPacket','ClientboundSetEntityDataPacket','expedition_exchange:limbo','m_5654_']);
  assert.deepEqual(JSON.parse(text('expedition_exchange.mixins.json')).client,['client.LimboDisplayMixin']);
  contains('mixin/client/LimboDisplayMixin',['renderInner','m_276924_','LimboRenderer']);
  contains('client/LimboRenderer',['textures/block/white_concrete.png','dimdoors:limbo','LimboShapes','LimboRole']);
  contains('LimboEffect',['expedition_exchange:effect/','CLOSE','TIDE','CRYSTAL','COVER']);
  contains('client/LimboMotion',['LimboEffect','LimboShapes','tide','battle','rails']);
  contains('LimboHorizon',['LimboDrift','LimboShore','LimboArchive','boundary','receipt']);
  contains('LimboWeather',['landscape','LimboHorizon','LimboImages']);
  contains('LimboImages',['landscape','lintel','AIR','EDGE','RIM']);
  contains('client/LimboScenery',['air','rim','landmark','lintel','folio']);
  contains('LimboRole',['expedition_exchange:figure/','TRAIN','BORROWER','REFLECTION']);
  contains('LimboImages$Projection',['ClientboundRemoveEntitiesPacket','m_7378_','m_252804_','m_6198_']);
  contains('LimboSurvey',['expedition_exchange:limbo_folio','minecraft:written_book']);
  contains('LimboEncounter',['reverse','attune','grace','annotated','roster','sharedNote','sheltered','dismissOrphans']);
  contains('LimboWeather',['LimboTide','LimboImages']);
  contains('LimboTide',['expedition_exchange:limbo_tide','RelicWorkshop','GradedCare']);
  contains('ServiceAnvil',['LimboWeather','LimboTide','mend']);
  contains('LimboDuel',['observeSwing','LimboEncounter','bearing','guarded','advice','trackShield','recovering','miss']);
  contains('mixin/MonolithTrialMixin',['MonolithAggroGoal','m_26888_','selector','guardedFromGaze','gazeTargets']);
  contains('LimboTrial',['guardedFromGaze','gazeTargets','sheltered']);
  contains('LimboScene',['LimboDuel','LimboImages','LimboWeather']);
  contains('LimboTrial',['LimboScene','survey','book','reverse','LimboField','LimboImages','echo','shore','rules','relics']);
  contains('LimboShore',['expedition_exchange:limbo_echoes','available','waitTicks','collect']);
  contains('LimboField',['LimboNotes','chapters','readPage']);
  contains('LimboNotes',['LimboSurvey','entry']);
  contains('LimboField',['LimboTrail','LimboShore','echo','route']);
  contains('LimboTrail',['LimboImages','LimboGuard','LimboShore','observe']);
  contains('LimboScene',['LimboCover','finish','advice','feedback','m_21254_','SHIELD_BLOCK']);
  contains('LimboTrial',['LimboInk','LimboFinale','offerInk','annotation','sift','still','confirm','cancel']);
  contains('LimboScene',['LimboFinale','impact','stroke','perfect']);
  contains('LimboDrift',['eye','exit','LimboTide']);
  contains('LimboCurrent',['LimboReserve','LimboDrift','sample','grant','pay']);
  contains('LimboWeather',['LimboCurrent','LimboDrift','still','escapeOption']);
  contains('LimboReserve',['expedition_exchange:limbo_crystals','gain','spend','canSpend']);
  contains('LimboArchive',['expedition_exchange:limbo_archive','guide','schedule','record']);
  contains('LimboExcursion',['LimboImages','LimboRiddle','LimboArchive','render','play']);
  contains('LimboImages',['stage','LimboBackdrop']);
  contains('LimboBackdrop$Piece',['block_state','transformation','worldX','worldZ']);
  contains('LimboRiddle',['facing','sample','listening']);
  contains('LimboActs',['sample','mirror','LimboArchive','SEAL']);
  contains('LimboScene',['LimboActs','arena','enroll']);
  contains('LimboTrial',['explore','journal','LimboActs','LimboArchive']);
  contains('LimboGuard',['LimboTide','LimboSurvey','ArmorSets','protection']);
  contains('PartEffects',['LimboGuard','strongest','SuitEffects']);
  contains('SuitGuide',['LimboGuard','limbo relics']);
  const grades=config.modules.master_materials?payload('expedition_exchange/materials').materials:[];
  contains('GradedMarket',['SGear_Grade','materials','minecraft:paper',...grades.map(g=>g.material)]);
  contains('GradedCare',['GradedMarket','WorkshopCare','create:sturdy_sheet','points']);
  contains('GradedMarket$Native',['MaterialInstance','getGrade']);
  contains('TradeDesk',['GradedMarket']);
  contains('TradeReceipt',['GradedMarket']);
  contains('YieldPreview',['GradedMarket']);
  contains('ServiceAnvil',['GradedCare','ForgeGuide']);
  contains('CareerOrders',['GradedMarket']);
  contains('Exchange',['materials','SGear_Grade']);
  const weaves=payload('expedition_exchange/weaves');
  assert.equal(weaves.rules.length,30);
  contains('Weaves$Effect',weaves.rules.map(r=>r.effect));
  contains('Weaves$Material',weaves.rules.flatMap(r=>r.parts.map(p=>p.split('/')[1])));
  contains('Exchange',['PartEffects','PartGuide','weaves']);
  contains('SilentParts$Native',['MaterialManager','isUnbreakable','isExampleGear','isValidGear','hasLockedStats','isBroken','getConstructionParts',
    'getMaterials','getMaterialId','allowedInPart','HARVEST_SPEED','MAGIC_ARMOR','REPAIR_EFFICIENCY']);
  contains('PartEffects',['LivingHurtEvent','FakePlayer','wear','resist','chance','protection']);
  contains('mixin/PartWearMixin',['onBlockDestroyed','attemptDamage','workWear']);
  contains('PartGuide',['bag','compare','loose']);
  contains('SilentParts$Native',['getGrade','lower']);
  contains('Weaves$Quality',['NONE','SS','SSS','MAX']);
  contains('GearRepair$Native',['getRepairValue','canRepair','getRepairMaterials','getDamageToRepair','getRepairEfficiency',
    'repairFactorAnvil','missingRepairKitEfficiency','REPAIR_EFFICIENCY','getTier','RepairPlan']);
  contains('ServiceAnvil',['GearRepair']);
  contains('RepairPlan',['round','estimate']);
  const suits=payload('expedition_exchange/suits');
  assert.equal(suits.sets.length,7);
  contains('ArmorSets$Family',suits.sets.map(s=>s.family));
  contains('ArmorSets',['minecraft:unbreaking','ArmorTags']);
  contains('Exchange',['SuitEffects','SuitGuide','attributesMatch']);
  contains('SuitBag',['suggest','canEquip','bound','SuitGuide','details']);
  contains('SuitEffects',['OnDatapackSyncEvent','PlayerLoggedInEvent','LivingEquipmentChangeEvent',
    'PlayerRespawnEvent','PlayerChangedDimensionEvent','LivingFallEvent','LivingHurtEvent','setDistance',
    'setAmount','BLOCK_REACH','SWIM_SPEED','reconcile','consistent','FakePlayer']);
  assert(!/TickEvent|setBaseValue|setItemSlot|setHealth|setTag|setDamageValue|setCanceled/.test(
    jar.read(prefix+'SuitEffects.class').toString('latin1')));
  const relics=payload('expedition_exchange/relics');
  const wheels=config.modules.precision_supply?payload('expedition_exchange/wheels').orders:[];
  if(config.modules.precision_supply)assert.deepEqual(wheels,[{"job":"machinist","level":3,"emeralds":3,"input":{"item":"create:andesite_alloy","count":3},"result":{"item":"create:cogwheel","count":10},"uses":2,"xp":5}]);
  contains('Catalog',['wheels','WheelOrder']);
  const farm=config.modules.farm_orders?payload('expedition_exchange/farm'):{orders:[],demand:[]};
  if(config.modules.farm_orders)assert.deepEqual([farm.orders.length,farm.demand.length],[3,3]);
  contains('Catalog',['farm','FarmOrders']);
  contains('FarmOrders',['engineer','machinist','outfitter','reserve','extend','plan',
    ...farm.orders.map(o=>o.result.item),...farm.demand.map(o=>o.goods.item.split(':')[1])]);
  contains('TradeDesk',['orders farm','FarmOrders','KitchenPrep']);
  contains('TradeDesk',['PastureDesk','RoomPlan']);
  contains('Exchange',['DepotDesk','DepotTransfer']);
  contains('Catalog',['depot','DepotRules']);
  contains('Catalog',['taskMinutes','DepotTask','tasks']);
  contains('DepotTask',['FarmOrders','StationPlan','chiseled_bookshelf','glass_pane','depot plan']);
  contains('DepotTickets$Inspection',['DepotTask','StationTrip','covers']);
  contains('TaskDesk',['TaskStock$History','DepotTransfer','StationDesk','commands','inspect','topUp']);
  contains('TaskParcels',['PackageItem','getContents','getAddress','plainManifest','OrderId','LinkIndex','Index','Slot']);
  contains('TaskStock',['Parcel','Part','count','difference','after']);
  contains('StationSurvey',['TaskParcels','TaskStock','DepotTask','StationPlan','preview']);
  contains('DepotDesk',['TaskDesk']);
  contains('DepotTransfer',['TaskDesk']);
  contains('StationSurvey',['BrewPlan','BrewRoutes']);
  contains('Exchange',['CareDesk','MarketDesk']);
  contains('MarketDesk',['MarketRoutes','MarketPlan','MarketVisits','TradeWithVillagerEvent','MerchantMenu','expedition_exchange:travelling_stock']);
  contains('MarketRoutes$Crusher',['CrusherRecipe','immersiveengineering:crusher/glowstone']);
  contains('MarketRoutes$Wheel',['CrushingRecipe','create:crushing/glowstone']);
  contains('CoastPond',['MarketGoods','quote','absent']);
  contains('Exchange',['OrchardDesk','orchard']);
  contains('Catalog',['OrchardPlan','orchard']);
  contains('MarketDesk',['market orchard','OrchardDesk','OrchardPlan']);
  contains('OrchardDesk',['Expedition Exchange orchard','OrchardRoutes','RationRecipes','depot plan build nursery']);
  contains('OrchardRoutes$Engineering',['SawmillRecipe','FermenterRecipe','ClocheRecipe','secondaryStripping','secondaryOutputs']);
  contains('OrchardRoutes$Create',['CompactingRecipe','MixingRecipe','expedition:grove_','BenchPlan']);
  contains('StationPlan',['OrchardPlan','boards']);
  contains('StationSurvey',['OrchardPlan','nursery','OrchardRoutes']);
  contains('StationSurvey$Workshop',['OrchardRoutes','cut']);
  if(config.modules.field_orchard && config.modules.orchard_processing && config.modules.field_market && config.modules.field_care && config.modules.field_brewing)
    assert.deepEqual(payload('expedition_exchange/orchard'),{schema:1,orchard:[{oak:1,dark:4,apples:4}]});
  contains('Exchange',['coast mix=','CoastRoutes']);
  contains('Catalog',['CoastPlan','coast']);
  contains('MarketDesk',['MarketGoods$Shop','CoastRoutes','market coast']);
  contains('CoastRoutes',['ForgeMachines','RationRecipes','coast_wrap_','SmokingRecipe']);
  contains('CoastPlan',['minecraft:cod_bucket','minecraft:pufferfish_bucket','minecraft:salmon_bucket','minecraft:tropical_fish_bucket']);
  contains('ProvisionOrder',['CoastPlan','ready']);
  contains('StationSurvey',['CoastPlan','kitchen']);
  if(config.modules.field_rations && config.modules.field_departure && config.modules.field_market && config.modules.field_care && config.modules.field_brewing && config.modules.field_coast)
    assert.deepEqual(payload('expedition_exchange/coast'),{"schema":1,"coast":[{"cod":3,"bucket":2,"kelp":2}]});
  contains('Catalog',['MarketPlan','MarketGoods','market','wandering']);
  if(config.modules.field_market && config.modules.field_brewing && config.modules.field_care)
    assert.deepEqual(payload('expedition_exchange/market'),{"schema":1,"market":[{"minutes":10,"bottles":5}]});
  if(config.modules.wandering_barter)
    assert.deepEqual(payload('expedition_exchange/wandering'),{"schema":1,"wandering":[{"emeralds":2,"input":"minecraft:honeycomb","units":2,"output":"minecraft:pufferfish","count":1,"uses":2},{"emeralds":1,"input":"minecraft:honey_bottle","units":1,"output":"minecraft:fermented_spider_eye","count":2,"uses":2}]});
  contains('CareDesk',['MobEffectInstance','CareProcessing','CarePlan','LivingEntityUseItemEvent$Start']);
  contains('CareProcessing$Factory',['EmptyingRecipe','MixingRecipe','getFluidIngredients']);
  contains('CareProcessing$Engineering',['FermenterRecipe','LineCost']);
  contains('JourneyBook',['Honey','Milk','Care']);
  contains('JourneyLog',['CarePlan']);
  contains('Catalog',['CarePlan','care']);
  if(config.modules.field_care)assert.deepEqual(payload('expedition_exchange/care'),{schema:1,care:[{honey:1,milk:1}]});
  contains('BrewDesk',['BrewPlan','BrewRoutes','BrewGarden','CustomPotionEffects','DepartureBag']);
  contains('BrewRoutes$Engineering',['MixerRecipe','BottlingMachineRecipe','MetalPressRecipe','LineCost']);
  contains('BrewRoutes$Create',['allowBrewingInMixer','PotionMixingRecipes','PotionFluidHandler']);
  contains('BrewGarden$Cloche',['ClocheRecipe']);
  contains('Catalog',['BrewPlan','brewing']);
  if(config.modules.field_brewing)assert.deepEqual(payload('expedition_exchange/brewing'),{schema:1,brewing:[{batch:3}]});
  contains('FieldAtlas',['veinData','dimension','adjacent','headline']);
  contains('FieldAtlas$Pending',['claim','forget','reset']);
  contains('AtlasDesk',['FieldAtlas','TravelRecord','AtlasDesk$Reading','manuscript','claim','AtlasDesk$Notice']);
  contains('AtlasTrades',['AtlasTrades$Deal','learnedFrom','opened','reserve']);
  contains('AtlasCraft$Manual',['ShapedRecipe','ShapelessRecipe','BenchPlan','fluffy_feather']);
  contains('AtlasCraft',['BookBinding','pulp','prepare']);
  contains('StationSurvey',['AtlasCraft']);
  contains('TradeReceipt',['AtlasTrades']);
  contains('WorkshopPrices',['AtlasTrades']);
  contains('Exchange',['AtlasDesk']);
  contains('Catalog',['FieldAtlas','atlas']);
  if(config.modules.field_atlas)assert.deepEqual(payload('expedition_exchange/atlas'),{schema:1,atlas:[{points:8}]});
  contains('BookBinding$Route',['BenchPlan','ShapelessRecipe','library_cloth','farm_paper','library_hemp','library_flax']);
  contains('BookBinding$Press',['CompactingRecipe','getFluidIngredients','getRequiredAmount','matchesFluid']);
  contains('StationPlan',['BookBinding','prepare']);
  contains('BatchDesk',['TaskStock$History','DepotTransfer','StationDesk','inspect','topUp','batchLimit']);
  contains('BatchPlan',['StationPlan','DepotTask','parseOne','palette']);
  contains('BatchPlan$Bill',['topUp','edits','needs','delivered','earlier','BatchPlan$Overlap']);
  contains('StationSurvey',['BatchPlan','TaskParcels','scan','BatchReport']);
  contains('DepotTickets$Inspection',['BatchPlan','accepts']);
  contains('DepotDesk',['BatchDesk']);
  contains('DepotTransfer',['BatchDesk']);
  contains('Catalog',['BatchPlan','batches']);
  if(config.modules.batch_lists)assert.deepEqual(payload('expedition_exchange/batches'),{schema:1,batches:[{limit:4}]});
  if(config.modules.task_lists)assert.deepEqual(payload('expedition_exchange/tasks'),{schema:1,tasks:[{minutes:10}]});
  contains('StationPlan',['PasturePlan','FarmOrders','KitchenPrep','BenchPlan','RoomPlan','topUp']);
  contains('StationSurvey',['StationPlan','PastureDesk','StationTrip','SupplyDesk','DepartureBag','JourneyBook','CampMeal']);
  contains('StationTrip',['ProvisionOrder','DepartureLights','afterFluid','missingMeals','StationPlan']);
  // Forge 1.20.1 reobfuscates HoverEvent.Action.SHOW_TEXT in the shipped jar.
  contains('StationDesk',['StationSurvey','StationPlan','topUp','HoverEvent$Action','f_130831_','m_131144_']);
  contains('DepotDesk',['StationTrip','StationDesk']);
  contains('DepotTransfer',['StationDesk','StationTrip']);
  contains('Catalog',['StationRules','stations']);
  if(config.modules.station_demand)assert.deepEqual(payload('expedition_exchange/stations'),{schema:1,stations:[{radius:8,baskets:1}]});
  contains('WorkshopBatch',['BenchPlan','combined','MidProbe','drawing','inBag']);
  contains('WorkshopFlow',['StationTrip','BatchPlan','shortAfter','depot batch edit']);
  contains('StationSupply',['HaulBag','PackingPlan','ProvisionOrder','forGap','reserveRepair']);
  contains('StationTrip',['StationSupply','forGap','prepared']);
  contains('StationPlan',['protection','inBag','packing']);
  contains('WorkshopDesk',['WorkshopFlow','link','eat']);
  for(const cls of ['WorkshopBatch','WorkshopFlow','StationSupply','StationSupply$Prepared','BookBinding','BookBinding$Route','BookBinding$Press','BatchPlan','BatchPlan$Bill','BatchDesk','StationPlan','StationDesk','StationSurvey','StationSurvey$Workshop','StationTrip','TaskStock','TaskStock$History','TaskParcels','TaskDesk','DepotTask']){
    const bytes=jar.read(prefix+cls+'.class').toString('latin1');
    assert(!/TickEvent|insertItem|extractItem|getCapability|setBlockAndUpdate|removeBlock|addFreshEntity/.test(bytes));
  }
  contains('DepotInventory',['DepotPlan','Conflicting route','DepotRules']);
  contains('DepotInventory$Row',['misplaced','offered','fits']);
  contains('DepotTickets$Target',['WeakReference','matches','owns']);
  contains('DepotDesk',['depot','check','filter','send','cancel','DepotFilters','DepotTransfer','SUGGEST_COMMAND']);
  contains('DepotFilters',['FilterItemStack','Blacklist','RespectNBT','Items','Address','ForgeCaps','PackageItem','ItemStackHandler']);
  contains('DepotRules$Lane',['wheat_seeds','honeycomb','flax_string','_wool','DepartureLights','FieldRation','FieldFind']);
  contains('DepotTransfer',['DepotPlan','DepotTickets$Inspection','DepotInventory','DepotTickets','BarrelBlockEntity','LootTable','JourneyLog','SupplyRefill','RightClickBlock','ChestMenu']);
  contains('DepotTransfer$Goods',['ForgeCaps','RefillPlan$Cell']);
  contains('SupplyRefill',['DepotTransfer']);
  for(const cls of ['DepotDesk','DepotTransfer','DepotTransfer$Access','DepotFilters']){
    const bytes=jar.read(prefix+cls+'.class').toString('latin1');
    assert(!/TickEvent|insertItem|extractItem|getCapability|setBlockAndUpdate|removeBlock|addFreshEntity/.test(bytes));
  }
  if(config.modules.base_depot)assert.deepEqual(payload('expedition_exchange/depot'),{schema:1,depot:[{seconds:30,capacity:64}]});
  contains('RoomPlan',['BenchPlan','project','pledged','minecraft:honeycomb','_bed','_carpet','item_frame','candle']);
  contains('PastureDesk',['PasturePlan','minecraft:bucket','allocate']);
  contains('PasturePlan$Herd',['wheat_seeds','beetroot_seeds','dandelion','potato']);
  assert(!/TickEvent|setAge|setInLove|setSheared|setItemSlot|setCount|getChunk/.test(jar.read(prefix+'PastureDesk.class').toString('latin1')));
  contains('KitchenPrep',['allocate','cook','detail','keep']);
  contains('KitchenPrep$Route',['expedition:farm_cookie','baked_potato_from_smoking','dried_kelp_from_smoking','ForgeMachines','BenchPlan']);
  contains('WorkshopPrices',['wheelOffer','WheelOrder']);
  contains('Exchange',['PrecisionDesk']);
  contains('PrecisionDesk',['precision','PrecisionRecipes','PrecisionPlan','WheelOrder','outcomes','continuous','arm']);
  contains('PrecisionRecipes$Create',['resultPool','getChance','getStack','getSequence','getProcessedItem','getRequiredHeldItem','shouldKeepHeldItem','getTransitionalItem','getLoops']);
  contains('PrecisionRecipes',['crafting/kinetics/mechanical_arm','forge:plates/brass','large_cogwheel_from_little','crafting/kinetics/shaft']);
  contains('ArmDesk',['finish','budget','mechanical_arm']);
  contains('ForgeDesk',['assembly','remaining','ArmDesk','PrecisionDesk','mechanisms']);
  contains('TradeDesk',['wheelOffer','precision arm','OrderBench']);
  contains('TradeReceipt',['OrderBench','lookup']);
  contains('TradeReceipt$Totals',['OrderBench$Snapshot','inputs']);
  contains('OrderBench',['BenchPlan','project','batches','ShelfGuide','hasCraftingRemainingItem']);
  contains('PrecisionDesk',['FactoryDesk','commands','metal','precision parts']);
  contains('ArmDesk',['FactoryDesk','FactorySupply','combinedFee']);
  contains('TradeDesk',['FactoryDesk','link']);
  contains('ShelfGuide',['precision parts ']);
  contains('FactoryDesk',['FactoryRecipes','FactorySupply','FactoryPlan','BenchPlan','project','lookup','parts','order','vacuum','tube','advanced']);
  contains('FactoryPlan',['alternate','take','expand','plate','brass_ingot','component_electronic_adv','create:electron_tube','immersiveengineering:electron_tube']);
  contains('FactoryPlan$Method',['LineCost','draw']);
  contains('FactorySupply',['active','electrician','gunsmith','engineer','create:polished_rose_quartz']);
  contains('FactoryRecipes',['materials/electron_tube','materials/rose_quartz','expedition:bill_electron_tubes',
    'blueprint/electron_tube','blueprint/component_electronic_adv','KineticRoute','hammering','forge:stripped_logs']);
  contains('FactoryRecipes$Engineer',['MetalPressRecipe','findRecipe','getTotalProcessEnergy','getTotalProcessTime',
    'BlueprintCraftingRecipe','getBaseIngredient','blueprintCategory']);
  contains('FactoryRecipes$Kinetic',['ManualApplicationRecipe','getProcessedItem','getRequiredHeldItem',
    'shouldKeepHeldItem','SandPaperPolishingRecipe','MixingRecipe','getRequiredHeat','getChance','getFluidResults']);
  contains('FactoryDesk',['wires','WirePlan','comparison','MECHANICAL','HAND']);
  contains('FactoryRecipes',['WirePlan','blueprint/component_electronic','strip','grid']);
  contains('FactoryRecipes$Engineer',['TurnAndCopyRecipe','isQuarterTurn','getCopyTargets']);
  contains('FactoryRecipes$Kinetic',['MechanicalCraftingRecipe','CuttingRecipe']);
  contains('WirePlan',['expedition:mechanical_electronic','crafting/strip_','wirecoil_steel','wirecoil_redstone','forge:fiber_hemp']);
  contains('ArcRates',['wire_lead','ingot_lead']);
  contains('YieldPreview',['strip','WirePlan']);
  contains('TradeReceipt',['WireMarket','listed','FactoryRecipes']);
  contains('TradeReceipt$Totals',['WireMarket','consistent','comparison']);
  contains('WorkshopPrices$Offer',['nativeOffer']);
  contains('WireMarket',['nativeOffer','FactoryPlan','produce']);
  assert.deepEqual(JSON.parse(text('machine-costs.json')),require('./exchange/src/main/resources/machine-costs.json'));
  for(const file of ['plant-costs.json','plant-parts.json'])
    assert.deepEqual(JSON.parse(text(file)),require('./exchange/src/main/resources/'+file));
  contains('PlantDesk',['plants','move','diesel','steel','arc','mine','PlantLive','canStrip','flow','recycle','ArcOrders']);
  contains('PlantLive',['getByUniqueName','getStructure','findRecipe','dieselGen_output','excavator_consumption','getBurnTime']);
  contains('PlantWheel',['CRUSHING','getRollableResults','getChance']);
  contains('LimboImages',['displayScale']);
  contains('MachineDesk',['machines','MachinePlan','canStrip','service','reuse']);
  contains('MachinePlan',['machine-costs.json','ordered','replace']);
  contains('FactoryRecipes',['StrictNBTIngredient','canStrip','machine']);
  contains('FactoryRecipes$Engineer',['IngredientFluidStack','getAmount']);
  for(const cls of ['PlantPlan','PlantDesk','PlantLive','PlantWheel','PlantCost','MachinePlan','MachineDesk','WireMarket','WirePlan','WirePlan$Grid','FactoryPlan','FactoryDesk','FactorySupply','FactoryRecipes','FactoryRecipes$Engineer','FactoryRecipes$Kinetic']){
    const bytes=jar.read(prefix+cls+'.class').toString('latin1');
    for(const name of ['consumeInputs','rollResults','awardRecipes','setItem','setChanged','m_41774_','m_41776_',
        'manualApplicationRecipesApplyInWorld','net/minecraft/world/entity/npc/Villager'])
      assert(!bytes.includes(name),cls+' must stay read-only: '+name);
  }
  const precision=jar.read(prefix+'PrecisionRecipes$Create.class').toString('latin1');
  for(const word of ['rollResult','nextFloat','RandomSource','advance'])assert(!precision.includes(word),word);
  const jobs=payload('expedition_exchange/careers').orders.concat(extra,outfits,books,wheels);
  contains('ArmorBench',['isAllowedOnBooks','minecraft:enchanted_book','bookCandidate','improves']);
  contains('MasterBooks',['silk_touch','efficiency','respiration','feather_falling','blast_protection']);
  contains('RelicWorkshop',['dimdoors:world_thread','enigmaticlegacy:etherium','depth_strider']);
  contains('WorkshopCare',['assess','restore','affixes','gems']);
  contains('SalvageEstimate',['getSalvageCounts','findMatch','fullCharge']);
  const quote=jar.read(prefix+'SalvageEstimate.class').toString('latin1');
  for(const op of ['salvageItem','RandomSource','getBestPossibleSalvageResults'])assert(!quote.includes(op),op);
  const demand=payload('expedition_exchange/demand').demand;
  const barter=payload('expedition_exchange/barter');
  assert.deepEqual([barter.support.item,barter.support.count,barter.goods.item,barter.goods.count,barter.emeralds,barter.uses,barter.xp],
    ['minecraft:bone',8,'minecraft:rotten_flesh',24,1,3,4]);
  contains('Catalog',['withBarter','barter','minecraft:rotten_flesh']);
  contains('TradeDesk',['opened','orders hand','orders bag','orders master','bookCandidate','select','MerchantMenu']);
  contains('Trail',['minecraft:inventory_changed','items','remaining']);
  contains('Catalog$Demand',['minecraft:emerald','present','matches']);
  const service=payload('expedition_exchange/service').service;
  const targets=new Set(service.flatMap(s=>s.targets));
  assert.deepEqual([service.length,targets.size],[5,14]);
  for(const set of relics.sets)for(const rule of relics.upgrades)for(const slot of rule.slots){
    const item=set.family+'_'+slot;
    targets.add(item);
    paths.push(item);
  }
  assert.deepEqual([targets.size,paths.length,new Set(paths).size,books.length],[26,39,20,5]);
  contains('ServiceAnvil',['AnvilUpdateEvent','setMaterialCost','setCost','setOutput','preview']);
  contains('ArcBalance',['withSize','getMatchingStacks','ArcRates']);
  contains('mixin/MixerPowerMixin',['writeSaveNBT','readSaveNBT','getMaxEnergyStored','serializeNBT','deserializeNBT']);
  contains('MixerPower',['expedition_exchange:mixer_energy','averageInsertion','averageExtraction']);
  contains('mixin/ArcReservationMixin',['processFinish','payable','clearProcess','cancel']);
  contains('ArcReservation',['getConsumedAdditives','getInputAmounts','getInputSlots','ArcDebit']);
  contains('mixin/DieselStateMixin',['consumeTick','recipeGetter','exchange$countdown','exchange$burnTime']);
  contains('mixin/DieselPowerMixin',['tickServer','empty','supply','debit']);
  contains('mixin/PlantWorkMixin',['doProcessTick','processFinish','draw','finish']);
  contains('mixin/PlantFluidMixin',['outputFluid','fill','processFinish','drain']);
  contains('PlantMeter',['getSafeBE','getState','extractEnergy','fill','start','watch','clear','pair','status','logout']);
  contains('mixin/ProcessFlowMixin',['canProcess','fits','item','fluid','power']);
  contains('mixin/ProcessStepsMixin',['tickServer','work']);
  contains('mixin/OutletFlowMixin',['multiblockFluidOutput','startPush','push','afterPush']);
  contains('mixin/WireFlowMixin',['transferPower','transfer','available']);
  contains('mixin/PortFlowMixin',['drain','pull','fill','supply']);
  contains('mixin/ConnectorLoadMixin',['tickServer','load']);
  contains('mixin/ConnectorDrawMixin',['extractEnergy','load','receiveEnergy','deposit']);
  contains('GridLinks',['getConnectors','balanced','getRequestedEnergy','isSink']);
  contains('PlantLive',['BranchPlan','TrunkPlan']);
  contains('mixin/WireFlowMixin',['pathLoad','addTo','segment']);
  contains('mixin/PumpFlowMixin',['exchange$pumpFE','exchange$pumpTank','extractEnergy','outputFluid','debit','intake']);
  contains('mixin/PumpPortMixin',['fill','drain']);
  contains('mixin/ClocheSaveMixin',['exchange$clocheSave','tickServer','ClocheCheckpoint','changed','growth']);
  contains('ClocheCheckpoint',['changed','energy','water']);
  contains('PumpHooks',['extractEnergy','drain','fill','outputFluid']);
  contains('GridTraffic',['route','feed','offer']);
  contains('PlantMeter',['stock','compare','PumpGauge']);
  assert.deepEqual(payload('expedition_exchange/loadout'),{schema:1,page:6,slots:2});
  assert.deepEqual(payload('expedition_exchange/fitting'),{schema:1,parts:2,recipe:'silentgear:swap_gear_part'});
  assert.deepEqual(payload('expedition_exchange/receipts'),{schema:1,minutes:10,slots:6});
  assert.deepEqual(payload('expedition_exchange/decisions'),{schema:1,page:6,parts:2,spares:1});
  contains('Exchange',['LoadoutDesk','gear swap','PartFit','FitReceipt','PartRecipe','GearPlanMenu','gear plan']);
  contains('Exchange',['GearReceipt','clear']);
  contains('mixin/AnvilShiftMixin',['exchange$currentShift','quickMoveStack','m_7648_','beginShift','finish']);
  contains('GearReceipt$Shift',['GearOutcome$QuickTake','finish','m_41613_','m_41619_']);
  contains('GearReceipt',['GearReceiptView','AnvilRepairEvent','getLeft','getRight','getOutput','GearOutcome$Takes',
    'PlayerLoggedOutEvent','PlayerChangedDimensionEvent','PlayerRespawnEvent','ServerStoppedEvent','fromPlan','fromService','fromSwap']);
  contains('GearOutcome$Budget',['restore','waitForFullStack','allocated','fees']);
  contains('GearReceiptView',['GearOutcome$Balance','positions','GearOutcome$State','experienceLine','diff']);
  contains('RepairDesk',['GearReceipt','fromService']);
  contains('LoadoutDesk',['GearReceipt','fromSwap']);
  contains('GearPlanMenu',['GearReceipt','fromPlan','repair','replace','check','clear']);
  contains('GearPlanMenu',['commands','GearPlanScan','GearPlanReport','part','spare','plus','mark','details','mix']);
  contains('GearPlanScan',['canEquip','suitable','PartRecipe','FitReceipt','refit','lowFaraday','LoadoutReview','LoadoutCost$Bill','PartGuide']);
  contains('GearDecision',['serviced','Reserve','lighter','upgrades','hints']);
  contains('RepairRoster$Row',['advised','waitForFullStack']);
  contains('GearPlanReport',['GearFeedback','remember','materials','gear fit check']);
  contains('PartFit',['GearPlanMenu','fitLink']);
  contains('LoadoutDesk',['GearPlanMenu','slotCommand']);
  contains('PartFit',['PartRecipe','PartFitPlan','FitReceipt','LoadoutDesk','fitted','canEquip','bound','compare']);
  contains('PartGuide',['PartFitPlan','gear fit 37']);
  contains('PartRecipe',['silentgear:swap_gear_part','GearPartSwapRecipe','TransientCraftingContainer','PartContinuity','SilentParts','grid',
    'm_44043_','m_44015_','m_5874_','m_7457_']);
  contains('FitReceipt$Order',['prediction','SilentParts','matches','CraftingContainer']);
  contains('FitReceipt',['PlayerChangedDimensionEvent','PlayerRespawnEvent','ItemCraftedEvent','SGear_UUID','LoadoutReview','actual']);
  contains('LoadoutDesk',['LoadoutScan','LoadoutReview','LoadoutCost','commands','with','details','mix','GearRepair','PartGuide','GearFeedback']);
  contains('LoadoutScan',['canEquip','eligible','SilentParts','SuitEffects','FieldWear','FieldSupplies','PartEffects','LimboGuard','m_41777_']);
  contains('LoadoutReview',['power','maintenance','materials','protection','chance']);
  contains('LoadoutReview$Effects',['strongest','protection','chance']);
  contains('LoadoutFrame',['preview','compatible','at','source']);
  contains('LoadoutCost$Bill',['RepairShelf','RepairRoster','compare']);
  contains('LoadoutCost',['ServiceAnvil','fees','materials','RepairDesk']);
  contains('SuitBag',['gear swap']);
  contains('FieldPack',['gear swap']);
  assert.deepEqual(payload('expedition_exchange/roster'),{schema:1,low:20,critical:5});
  contains('Exchange',['RepairDesk','RepairWatch','service set']);
  contains('RepairWatch',['PlayerTickEvent','PlayerLoggedOutEvent','inspect','stop','m_41777_']);
  contains('RepairDesk',['ServiceAnvil','RepairRoster','RepairShelf','service watch','service set mix','details']);
  contains('RepairShelf',['GradedMarket','GradedCare','ServiceAnvil','ForgeGuide','GearRepair','m_6832_']);
  contains('RepairRoster',['ordinary','vanilla','mixed','bounded','solve','WorkshopCare']);
  contains('GearRepair$Native',['roster','looseRoutes','canRepair','getGrade','getRepairMaterials']);
  for(const cls of ['OutlookDesk','OutlookHistory','OutlookPlan','OutlookResearch','TravelDesk','TravelFrame','TravelFrame$Reader','TravelRecord','TravelView','TravelReport$Builder',
      'CrewDesk','CrewPersonal','CrewPersonal$Kit','CrewRules','CrewPlan','CrewBill','SupplyTeams','GoalSurvey','GoalRoster','GoalDesk','GoalLimbo','GoalBook','RepairWatch','RepairShelf','RepairDesk','RepairRoster','RepairRoster$Path','LoadoutDesk','LoadoutReview','LoadoutReview$Effects','LoadoutCost','LoadoutCost$Bill','LoadoutScan','LoadoutFrame','PartFit','PartRecipe','PartFitPlan','FitReceipt','FitReceipt$Sample','FitReceipt$Order',
      'GearDecision','GearDecision$Reserve','GearDecision$Facts','GearPlanMenu','GearPlanScan','GearPlanReport',
      'CampMeal','RationShelf','RationRecipes','RationRecipes$Create','FieldRation',
      'GearReceipt','GearReceiptView','GearOutcome','GearOutcome$Budget','GearOutcome$Piece','GearOutcome$Takes','GearOutcome$Experience']){
    const pool=jar.read(prefix+cls+'.class').toString('latin1');
    for(const method of ['setMaterialCost','giveExperienceLevels','setStackInSlot','m_41774_','m_41721_','m_6749_'])
      assert(!pool.includes(method),cls+' should never debit the inventory: '+method);
  }
  contains('Exchange',['TripCrew','FieldMachines','logistics','field bottlers=','SupplyRefill','JourneyLog']);
  // Follow nested types and lambdas in the packaged artifact as well as the source checks.
  for(const entry of classes.filter(name=>name.startsWith(prefix))){
    const name=entry.slice(prefix.length);
    if(!/^(Crew(?:Bill|Desk|Personal|Plan|Rules)|SupplyTeams)(?:\$\w+)?\.class$/.test(name))continue;
    const pool=jar.read(entry).toString('latin1');
    const denied=['getPersistentData','net/minecraft/nbt/CompoundTag','ServerTickEvent','PlayerTickEvent','net/minecraft/commands/arguments/EntityArgument'];
    if(!name.startsWith('CrewPersonal'))denied.push('GoalBook','GoalRoster','GoalSurvey','Bestiary$Journal','Discovery$Journal','LimboSurvey','LimboArchive');
    else denied.push('net/minecraft/server/players/PlayerList','CrewPlan$Edit');
    if(!/^Crew(?:Desk|Personal)/.test(name))denied.push('net/minecraft/server/level/ServerPlayer','net/minecraft/world/item/ItemStack');
    for(const type of denied)assert(!pool.includes(type),name+' unexpected access to '+type);
  }
  contains('DepartureDesk',['PackingDesk','currentCommand','route']);
  contains('PackingDesk',['TravelRecord','PackingPlan','HaulBag','JourneyBook','GoalDesk','JourneyDesk',
    'PackingSplit','HaulDeals','RationRecipes','CrewPersonal$Kit','trip pack','split']);
  contains('HaulBag',['SampleCover','remainingTarget','sampleCost','PackingPlan']);
  contains('ResupplyPlan',['ProvisionOrder','HaulPlan$Planner','FLUID','POWDER','afterFluid','gaps']);
  contains('ResupplyIntent',['JourneyBook','TravelRecord','limit','ceiling','active']);
  contains('RefillRequests$Request',['ResupplyIntent']);
  contains('SupplyRefill',['ResupplyIntent','PackingPlan','HaulBag','limit','unavailable','noSpace','full']);
  contains('PackingDesk',['ResupplyPlan','SupplyDesk','trip pack','line']);
  contains('SupplyDesk',['PackingDesk','ResupplyPlan']);
  contains('JourneyDesk',['trip pack line','HaulBag','ResupplyPlan']);
  contains('PackingPlan',['GoalSurvey','GoalBook','GoalLimbo','TravelRecord$Focus']);
  contains('PackingTool',['ShapedRecipe','ShapelessRecipe','RationRecipes','forge:ingots/copper','forge:gems/amethyst','forge:rods/wooden']);
  contains('PackingSplit',['HaulMarket','FieldRation','Departure','FieldFind']);
  for(const entry of classes.filter(name=>name.startsWith(prefix+'Packing') || name.startsWith(prefix+'NextAdvice') || name.startsWith(prefix+'SurvivalFlow') || name.startsWith(prefix+'DepartureCheck') || name.startsWith(prefix+'SampleCover'))){
    const pool=jar.read(entry).toString('latin1');
    for(const method of ['SupplyTeams','SupplyRefill','PlayerTickEvent','ServerTickEvent','getPersistentData',
        'broadcastSystemMessage','setItem','giveExperienceLevels','deliver','setStackInSlot','teleportTo','getChunk',
        'getBlockEntity','setSpecialPriceDiff','increaseUses','putUUID','putString','putBoolean','getOrCreateTag'])
      assert(!pool.includes(method),entry+' unexpected write or outside lookup '+method);
  }
  contains('Catalog',['outlook','outlookPage']);
  contains('DepartureDesk',['OutlookDesk','commands']);
  for(const cls of ['GoalDesk','HaulDesk','JourneyDesk','TravelDesk','DiscoveryDesk'])contains(cls,['OutlookDesk','link']);
  contains('OutlookDesk',['OutlookResearch','OutlookPlan','OutlookHistory','GoalSurvey','SUGGEST_COMMAND','traces copy']);
  contains('OutlookResearch',['Discovery','copy','GoalBook','plan','qualifies','Claims']);
  contains('OutlookHistory',['JourneyBook','TravelRecord','TravelView','available']);
  contains('OutlookPlan',['GoalRoster','GoalLimbo','TravelRecord$Focus']);
  assert.deepEqual(payload('expedition_exchange/outlook'),{schema:1,outlook:[{pageSize:5}]});
  for(const entry of classes.filter(name=>name.startsWith(prefix+'Outlook'))){
    const pool=jar.read(entry).toString('latin1');
    for(const method of ['CrewPlan','SupplyTeams','SupplyRefill','PlayerTickEvent','ServerTickEvent','getPersistentData',
        'net/minecraft/commands/arguments/EntityArgument','broadcastSystemMessage','setItem','giveExperienceLevels',
        'RUN_COMMAND','deliver','closeContainer','teleportTo','getChunk','getBlockEntity','setStackInSlot'])
      assert(!pool.includes(method),entry+' should only offer personal advice: '+method);
  }
  contains('Catalog',['notes','notePage']);
  contains('JourneyDesk',['TravelDesk','summary','begin','finish']);
  contains('TravelDesk',['TravelFrame$Reader','TravelRecord','TravelView','trip notes','capture']);
  contains('TravelRecord',['ExpeditionFieldNotes1','ExpeditionLastNotes1','JourneyBook','matches']);
  contains('TravelView',['TravelReport','later','last','now']);
  contains('TravelReport$Builder',['GoalBook','TravelFrame','TravelReport$Goal','TravelReport$Gain']);
  assert.deepEqual(payload('expedition_exchange/notes'),{schema:1,notes:[{pageSize:5}]});
  for(const entry of classes.filter(name=>name.startsWith(prefix+'Travel'))){
    const pool=jar.read(entry).toString('latin1');
    for(const method of ['CrewPlan','SupplyTeams','SupplyRefill','ServerTickEvent','PlayerTickEvent','getInventory',
        'setItem','giveExperienceLevels','net/minecraft/commands/arguments/EntityArgument','broadcastSystemMessage'])
      assert(!pool.includes(method),entry+' should only compare personal records: '+method);
  }
  contains('Catalog',['coordination','CrewRules']);
  contains('TripCrew',['CrewDesk','commands']);
  contains('GoalDesk',['CrewDesk','link']);
  contains('CrewDesk',['trip plan','CrewPlan','CrewPersonal','revision','refresh','change','CrewBill','supplies']);
  contains('CrewPersonal',['GoalSurvey','CrewPlan','DepartureBag','CrewBill','personalTransfer']);
  contains('CrewPersonal$Kit',['minecraft:writable_book','minecraft:brush','minecraft:book','compass']);
  contains('CrewBill',['ProvisionOrder$Split','volunteers','transfer']);
  contains('SupplyTeams',['CrewPlan','revision','allowed','edit','fresh']);
  assert.deepEqual(payload('expedition_exchange/coordination'),{schema:1,coordination:[{directions:true,tools:true,supplies:true}]});
  contains('Catalog',['goals','goalPage']);
  contains('DepartureDesk',['GoalDesk','shortcut']);
  contains('JourneyDesk',['GoalDesk','link']);
  contains('Exchange',['GoalSurvey','GoalDesk']);
  contains('GoalDesk',['GoalSurvey','GoalBook','GoalLimbo','trip goals','BestiaryDesk','DiscoveryDesk']);
  contains('GoalSurvey',['expedition_bridge','expedition_dungeons','GoalRoster','GoalBook','DiscoveryDesk','BestiaryDesk']);
  contains('GoalRoster',['encounter_budget','battle_points','tier_weights','roles','entities']);
  contains('GoalBook',['Claims','Discovery$Site','Discovery$Relic','Discovery$Journal','GoalBook$Legacy']);
  contains('GoalLimbo',['LimboSurvey','LimboTide','LimboArchive','LimboShore']);
  assert.deepEqual(payload('expedition_exchange/goals'),{schema:1,goals:[{pageSize:5}]});
  contains('Catalog',['haul','pageSize','haulPage']);
  contains('JourneyDesk',['HaulDesk','trip sort']);
  contains('HaulDesk',['HaulBag','HaulDeals','BestiaryDesk','DiscoveryDesk','YieldPreview','trip sort from ',' trade','SurvivalFlow']);
  contains('HaulBag',['GradedMarket','RepairWatch','DiscoveryDesk','Bestiary','RationRecipes','DepartureLights','FindShelf']);
  contains('HaulMarket',['HaulMarket$Search','HaulMarket$Basket']);
  contains('HaulDeals',['TradeDesk','WorkshopPrices','HaulMarket','MerchantMenu','HaulBag']);
  contains('WorkshopPrices',['HaulDeals']);
  assert.deepEqual(payload('expedition_exchange/haul'),{schema:1,haul:[{pageSize:5}]});
  contains('Catalog',['discoveries','Discovery']);
  contains('Exchange',['DiscoveryDesk','traces/']);
  contains('DiscoveryDesk',['LootTableTrigger$TriggerInstance','m_54620_','m_138325_','m_138329_',
    'f_44953_','f_44984_','f_44986_','Discovery$Journal','FakePlayer','deliver','SUGGEST_COMMAND']);
  contains('Discovery$Relic',['WELL_BRUSH','TIDE_ROD','HUSH','traces_relic_']);
  contains('Discovery$Journal',['Sites','Owner','Patterns']);
  for(const name of ['FieldSurvey','FindShelf','DepartureDesk'])contains(name,['DiscoveryDesk','trained']);
  const notes=payload('expedition_exchange/discoveries').discoveries;
  assert.equal(notes.length,14);
  for(const site of notes)assert(payload('advancements/traces/'+site.id).criteria);
  contains('Catalog',['journey','refillSeconds','bestiary','Bestiary']);
  contains('Exchange',['BestiaryDesk']);
  contains('FieldSurvey',['BestiaryWatch']);
  contains('BestiaryWatch',['BestiarySight','BestiaryDesk','BestiaryTraits','CampMeal','Bestiary$Journal','observe']);
  contains('BestiaryDesk',['notes','FindShelf','RationRecipes','dark_metal_pile_compacting','dark_metal_arc_smelting']);
  contains('Bestiary$Journal',['Pages','Owner','SEEN','STUDIED']);
  contains('BestiaryTraits',['Portal','Unit','ArmorPool','FrenzyTriggered']);
  assert.equal(payload('expedition_exchange/bestiary').bestiary.length,20);
  contains('DepartureDesk',['JourneyDesk','SupplyRefill','currentCheck','check']);
  contains('DepartureCheck',['CrewPersonal$Kit','Departure$Breathing','JourneyLog','FieldWear','PackingPlan','HAND_LIGHTS']);
  contains('JourneyDesk',['DepartureBag','leaving','trip check']);
  contains('NextAdvice',['pack','workshop','station','DepartureCheck','SourceBill','PackingTool','StationPlan$Row']);
  contains('NextAdvice$Delivery',['claim','extra','received','deferred','JourneyBalance$Bill']);
  contains('PackingDesk',['NextAdvice','TransitDesk','detail','brief','HoverEvent']);
  contains('SourceDesk',['NextAdvice','focus','list','StationDesk']);
  contains('StationDesk',['NextAdvice','StationPlan$Work']);
  contains('TransitDesk',['preview','NextAdvice$Delivery','requireCurrent']);
  contains('PackingDesk',['DepartureCheck','checkLink','leaving','CHECK']);
  contains('SupplyRefill',[' check ']);
  contains('JourneyDesk',['JourneyBook','JourneyLog','SupplyRefill','FindShelf','trip return ','trip reuse','trip log ']);
  contains('JourneyBook',['ExpeditionJourney1','ExpeditionReturn1','Owner','Refilled','MealsUsed','PowdersUsed','PotionsUsed','Start']);
  contains('JourneyBook$Snapshot',['Cargo','Air','Capacity','LightUses','Deaths','Skipped','Ability','JourneyBalance$Ability']);
  contains('JourneyBook',['Warned','notifiedOnce']);
  contains('JourneySlip',['TravelRecord','JourneyBook','get','resolve','limit']);
  contains('JourneyBalance',['flows','depleted','JourneyBalance$Bill','JourneyBalance$Spares','JourneyBalance$Ability']);
  contains('JourneyDesk',['JourneySlip','JourneyBalance','trip catchup ','trip pack line']);
  contains('JourneyLog',['JourneyBalance','notifiedOnce','TickTask']);
  contains('SupplyRefill',['JourneySlip','JourneyBalance','ResupplyIntent','quoted','ReturnOrder$Change','publish','receive']);
  contains('ReturnOrder',['ExpeditionIncoming1','Issued','Left','Revision','postpone','requireCurrent','receive','view','increase','cancel']);
  contains('ReturnOrder$Change',['prepare','publish','APPLIED']);
  contains('TransitDesk',['trip receive ','trip release ','confirm','ReturnOrder$Offers','depot plan trip ']);
  contains('TransitDesk$Match',['trip track ','finished','preview']);
  contains('JourneyDesk',['TransitDesk','status','ReturnOrder','leave']);
  contains('StationSurvey',['TransitDesk','match','TaskStock']);
  contains('StationTrip',['ReturnOrder','postpone','picked']);
  contains('TaskDesk',['TransitDesk$Match','show']);
  contains('BatchDesk',['TransitDesk$Match','tripParcels']);
  contains('JourneyLog',['LivingEntityUseItemEvent$Finish','CampMeal','FakePlayer','DepartureBag','DepartureLights','JourneyBook']);
  contains('FieldSurvey',['JourneyLog','powder']);
  contains('SupplyRefill',['RefillRequests','RefillPlan','JourneyBook','PlayerContainerEvent$Open','RightClickBlock','BarrelBlockEntity',
    'EnderChestBlockEntity','PlayerEnderChestContainer','ChestMenu','LootTable','PlayerLoggedOutEvent','PlayerChangedDimensionEvent','LivingDeathEvent']);
  contains('SupplyRefill$Access',['ForgeCaps','CampMeal','FieldFind','DepartureLights','RefillPlan$Cell']);
  contains('RefillPlan',['withdrawals','REVERTED','REVIEW','APPLIED','STALE']);
  assert.deepEqual(payload('expedition_exchange/journey'),{schema:1,journey:[{refillSeconds:90}]});
  contains('Catalog',['FieldLogistics','logistics']);
  contains('TripCrew',['SupplyTeams','SupplyDesk','PlayerChangedDimensionEvent','PlayerLoggedOutEvent','PlayerRespawnEvent','LivingDeathEvent','FakePlayer','confirm']);
  contains('SupplyDesk',['DepartureBag','ProvisionOrder','FieldMachines','FindShelf','RationRecipes','line']);
  contains('FieldMachines$Bottler',['BottlingMachineRecipe','getMatchingFluidStacks','getBaseIngredient','findRecipe','expedition:ration_chocolate']);
  contains('FieldMachines$Arm',['DEPLOYING','getRequiredHeldItem','getProcessedItem','shouldKeepHeldItem','minecraft:torch']);
  assert.deepEqual(payload('expedition_exchange/logistics'),{schema:1,logistics:[{members:4,range:16,minutes:5}]});
  assert.deepEqual(payload('tags/fluids/ration_chocolate'),{replace:false,values:['create:chocolate']});
  for(const name of ['mine','dive','ruin']){
    const bottle=payload('recipes/field_bottle_'+name);
    assert.equal(bottle.type,'immersiveengineering:bottling_machine');
    assert.equal(bottle.fluid.amount,250);
  }
  for(const fuel of ['coal','charcoal'])assert.deepEqual(payload('recipes/field_torch_'+fuel),{
    type:'create:deploying',ingredients:[{item:'minecraft:stick'},{item:'minecraft:'+fuel}],results:[{item:'minecraft:torch',count:4}]});
  contains('Exchange',['DepartureDesk','departure','trip']);
  contains('Catalog',['Departure','departures']);
  contains('DepartureDesk',['trip','long','food ','finds ','gear field','FieldLens','CampMeal','lightingBill','TripGearDesk']);
  contains('TripGear',['Departure$Breathing','FieldSupplies$Gauge','JourneyBook$Stock','capacity','uncertain']);
  contains('TripGear$Outfit',['StudyUse$Choice','ready','StudyUse','wornOut']);
  contains('TripWear',['FieldWear','RepairWatch','ArmorTags','getEnchantmentLevel','TripGear$Piece']);
  contains('TripGearDesk',['TripWear','StudyUseProbe','ServiceAnvil','gear','TripGear$Outfit']);
  contains('DepartureBag',['TripWear','TripGear','JourneyLog','target']);
  contains('DepartureCheck',['TripGear','adjust']);
  contains('TemperReceipt',['TripGear','TripCrew']);
  contains('DepartureBag',['PotionUtils','FieldSupplies','CampMeal','FieldWear','RationRecipes','FindShelf','CustomPotionEffects']);
  contains('DepartureLights',['ShapedRecipe','iron_nugget','glowstone_dust','prismarine_crystals','prismarine_shard']);
  const departures=payload('expedition_exchange/departures').departures;
  assert.deepEqual(departures.map(r=>r.mode),['mine','dive','ruin','path']);
  for(const type of ['DepartureBag','DepartureDesk','DepartureLights','Departure','TripCrew','SupplyDesk','SupplyTeams','ProvisionOrder','FieldMachines']){
    const bytes=jar.read(prefix+type+'.class').toString('latin1');
    for(const op of ['consumeAir','getAllWithAir','m_41774_','m_41784_','getCosmeticStacks','PlayerTickEvent'])
      assert(!bytes.includes(op),type+' unexpected operation '+op);
  }
  contains('Exchange',['FindShelf','finds','field powders=']);
  contains('Catalog',['FieldFind','finds']);
  contains('FieldSurvey',['FieldFind','sweep','spend','bearing','FakePlayer']);
  contains('FindShelf$Mill',['MILLING','MillingRecipe','getProcessingDuration','getRollableResults','getChance']);
  contains('FindShelf$Crusher',['CrusherRecipe','findRecipe','secondaryOutputs','getTotalProcessEnergy']);
  const finds=payload('expedition_exchange/finds').finds;
  assert.equal(finds.length,12);
  for(const f of finds){
    const suffix=f.input.split(':')[1],key='recipes/powder_'+f.mode+'_'+suffix;
    contains('FieldFind',[suffix,'_mill','_crush']);
    assert.deepEqual(payload(key+'_mill').results,[{item:f.item,count:f.count}]);
    assert.deepEqual(payload(key+'_crush').result,{item:f.item,count:f.count});
  }
  contains('Exchange',['CampMeal','RationShelf','rations','field food=']);
  contains('CampMeal',['LivingEntityUseItemEvent$Finish','getItem','getFoodProperties','m_7131_','m_51319_','m_21124_','m_7292_','extension','FakePlayer']);
  contains('RationShelf',['food','RationRecipes','plan','maximum','action']);
  contains('RationRecipes$Create',['MixingRecipe','getRequiredHeat','HEATED','getFluidIngredients','getRollableResults','getChance','FillingRecipe','CompactingRecipe','getRequiredAmount','getMatchingFluidStacks','matchesFluid']);
  const rations=payload('expedition_exchange/rations').rations;
  assert.deepEqual(rations.map(r=>r.mode),['mine','dive','ruin','path']);
  for(const r of rations){
    contains('FieldRation',[r.food.slice(7),r.hand.slice(10),r.basin.split(':')[1],r.effect.slice(10)]);
    assert.deepEqual(payload('recipes/ration_'+r.mode).result,{item:r.item,count:1});
    assert.deepEqual(payload('recipes/ration_'+r.mode+'_mix').results,[{item:r.item,count:2}]);
  }
  contains('Exchange',['FieldSurvey','gear field','FieldWear']);
  contains('FieldSurvey',['LivingEntityUseItemEvent$Tick','m_41779_','getDuration','m_7131_','PlayerChangedDimensionEvent','PlayerLoggedOutEvent',
    'PlayerRespawnEvent','LivingDeathEvent','FieldLens','FieldMarks','FieldPack','LodestoneDimension','LodestonePos','LodestoneTracked']);
  contains('FieldWear$Curios',['getCuriosInventory','getCurios','getStacks','isItemEnabled']);
  contains('FieldSupplies$Pressure',['PRESSURIZED_AIR_SOURCES','maxAir','getAir','getCuriosInventory','getStacks','m_41777_']);
  contains('FieldSupplies',['ServiceAnvil','TradeDesk','visits']);
  const pressure=jar.read(prefix+'FieldSupplies$Pressure.class').toString('latin1');
  for(const forbidden of ['consumeAir','getAllWithAir','getCosmeticStacks'])assert(!pressure.includes(forbidden),forbidden);
  contains('FieldPack',['SuitGuide','loss','bound','canEquip']);
  contains('FieldKits$Mode',['expedition_bridge:ember_door','expedition_bridge:echo_door','immersiveengineering:crate']);
  const surveys=payload('expedition_exchange/surveys').surveys;
  assert.deepEqual(surveys.map(s=>s.id),['mine','dive','ruin','path']);
  for(const rule of surveys)contains('FieldKits$Mode',[rule.item.split(':')[1],rule.slot,...rule.heads]);
  contains('StockBook',['capture','compare']);
  contains('WorkshopPair',['combine','accepts']);
  contains('GridLoad',['begin','attach','load','consistent']);
  contains('ArcOrders',['ArcRecyclingRecipe','generateActualOutput','ArcSchedule','protectedInput']);
  contains('FlowPlan',['GridPath','allowed','window','generate','feed']);
  contains('GridPath',['send','capacity','loss','segments']);
  contains('ArcReceipt',['generateActualOutput','ArcSpace','getOutputSlots','matches']);
  contains('FlowHooks',['getRequestedEnergy','getAvailableEnergy','insertEnergy','extractEnergy','doProcessTick']);
  contains('mixin/ArcWearMixin',['tickServer','onEarlyReturn','pushArc','queued','enqueueProcesses']);
  contains('mixin/MixerOutletMixin',['tickServer','pushMixer']);
  contains('mixin/LinePortsMixin',['getCapability','getMasterHelper','wrap']);
  contains('LinePorts$Lease',['getSafeBE','m_18695_','m_58901_','m_6596_']);
  contains('LineLinks$Link',['invalidate','removeListener']);
  contains('mixin/LinePartMixin',['invalidateCaps','detach']);
  contains('LineItems',['finishBatch','insertItem','extractItem','topUp']);
  contains('LineTank',['drain','allowDrain','allowFill','select']);
  contains('LineTransfer',['pushArc','pushMixer','deliver','testIgnoringAmount','markMasterDirty']);
  contains('ArcWear',['isClientActive','missedWear','getEnergyStored','m_220157_','setStackInSlot']);
  contains('mixin/ArcRatesMixin',['makeRecipe','ArcRecyclingRecipe','balance']);
  contains('ServiceAnvil$Apoth',['getTotalExperienceForLevel']);
  contains('TradeDesk',['availableTrades','m_45373_','m_45371_']);
  contains('Maintenance',['service','material','targets']);
  contains('Exchange',['FieldPath','path','menu','preferred','MidDesk']);
  contains('FieldPath',['path mid']);
  contains('Exchange',['MasterDesk']);
  assert(!jar.names.some(n=>/\.jar$/i.test(n)),'embedded dependency');
  contains('WorkScan',['m_7131_','WorkFloor','WorkScan$Create']);
  contains('WorkScan$Create',['KineticBlockEntity','getSpeed','isSpeedRequirementFulfilled','getHeatLevelOf','testBlazeBurner']);
  contains('WorkDesk',['WorkOrder','WorkFloor','SourceDesk','assembly']);
  contains('WorkFollow',['WorkReceipt$Baseline','ItemCraftedEvent','ItemSmeltedEvent','AdvancementProgressEvent','PlayerChangedDimensionEvent','PlayerLoggedOutEvent','PlayerTickEvent','SupplyJob','WorkScan','SourceProbe','JourneyDesk','WorkDesk']);
  contains('WorkReceipt$Baseline',['compare','addedStock','relevant']);
  contains('WorkDesk',['brief']);
  contains('WorkOrder',['track','pending']);
  contains('Exchange',['WorkFollow','Growth','RewardInbox','reminders','PlayerTickEvent','PlayerLoggedOutEvent',
    'rewardLink','SUGGEST_COMMAND','AdvancementProgressEvent','clearHands']);
  contains('Exchange',['WorldEvents','AdventureDesk','boss','tools']);
  contains('Exchange',['LightCourt','LastLight','LightSite']);
  contains('Exchange',['AfterglowHunt','EchoRelic','RegionVisits']);
  contains('Exchange',['BossCounters']);
  contains('Exchange',['EchoJourney']);
  contains('EchoJourney',['VacantWatch']);
  contains('VacantWatch',['Vacancy','EchoThread','LimboTrial','EchoTransfer']);
  contains('VacantWatch$Watch',['SeatRite','ChorusSignal','VacantScene','LightScene','LimboField']);
  contains('Vacancy',['expedition_exchange:vacant_seats','WorldChapter','EchoThread']);
  contains('SeatRite',['SeatRite$Move','SeatRite$Result']);
  contains('ChorusSignal$Sweep',['TheEndGatewayBlockEntity','StructureStart','LimboSurvey','advance',
    'prune','liveGate','liveCity','m_7131_','m_213652_','m_62954_','m_8055_']);
  contains('AfterglowHunt$Cast',['SeatRite$Turn','VacantWatch','aim']);
  contains('LimboExcursion',['Vacancy','VacantWatch']);
  contains('AdventureDesk',['Vacancy','VacantWatch']);
  contains('EchoJourney',['ServerTickEvent','EchoTransfer','EchoStory','ItemPickupEvent','PlayerChangedDimensionEvent',
      'PlayerLoggedInEvent','PlayerRespawnEvent','PlayerLoggedOutEvent','ServerStoppingEvent']);
  contains('EchoJourney$Visit',['EchoSite','EchoWalk','EchoCurtain','LightScene','Rehearsal']);
  contains('EchoThread',['expedition_exchange:echo_crossing','expedition_exchange:seventh_step','owner','valid','finish']);
  contains('EchoSite',['dimdoors:unravelled_fabric','EchoThread','LimboTide','LightSite','free','destinations']);
  contains('EchoTransfer',['expedition_echo','TicketType','EchoSite','EchoThread','LimboTrial','DIVERTED']);
  contains('EchoStory',['EchoThread','LimboField','LimboTrial','limbo rules','Rehearsal']);
  contains('LimboTrial',['EchoStory']);
  contains('AdventureDesk',['EchoStory']);
  contains('WorldEvents',['EchoStory','slowFall']);
  contains('BossCounters',['LivingTickEvent','LivingEquipmentChangeEvent','LivingAttackEvent','AttackEntityEvent','LivingDamageEvent',
    'ServerTickEvent','EntityLeaveLevelEvent','ServerStoppedEvent','CounterBeat','CounterKit','CounterTell','WitherSkull']);
  contains('BossCounters$Duel',['present','locked','LightCourt','CounterKit','advance']);
  contains('CounterBeat',['guard','beam','skull','strike','echo','retain']);
  contains('CounterKit',['SuitEffects','ArmorTags','EnhancementSafety','CounterKit$Socket']);
  contains('CounterKit$Socket',['SocketHelper','streamValidGems','enableAdventure']);
  contains('AdventureDesk',['CounterTell','CounterKit']);
  contains('AfterglowHunt',['LivingTickEvent','LivingAttackEvent','EnderEntity','LivingKnockBackEvent','EntityLeaveLevelEvent']);
  contains('AfterglowHunt$Cast',['AfterglowRhythm','mob','pulse','target','LightScene']);
  contains('WorldEvents',['EchoRelic','catchFall','convert']);
  contains('EchoRelic',['weightless_echo','item.expedition_exchange.weightless_echo.']);
  contains('RegionVisits',['RegionPaths','WorldChapter','RegionSite','ServerTickEvent','PlayerChangedDimensionEvent']);
  contains('RegionVisits$Visit',['RouteWalk','RegionScene','settle','shelter','reward']);
  contains('RegionPaths',['expedition_regional_passages','direction','schema']);
  contains('RegionSite',['monument','ocean_ruin_warm','fortress','bastion_remnant']);
  contains('LightCourt',['ServerTickEvent','LivingDropsEvent','EntityLeaveLevelEvent','RightClickItem','LightHistory','LightPath']);
  contains('LastLight',['last_light','watch_wick','LightCourt$Battle','EntityAttributeCreationEvent','victory']);
  contains('client/LightRenderer',['LightShape','LimboRenderer','RegisterRenderers']);
  assert(!metadata.includes('IGNORE_SERVER_VERSION'));
  for(const locale of ['zh_cn','en_us']){
    const lang=JSON.parse(text('assets/expedition_exchange/lang/'+locale+'.json'));
    for(const suffix of ['','.use','.brake','.delay','.trail','.seat'])assert(lang['item.expedition_exchange.weightless_echo'+suffix]?.trim());
    for(const key of ['entity.expedition_exchange.last_light','item.expedition_exchange.watch_wick',
      'item.expedition_exchange.watch_wick.hint'])assert(lang[key]?.trim(),locale+' '+key);
  }
  assert.equal(JSON.parse(text('assets/expedition_exchange/models/item/watch_wick.json')).elements.length,11);
  assert.equal(JSON.parse(text('assets/expedition_exchange/models/item/weightless_echo.json')).elements.length,16);
  assert.deepEqual(JSON.parse(text('data/expedition_exchange/loot_tables/entities/last_light.json')).pools,[]);
  contains('AdventureDesk',['expedition_assist','WorldChapter','tools on','gear show']);
  contains('WorldChapter',['victories','version','expedition_world_chapters']);
  contains('WorldEvents',['ServerStartedEvent','ServerTickEvent','EntityLeaveLevelEvent','FinalizeSpawn','LivingDamageEvent','LivingDropsEvent','RightClickItem','WorldRules','WorldChapter']);
  contains('WorldRules$Power',['TIDE','CINDER','DRIFT','available','delay']);
  contains('WorldRules',['expedition_afterglow','expedition_weightless_echo','FieldRation']);
  contains('LimboTrial',['WorldEvents','victory']);
  contains('CampMeal',['WorldEvents','meal']);
  contains('RewardInbox',['drain','queue','seen','locked','leave','reset','java/util/UUID']);
  contains('Growth',['consider','continuation','path mid','path master','rewards works','rewards master']);
  for(const cls of ['MidDesk','MasterDesk','WorkDesk'])contains(cls,['rewardLink']);
  contains('WorkFollow',['researchReceipt']);
  contains('SourceDesk',['completed','finished']);
  contains('WorkOrder$Action',['planned','quantity','batches']);
  contains('SourceDesk',['WorkFollow','pause']);
  contains('FieldPath',['path all','visible']);
  contains('WorkOrder',['MasterPlan','ForgeSupply','ForgePlan','WorkFloor']);
  contains('SourceDesk',['WorkDesk','WorkScan','WorkOrder']);
  contains('ForgeDesk',['WorkOrder','WorkDesk']);
  contains('MasterDesk',['WorkOrder','WorkDesk','StudyRoute$Budget','StudyView','StudyCare','StudyUseDesk']);
  contains('StudyUseDesk',['StudyUseProbe','StudyUse','path master use','gear enhance','ArmorBench']);
  contains('StudyUseProbe',['StudyCare','SourceProbe','SupplyJob','ArmorBench','RepairWatch']);
  contains('GearCheck',['TemperReceipt','capture','report','PlayerChangedDimensionEvent','PlayerRespawnEvent']);
  contains('TemperReceipt',['GearReceipt','StudyUseProbe','ArmorBench','compare']);
  contains('WorkFollow',['WorkReceipt$Delivery','StudyUseDesk']);
  contains('StudyRoute$Budget',['WorkFloor','MasterPlan','rank','rate','WEAVE_BASE','COMPACT_BASE']);
  contains('StudyCare',['RepairShelf','RepairRoster','allocated','critical','residual','urgent']);
  contains('StudyView',['intermediates','visits','StudyRoute','service set details','path master','rewards master','link']);
  contains('MasterProbe',['StudyCare','remaining','StudyRoute$Budget']);
  contains('ForgeDesk',['StudyCare','StudyRoute','SourceProbe','residual']);
  contains('MidProbe',['StudyCare','MasterPlan','remaining']);
  contains('WorkOrder',['StudyCare','StudyView','StudyRoute$Cost']);
  contains('SourceDesk',['SourceProbe','SourceMap','SUGGEST_COMMAND','SupplyJob','DepotTransfer','JourneyLog','PackingDesk']);
  contains('SourceProbe',['ForgeDesk','MasterDesk','SourceBill','MidProbe']);
  contains('DepotTransfer',['SourceBill','MaterialRun','DepotTickets$Material','SourceProbe']);
  contains('MaterialRun',['RefillPlan','SourceBill']);
  contains('SupplyJob',['Owner','Scope','Extra','Track','Parts']);
  contains('SourceMap',['silentgear:azure_silver_ingot','silentgear:crimson_iron_ingot','enigmaticlegacy:astral_dust']);
  contains('OutlookDesk',['SourceDesk']);
  contains('MasterDesk',['MasterProbe','MidGoal','MasterPlan','path master','forge fill routes']);
  contains('MasterPlan',['MasterCraft','MasterGoods','MasterPlan$Stock','shared']);
  contains('MasterPlan$Stock',['MidReserve','before','free']);
  contains('MasterProbe',['ForgeMachines','MidProbe','MasterCraft']);
  contains('MasterProbe$Create',['ProcessingRecipe','SequencedAssemblyRecipe','minecraft:lava']);
  contains('TradeDesk',['WorkshopQuote','outfitter']);
  contains('WorkshopQuote',['wheelOffer','ForgeDesk','MerchantMenu']);
  contains('ForgeDesk',['MasterSupply','SupplyChoice','routes','study','WorkshopQuote']);
  contains('MasterSupply',['PrecisionRecipes','SupplyChoice','MasterDesk','MasterReturn']);
  contains('MasterReturn',['HaulBag','HaulPlan','JourneyBook','trip sort']);
  contains('MidDesk',['MidProbe','MidGoal','path mid','works','rewardState','StudyView','link']);
  contains('TradeDesk',['MidReserve']);
  contains('MidPlan',['together','joint','suggest','closest']);
  contains('MidGoal',['consume_item','materials','Trail']);
  contains('MidProbe',['RationRecipes','MidRecipe','Ingredient','WorkScan','MidWorkshop']);
  contains('MidDesk',['MidCounter','MidView','buy','cancel','more','WorkshopDesk']);
  contains('WorkshopDesk',['WorkshopNext','WorkshopPrep','WorkshopRecipes','MidCounter','MidView','path mid']);
  contains('WorkshopNext',['MidWorkshop','WorkshopPrep','SUBSTITUTE','PREPARE']);
  contains('WorkshopPrep',['computeIfAbsent','available','visit','WorkFloor']);
  contains('WorkshopRecipes',['MidProbe','RationRecipes','BookBinding','OrchardRoutes','KitchenPrep']);
  contains('WorkshopRecipes$Iron',['KineticRoute','PressingRecipe','pressing/iron_ingot']);
  for(const entry of classes.filter(name=>/^Workshop(?:Next|Prep|Recipes|Desk)(?:\$.*)?\.class$/.test(name.slice(prefix.length))&&name.startsWith(prefix))){
    const pool=jar.read(entry).toString('latin1');
    for(const method of ['RUN_COMMAND','giveExperienceLevels','getPersistentData','PlayerTickEvent','ServerTickEvent',
        'openMenu','setItem','getChunk','getBlockEntity','setStackInSlot','increaseUses','shrink','WorkScan'])
      assert(!pool.includes(method),entry+' cannot mutate stock, scan twice or run a background task: '+method);
  }
  contains('MidWorkshop',['PARTS','DESK','before','batches','visits','held']);
  contains('MidView',['MidWorkshop','directions','first','locations']);
  contains('MidSupply',['MidPlan','payment','compare','options','rank']);
  contains('MidCounter',['MidSupply','MidDesk','MidProbe','MerchantMenu','MerchantOffer','opened','take']);
  contains('WorkshopPrices',['MidCounter']);
  contains('MarketDesk',['MidCounter']);
  contains('FieldPath',['hearth','provision','survey','ServerAdvancementManager','m_136041_','HoverEvent','rewardLink','rewardTip','craft','works']);
  const nodes=payload('expedition_exchange/choices').nodes;
  const routes=payload('expedition_exchange/routes');
  assert.deepEqual(routes,{schema:1,works:'expedition:progression/arcana',master:'expedition:progression/mysticism'});
  if(config.modules.field_start && config.modules.progression && config.modules.field_path){
    assert.deepEqual(payload('expedition_exchange/first_steps'),{schema:1,firstSteps:[{lights:8,meals:3,blocks:16,slots:2}]});
    contains('Catalog',['first_steps','FirstSteps$Rule']);
    contains('Exchange',['FirstDesk','start kit','start door','start craft']);
    contains('FirstDesk',['FirstBag','FirstSteps','expedition_bridge','dimdoors:dungeon_pockets','early_expedition',
      'rewardLink','expedition:library_cloth','expedition:sigil_unnaming_mixing','create:item_application/brass_casing_from_log']);
    contains('FirstBag',['ServerChunkCache','m_7131_','m_8055_','CampMeal','FieldWear','RepairWatch']);
    contains('FirstSteps$Bag',['born_in_chaos_v1:pieceofdarkmetal','dimdoors:stable_fabric','DepartureLights']);
    contains('FirstDesk',['ReturnDesk','SpendDesk','SurvivalFlow','craftStatus','showReward']);
    contains('SurvivalFlow',['home','gate','replace','matches','review','changes','revision']);
    contains('JourneyDesk',['SurvivalFlow','SUGGEST_COMMAND','trip log last ','trip sort brief from ']);
    contains('ReturnDesk',['SurvivalFlow','trip sort from ','receipt']);
    contains('DepartureDesk',['routes','onRoad']);
    contains('ReturnDesk',['SpendDesk','SpendProbe','start spend']);
    contains('SpendDesk',['start spend','ReturnDesk','SpendPlan','ArmorBench','HaulBag','service set details']);
    contains('SpendProbe',['SpendPlan','WorkScan','RepairRoster','RepairShelf','MidProbe','MasterProbe','TradeDesk','ArmorBench','SupplyJob','dark_plate_compacting','minecraft:bucket']);
    contains('Exchange',['SpendFollow']);
    contains('SpendDesk',['SpendView','mark','renew','check','balance','clear']);
    contains('SpendFollow',['GearOutcome$Window','AnvilRepairEvent','ItemCraftedEvent','PlayerChangedDimensionEvent','PlayerLoggedOutEvent','PlayerEvent$Clone','SpendResult','GearReceipt']);
    contains('SpendFollow$Mark',['SpendProbe','RepairRoster','GearReceipt','SpendResult']);
    contains('SpendResult',['WorkReceipt$Baseline','SpendPlan','compare','recorded','balances','forward']);
    contains('SpendView',['SpendFollow','SpendResult','start spend check','start spend balance','path mid','start door']);
    contains('SpendPlan',['MidReserve','HaulPlan','ReturnPlan','prepare']);
    contains('SpendPlan$Ledger',['critical','allocated','RepairRoster$Plan','RepairRoster$Draw','CARE']);
    contains('SpendPlan$Choice',['roomAfter','displaces','shortage','TRADE']);
    contains('HaulDesk',['ReturnDesk','trip sort brief']);
    contains('ReturnDesk',['start sort','trip sort brief','JourneyBook','clearHands','atHome','ReturnProbe','ReturnPlan']);
    contains('ReturnPlan$Stock',['HaulPlan','surplus','raw','SourceBill','treasure']);
    contains('ReturnProbe',['WorkScan','MidProbe','BlastingRecipe','SmeltingRecipe','dark_metal_pile_compacting','library_cloth']);
    contains('ReturnProbe$Create',['CompactingRecipe','getRollableResults','getChance','getRequiredHeat','getFluidIngredients','getFluidResults']);
    contains('FirstSteps$Rule',['firstSteps','lights','meals','blocks','slots']);
  }
  const householdLinks=config.modules.field_path && config.modules.progression?payload('expedition_exchange/field_path'):null;
  if(householdLinks){
    contains('Catalog',['field_path','handwork','provision','early_crafting','mid_processing']);
    assert.deepEqual(householdLinks,{schema:1,craft:'expedition:progression/handwork',...(config.modules.field_rations?{works:'expedition:progression/provision'}:{})});
    for(const key of ['hearth','harvest','fair','survey'])payload('advancements/progression/'+key);
  }
  const criteria=[...new Set([...nodes.flatMap(n=>n.requirements.flat()),routes.works,routes.master,householdLinks?.craft,householdLinks?.works].filter(Boolean))].sort();
  for (const id of criteria){
    assert(/^expedition:progression\/[a-z_]+$/.test(id));
    const a=payload('advancements/'+id.slice(11));
    assert(a.display.title.translate && Object.keys(a.criteria).length);
  }
  assert.deepEqual([jobs.length,demand.length,nodes.length,criteria.length],[30+wheels.length,10,4,8+(config.modules.field_path && config.modules.progression?(config.modules.field_rations?2:1):0)]);
  return {version,artifact:file,sha256:jar.sha256,classes:classes.length,orders:jobs.length+farm.orders.length,requests:farm.demand.length+grades.length*3+demand.length+new Set(jobs.map(row=>row.job)).size,
    departures:departures.length,finds:finds.length,rations:rations.length,surveys:surveys.length,specialties:weaves.rules.length,suits:suits.sets.length,service:targets.size,infusions:paths.length,choices:nodes.length,advancements:criteria.length,records,
    scope:'Offline class and data checks only. Neither component was installed or launched.'};
}

module.exports={inspect};
if(require.main===module){
  const proof=inspect();
  console.log(JSON.stringify(proof,null,2));
}
