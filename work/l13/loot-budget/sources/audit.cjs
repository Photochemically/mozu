'use strict';
// Only pinned archives and explicitly selected table-target declarations. Never inspect a save.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs');
const {execFileSync}=require('node:child_process');
const pins=require('../../../mod-audit/manifest.json');
const {modsDir}=require('../../loot-valuation/sources.cjs');
const {archive}=require('../../audit-lib.cjs');
const {forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const sources=require('../../loot-valuation/injections.json');
const policy=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const destination=path.join(__dirname,'audit.json');
function targets(dir){
  const found=new Set();
  let files=0;
  // The unpacked default set only. Extra resource/data packs are not inferred from the jar.
  function visit(current,inside=false){
    for(const entry of fs.readdirSync(current,{withFileTypes:true})){
      const file=path.join(current,entry.name);
      if(entry.isDirectory())visit(file,inside||entry.name==='tacz_loot_injectors');
      else if(inside&&entry.isFile()&&entry.name.endsWith('.json')){
        const ids=JSON.parse(fs.readFileSync(file,'utf8')).loot_tables;
        assert(Array.isArray(ids));files++;
        for(const id of ids){assert(/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id));found.add(id)}
      }
    }
  }
  visit(dir);
  const ids=[...found].sort();
  return {files,ids,direct:ids.filter(id=>Object.hasOwn(policy.roots,id))};
}
function ordered(s,...needles){
  let i=0;
  for(const n of needles){const at=s.indexOf(n,i);assert(at>=0,n);i=at+n.length}
}
function audit(){
  const jars=[],all=[],inject=[],blocks=[];
  for(const pin of pins){
    const file=path.join(modsDir(),pin.file),jar=archive(file);
    assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file);
    const manifest='data/forge/loot_modifiers/global_loot_modifiers.json';
    if(jar.names.includes(manifest)){
      const data=JSON.parse(jar.read(manifest));assert.equal(data.replace,false);
      for(const id of data.entries){
        const [ns,key]=id.split(':');
        const row=JSON.parse(jar.read('data/'+ns+'/loot_modifiers/'+key+'.json'));
        all.push(id);
        if(id==='silentgear:magmatic_smelting')
          assert.deepEqual(row.conditions,[{condition:'silentgear:has_trait',trait:'silentgear:magmatic'}]);
        if(ns==='immersiveengineering')blocks.push(row.conditions.find(c=>c.condition==='block_state_property').block);
      }
    }
    if(pin.file.startsWith('silent-gear-')) {
      for(const n of jar.names.filter(n=>/^data\/silentgear\/loot_tables\/inject\/minecraft\/chests\/[^/]+\.json$/.test(n))){
        const id='minecraft:chests/'+path.basename(n,'.json');
        assert(sources.tables[id].source.includes('silentgear')&&policy.roots[id]);inject.push(id);
      }
    }
    if(/^(silent-gear-|EnigmaticLegacy-|create-|tacz-)/.test(pin.file))jars.push(file);
  }
  assert.equal(jars.length,4);
  assert.deepEqual(blocks.sort(),['minecraft:grass','minecraft:tall_grass']);
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  const classes=['com.aizistral.enigmaticlegacy.objects.SpecialLootModifier','net.silentchaos512.gear.setup.SgLoot$Injector',
    'net.silentchaos512.gear.loot.modifier.BonusDropsTraitLootModifier','com.tacz.guns.loot.LootTableInjectorModifier',
    'com.tacz.guns.resource.manager.LootInjectionManager','com.simibubi.create.content.contraptions.Contraption',
    'com.simibubi.create.impl.contraption.BlockMovementChecksImpl','net.minecraft.world.entity.vehicle.AbstractMinecartContainer',
    'net.minecraft.world.level.storage.loot.LootTable','net.minecraft.world.level.storage.loot.entries.LootTableReference',
    'net.minecraft.world.entity.Entity','net.minecraft.world.entity.vehicle.ContainerEntity',
    'net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity',
    'net.minecraft.world.level.storage.loot.parameters.LootContextParams',
    'net.silentchaos512.gear.loot.condition.GearLootCondition','net.silentchaos512.gear.loot.condition.HasTraitCondition'];
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
     ['-p','-c','-classpath',[...jars,forge].join(path.delimiter),...classes],{encoding:'utf8',maxBuffer:5e6});
  const code=dump.split(/Compiled from "[^"]+\.java"/).slice(1);
  assert.equal(code.length,classes.length);
  const [el,gear,trait,mod,manager,construct,move,cart,loot,reference,entity,vehicle,block,params,tool,traitTest]=code;
  ordered(el,'ServerPlayer','isVanillaChest','ENIGMATIC_EYE','LootedArchitectEye','setPersistentBoolean','ObjectArrayList.add:',
    'LootedIchorBottle','ObjectArrayList.removeIf','Stream.anyMatch','LootedIchorBottle','setPersistentBoolean',
    'ASTRAL_FRUIT','String minecraft:chests/end_city_treasure','LootedFirstEndCityChest','setPersistentBoolean',
    'isTheCursedOne','ObjectArrayList.add:','SUSPICIOUS_TABLES','ObjectArrayList.clear');
  ordered(el,'private boolean isVanillaChest','getQueriedLootTableId','String minecraft:chests/','String.startsWith');
  ordered(gear,'onLootTableLoad','LootTableLoadEvent.getName','silentgear_injected','LootTable.addPool');
  ordered(trait,'LootContextParams.f_81463_','ItemStack','ifnull','GearHelper.isGear');
  ordered(mod,'LootContext.getQueriedLootTableId','getLootTableInjections','createStacks','ObjectArrayList.add:');
  ordered(manager,'String tacz_loot_injectors','LootTableInjection.fromJson','LootTableInjection.lootTables');
  ordered(construct,'boolean moveBlock(','Method movementAllowed:','AssemblyException.unmovableBlock','Method capture:');
  ordered(construct,'boolean movementAllowed(','BlockMovementChecks.isMovementAllowed');
  ordered(move,'boolean isMovementAllowed(','MOVEMENT_ALLOWED_CHECKS','MovementAllowedCheck.isMovementAllowed','CheckResult.PASS','CheckResult.toBoolean');
  ordered(params,'String this_entity','Field f_81455_','String killer_entity','Field f_81458_','String tool','Field f_81463_');
  ordered(tool,'getItemUsed(','LootContextParams.f_81463_','LootContextParams.f_81458_','instanceof','entity/player/Player','Player.m_21205_');
  ordered(traitTest,'getItemUsed','GearHelper.isGear','TraitHelper.getTraitLevel');
  for(const caller of [vehicle,block]){
    assert(!caller.includes('LootContextParams.f_81463_'));
    ordered(caller,'LootContextParams.f_81460_','LootContextParams.f_81455_','LootContextParamSets.f_81411_','LootTable.m_287188_');
  }
  assert(!block.includes('LootContextParams.f_81458_'));
  ordered(vehicle,'public default void m_219943_','String LootTable','String LootTableSeed','public default void m_219934_',
    'String LootTable','String LootTableSeed','instanceof','vehicle/AbstractMinecartContainer','LootContextParams.f_81458_','LootContextParams.f_81455_');
  ordered(entity,'String ForgeData','Field persistentData','String ForgeData','putfield','Field persistentData',
    'public void m_20361_','Method m_20240_','String Dimension','Method m_20258_','ForgeHooks.onTravelToDimension','Method m_20361_');
  ordered(cart,'protected void m_7380_','Method m_219943_','protected void m_7378_','Method m_219934_');
  ordered(reference,'LootTable.m_79131_');
  ordered(cart,'public void m_142687_','Entity$RemovalReason.m_146965_','Containers.','AbstractMinecart.m_142687_');
  ordered(loot,' m_230922_(','Method m_79131_','ForgeHooks.modifyLoot','public void m_287188_','Method m_230922_',
    'Method m_230924_','ObjectArrayList.iterator','Container.m_6836_');
  return {version:1,archives:pins.length,globalDeclarations:all.sort(),gearChildTables:inject.sort(),hempTargets:blocks,
    gearPrices:Object.keys(policy.unit36).filter(id=>id.startsWith('silentgear:')).sort(),
    evidence:'Pinned originals; configuration, custom resources and runtime order are separate.'};
}
if(require.main===module){
  const data=audit();
  if(process.argv.includes('--write'))fs.writeFileSync(destination,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,require(destination));
  console.log(data.archives,data.globalDeclarations.length,data.gearChildTables.length);
  if(process.env.MOZU_LOOT_TARGETS)console.log(targets(process.env.MOZU_LOOT_TARGETS));
}
module.exports={audit,targets,destination};
