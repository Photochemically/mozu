'use strict';
const assert=require('node:assert/strict');
const path=require('node:path');
const {execFileSync}=require('node:child_process');
const {inspect}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {forgeChain}=require('../silent-gear-review/runtime.cjs');

function order(lines,...steps) {
  let pos=-1;
  for(const text of steps) {
    pos=lines.findIndex((line,i)=>i>pos && line.includes(text));
    assert(pos!==-1,'Missing or out of order: '+text);
  }
}
function at(lines,offset,needle) {
  const line=lines.find(v=>v.trimStart().startsWith(offset+':'));
  assert(line && line.replace(/\s+/g,' ').includes(needle),'Expected '+needle+' at '+offset);
}
function number(line) {
  const m=line?.match(/(?:[fi]const_|[bs]ipush\s+|\/\/ float )(-?\d+(?:\.\d+)?)/);
  return m?Number(m[1]):undefined;
}

// Compare the hand-labelled pools with every actual array slot. An unrecognised builder fails the audit.
function checkPools(code,p,items) {
  const literals=code.flatMap((line,i)=>line.includes('// String ')?[i]:[]);
  const expected=[...Object.entries(p.literature).map(([k,v])=>[k+'Literature',v]),
    ...Object.values(p.spellstones).map(v=>['spellstones',v]),['epic',p.epic.overworld],['epic',p.epic.nether],
    ['darkest_scroll',p.darkestScroll],['epic',p.epic.end],['specialpyramidloot',p.specialPyramidLoot],
    ['el_special',p.libraries.elSpecial],['literature',p.libraries.literature],['el_special',p.underwaterElSpecial]];
  assert.equal(literals.length,expected.length);
  let checked=0;
  for(const [i,[label,pool]] of expected.entries()) {
    const start=literals[i];
    assert(code[start].endsWith('// String '+label));
    assert.deepEqual([number(code[start+1]),number(code[start+2])],pool.rolls,label+' rolls');
    assert.equal(number(code[start+3]),pool.entries.length,label+' slots');
    assert(code[start+4].includes('anewarray'));
    let next=start+5;
    for(const [index,e] of pool.entries.entries()) {
      const end=code.findIndex((line,j)=>j>=next && line.includes('aastore'));
      assert(end>next && end<(literals[i+1]??code.length),label);
      const slot=code.slice(next,end);
      const field=slot.findIndex(v=>/\/(?:EnigmaticItems|Items)\.\w+:/.test(v));
      assert(field>0,'No item in '+label);
      const key=slot[field].match(/\/(?:EnigmaticItems|Items)\.(\w+):/)[1];
      assert.equal(items[key],e.item,label+' field '+key);
      assert.equal(number(slot[1]),index);
      const nums=slot.slice(field).map(number).filter(x=>x!==undefined);
      const trident=e.item==='minecraft:trident';
      const extra=e.revelation?.flat()??e.count??[];
      if(trident) {
        assert.equal(e.weight,1);
        assert(!slot.some(v=>v.includes('m_79707_')));
        assert.deepEqual(nums,[...e.damage,...e.enchant]);
      } else if(e.enchant) {
        assert(slot.some(v=>v.includes('itemEntryBuilderED')));
        assert.deepEqual(nums,[e.weight,...e.enchant,...[...e.damage].reverse()],e.item);
      } else {
        assert(slot.some(v=>v.includes('m_79707_')||v.includes('createOptionalLootEntry')),e.item);
        assert.deepEqual(nums,[e.weight,...extra],e.item+' weight/count');
      }
      if(e.count)assert(slot.some(v=>v.includes('SetItemCountFunction')||v.includes('createOptionalLootEntry')));
      if(e.revelation)assert(slot.some(v=>v.includes('LootFunctionRevelation.of')));
      if(e.potion==='haste')order(slot,'EnigmaticPotions.HASTE','PotionHelper.createAdvancedPotion','SetNbtFunction');
      if(e.item==='minecraft:potion') {
        assert.equal(e.potion,'long_fire_resistance');
        order(slot,'aload','SetNbtFunction');
      }
      next=end+1;
      checked++;
    }
    assert(code[next].includes('SuperpositionHandler.constructLootPool'));
  }
  return {pools:expected.length,slots:checked};
}

function branches(code,fields,groups) {
  function id(field,offset) {
    at(code,offset,'BuiltInLootTables.'+field+':');
    assert(fields[field],field);
    return 'minecraft:'+fields[field];
  }
  const pyramid=id('f_78764_',1881),treasure=id('f_78697_',1472);
  const outpost=id('f_78696_',1099),supply=id('f_78694_',1143);
  const end=id('f_78741_',1562);
  const trident=[id('f_78691_',2121),id('f_78690_',2134)];
  assert.deepEqual(trident,['minecraft:chests/underwater_ruin_big','minecraft:chests/underwater_ruin_small']);
  assert(groups.getOverworldDungeons.includes(pyramid) && groups.getOverworldDungeons.includes(supply));
  assert(groups.getNetherDungeons.includes(treasure) && groups.getEnderDungeons.includes(end));
  // First match wins in the epic chain. A later desert-pyramid comparison is shadowed.
  for(const [pc,needle] of [[0,'customDungeonLootEnabled'],[6,'ifne 10'],[9,'return'],
    [235,'ifeq 309'],[306,'goto 723'],[321,'ifeq 384'],[381,'goto 723'],
    [396,'ifeq 459'],[456,'goto 723'],[471,'ifeq 523'],[520,'goto 723'],
    [535,'ifeq 587'],[584,'goto 723'],[599,'ifeq 651'],[648,'goto 723'],[663,'ifeq 723'],
    [723,'getOverworldDungeons'],[735,'ifeq 1168'],[1080,'getWaterDungeons'],[1092,'ifne 1108'],
    [1105,'ifeq 1112'],[1108,'aconst_null'],[1112,'EARTH_HEART'],[1136,'LootTable.addPool'],
    [1146,'if_acmpeq 1159'],[1156,'LootTable.addPool'],[1165,'goto 1948'],[1168,'getNetherDungeons'],
    [1180,'ifeq 1558'],[1197,'Potions.f_43611_'],[1427,'getBastionChests'],[1439,'ifeq 1455'],
    [1442,'FORBIDDEN_FRUIT'],[1478,'ifne 1491'],[1485,'LootTable.addPool'],[1488,'goto 1537'],
    [1491,'String darkest_scroll'],[1534,'LootTable.addPool'],[1555,'goto 1948'],[1568,'ifeq 1877'],
    [1874,'goto 1948'],[1890,'String specialpyramidloot'],[1948,'getLibraries'],
    [1960,'ifeq 2117'],[2127,'ifne 2143'],[2140,'ifeq 2218'],[2209,'LootTable.addPool']])at(code,pc,needle);
  return {trident,shadowedPyramid:pyramid,scrollInsteadOfEpic:treasure,skipEarthHeart:[...groups.getWaterDungeons
    .filter(k=>groups.getOverworldDungeons.includes(k)),outpost],literatureReferenceEquality:supply,end};
}

function verifyIds(forge,el,vanilla,custom) {
  const names=['net.minecraft.world.item.Items','net.minecraft.world.level.block.Blocks','net.minecraft.world.item.alchemy.Potions'];
  const api=inspect(forge,names);
  const [items,blocks,potions]=names.map(n=>api.code(n,'<clinit>'));
  function assigned(lines,key) {
    const i=lines.findIndex(l=>l.includes('putstatic') && l.includes('Field '+key+':'));
    assert(i>=0,key);
    let start=i-1;
    while(start>=0 && !lines[start].includes('putstatic'))start--;
    return lines.slice(start+1,i);
  }
  for(const [field,item] of Object.entries(vanilla)) {
    let lines=assigned(items,field);
    const b=lines.find(l=>l.includes('Blocks.'))?.match(/Blocks\.(f_\d+_):/);
    if(b)lines=assigned(blocks,b[1]);
    assert.equal(lines.find(l=>l.includes('// String '))?.split('// String ')[1],item.slice(10),field);
  }
  order(assigned(potions,'f_43611_'),'String long_fire_resistance','String fire_resistance','9600');
  const owner='com.aizistral.enigmaticlegacy.registries.EnigmaticItems';
  const code=el.code(owner,'EnigmaticItems');
  for(const [field,item] of Object.entries(custom)) {
    assert.equal(item,'enigmaticlegacy:'+field.toLowerCase());
    const i=code.findIndex(s=>s.endsWith('// String '+field.toLowerCase()));
    assert(i>=0 && code.slice(i+1,i+5).some(l=>l.includes('Method register:')),item);
  }
}

function checkAnnotations(file,custom,keys) {
  const exe=process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap') : 'javap';
  const lines=execFileSync(exe,['-J-Duser.language=en','-classpath',file,'-p','-v',
    'com.aizistral.enigmaticlegacy.registries.EnigmaticItems','com.aizistral.enigmaticlegacy.mixin.MixinForgeHooks'],
    {encoding:'utf8',maxBuffer:4*1024*1024}).split(/\r?\n/);
  order(lines,'org.spongepowered.asm.mixin.injection.Inject(','value="RETURN"','method=["loadLootTable"]','cancellable=true','remap=false');
  for(const [field,item] of Object.entries(custom)) {
    const pos=lines.findIndex(l=>l.endsWith(' '+field+';'));
    assert(pos>=0,field);
    const attrs=lines.slice(pos,pos+13);
    order(attrs,'ConfigurableItem(','value="','ObjectHolder(','value="'+item+'"','registryName="item"');
    const label=attrs.find(l=>l.includes('value="')).split('"')[1];
    assert.equal(keys[item.split(':')[1]],label.replace(/[^a-zA-Z]/g,'')+'Enabled',field);
  }
  return Object.keys(custom).length;
}

function verifyRuntime(input,api,cls,dungeon,p,vanilla,custom,keys) {
  const {files,jars}=input;
  const forge=forgeChain(jars.forge,files.forge);
  const base='com.aizistral.enigmaticlegacy.';
  const body=api.code(cls.handler,'onLootTablesLoaded');
  verifyIds(files.forge,api,vanilla,custom);
  order(api.code(cls.super,'constructLootPool'),'fload_1','fload_2','UniformGenerator.m_165780_',
    'LootPool$Builder.m_165133_','ifnull','LootPool$Builder.m_79076_');
  order(api.code(cls.super,'itemEntryBuilderED'),'fload         5','fload         4','UniformGenerator.m_165780_',
    'SetItemDamageFunction','fload_2','fload_3','EnchantWithLevelsFunction');
  order(api.code(cls.super,'createOptionalLootEntry'),'isItemEnabled','aconst_null','m_79707_','SetItemCountFunction');
  assert(JSON.parse(jars.enigmaticlegacy.read('enigmaticlegacy.mixins.json')).mixins.includes('MixinForgeHooks'));
  order(api.code(base+'EnigmaticLegacy','EnigmaticLegacy'),'enigmaticHandler','MinecraftForge.EVENT_BUS','enigmaticHandler','IEventBus.register');
  const customLoad=api.code(base+'mixin.MixinForgeHooks','onLoadLootTable');
  at(customLoad,11,'ifeq 156');
  order(customLoad,'getReturnValue','iload_3','ifnull','unfreezePlease','LootTableLoadEvent."<init>"',
    'EnigmaticEventHandler.onLootTablesLoaded','isCanceled','LootTable.freeze','setReturnValue');
  order(api.code(base+'config.EtheriumConfigHandler','isStandalone'),'iconst_0','ireturn');
  order(api.code('com.aizistral.etherium.core.EtheriumEventHandler','onLootTablesLoaded'),'isStandalone','ifne','return','getName');
  const loot='net.minecraft.world.level.storage.loot.';
  const classes=[loot+'providers.number.UniformGenerator','net.minecraft.util.Mth',loot+'LootPool',loot+'LootTable',
    loot+'LootContext','net.minecraftforge.common.ForgeHooks','net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity'];
  const mc=inspect(files.forge,classes);
  order(mc.code(classes[0],'m_142683_'),'NumberProvider.m_142683_','NumberProvider.m_142683_','Mth.m_216271_');
  order(mc.code(classes[1],'m_216271_'),'isub','iconst_1','iadd','RandomSource.m_188503_','iload_1','iadd');
  order(mc.code(classes[2],'m_79053_'),'NumberProvider.m_142683_','iconst_0','if_icmpge','iinc','goto');
  order(mc.code(classes[3],'m_230922_'),'m_79131_','getLootTableId','ForgeHooks.modifyLoot');
  order(mc.code(classes[4],'setQueriedLootTableId'),'queriedLootTableId','ifnonnull','ifnull','putfield');
  order(mc.code(classes[5],'modifyLoot'),'setQueriedLootTableId','getAllLootMods','IGlobalLootModifier.apply');
  order(mc.code(classes[6],'m_7983_'),'aconst_null','m_59640_','m_7086_');
  order(mc.code(classes[6],'m_59640_'),'m_278676_','aconst_null','putfield','LootContextParams.f_81460_','ifnull','LootContextParams.f_81455_','LootTable.m_287188_');
  order(api.code(cls.handler,'grantStarterGear'),'ENIGMATIC_AMULET','String enigmaticlegacy.firstjoin','CURSED_RING');
  order(api.code(cls.handler,'onAdvancement'),'PacketSetEntryState','discover_spellstone','discover_scroll');
  api.in(cls.handler,'onAdvancement','EnigmaticItems.',0);
  const fields=api.code(cls.handler,'onLivingDrops').map(l=>l.match(/EnigmaticItems\.(\w+):/)?.[1]).filter(Boolean);
  assert(fields.includes('ASTRAL_DUST'));
  return {forge,customTableDirectHandler:true,etheriumStandalone:false,
    annotatedItemKeys:checkAnnotations(files.enigmaticlegacy,custom,keys),
    verifiedBuilders:checkPools(body,p,{...vanilla,...custom}),branchChecks:branches(body,dungeon.tableFields,dungeon.groups),
    livingDropsFieldReferences:[...new Set(fields)],advancementDirectItemReferences:0};
}

function checkModifier(api,m) {
  order(api.code(m,'isVanillaChest'),'getQueriedLootTableId','String minecraft:chests/','startsWith');
  const c=api.code(m,'doApply');
  order(c,'LootContextParams.f_81455_','ServerPlayer','isVanillaChest','ENIGMATIC_EYE','isItemEnabled',
    'String LootedArchitectEye','hasPersistentTag','setPersistentBoolean','ObjectArrayList.add',
    'String LootedIchorBottle','hasPersistentTag','removeIf','anyMatch','String LootedIchorBottle','setPersistentBoolean',
    'ASTRAL_FRUIT','isItemEnabled','String minecraft:chests/end_city_treasure','getQueriedLootTableId',
    'String LootedFirstEndCityChest','setPersistentBoolean','isTheCursedOne','ObjectArrayList.add',
    'EARTH_HEART','isItemEnabled','SUSPICIOUS_TABLES','earthHeartChance','ifge','ObjectArrayList.clear','ObjectArrayList.add');
  for(const [pc,needle] of [[34,'ifeq 279'],[49,'ifeq 143'],[102,'ifeq 118'],[190,'ifeq 209']])at(c,pc,needle);
  for(const key of [2,3])order(api.code(m,'lambda$doApply$'+key),'ICHOR_BOTTLE','ItemStack.m_150930_');
  order(api.code(m,'lambda$doApply$4'),'getQueriedLootTableId','ResourceLocation.equals');
}

function checkDD(file) {
  const base='org.dimdev.dimdoors.pockets.';
  const names=[base+'generator.SchematicGenerator',base+'generator.LazyPocketGenerator',
    base+'generator.PocketGenerator',base+'TemplateUtils',base+'virtual.reference.PocketGeneratorReference'];
  const api=inspect(file,names);
  order(api.code(names[0],'generateChunk'),'PocketTemplate.place','isSetupLoot','setupChunk');
  order(api.code(names[1],'lambda$setupChunk$3'),'iload_0','ifeq','Container','TickTask');
  for(const [i,m] of [[1,'lambda$setupChunk$2'],[2,'lambda$setup$5']])
    order(api.code(names[i],m),'Container.m_7983_','ifeq','ChestBlockEntity','TemplateUtils.setupLootTable');
  order(api.code(names[3],'setupLootTable'),'ChestBlockEntity','String dungeon_chest','String dispenser_projectiles',
    'LootContextParams.f_81460_','LootTable.m_287188_');
  order(api.code(names[4],'prepareAndPlacePocket'),'setupLoot','ifnull','setSetupLoot','isSetupLoot','PocketGenerator.setup');
  return {referenceCanOverride:true,lazyContainerChecksEmptyFirst:true,unpacksWithNullPlayer:true,emptyChestFallback:'dimdoors:dungeon_chest'};
}

module.exports={checkPools,branches,verifyRuntime,checkModifier,checkDD};
