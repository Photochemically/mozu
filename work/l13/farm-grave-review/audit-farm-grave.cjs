// BiC 1.7.5 农场与墓碑。仅读取锁定原件，不加载游戏类。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {archive,readNbt}=require('../audit-lib.cjs');
const {inspect,forgeDefault,extraFiles,checkPin}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {ordered}=require('../pumpkin-review/verify-pumpkin-paths.cjs');
const REPORT=path.join(__dirname,'farm-grave-review.json');
const NS='born_in_chaos_v1';
const ROOT='net.mcreator.borninchaosv.';
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const pin=manifest.find(row=>row.file.startsWith('born_in_chaos_'));
const sha256=buf=>crypto.createHash('sha256').update(buf).digest('hex');
const json=(jar,name)=>JSON.parse(jar.read('data/'+NS+'/'+name+'.json'));
function sourceFile(env=process.env) {
  return env.MOZU_BIC_JAR || (env.MOZU_MODS_DIR && path.join(env.MOZU_MODS_DIR,pin.file));
}

// 不允许只取多候选池的第一项来代表整座建筑。
function template(jar,id) {
  const name=loc=>{assert.ok(loc.startsWith(NS+':'),loc);return loc.split(':')[1];};
  const set=json(jar,'worldgen/structure_set/'+id);
  assert.equal(set.structures.length,1,id);
  const structure=json(jar,'worldgen/structure/'+name(set.structures[0].structure));
  const pool=json(jar,'worldgen/template_pool/'+name(structure.start_pool));
  assert.equal(pool.elements.length,1,id);
  const loc=pool.elements[0].element.location;
  const nbtFile='data/'+NS+'/structures/'+name(loc)+'.nbt';
  const raw=jar.read(nbtFile),data=readNbt(raw);
  const facts={set:NS+':'+id,template:loc,nbtFile,sha256:sha256(raw),size:data.size,entities:{}};
  for(const e of data.entities??[])facts.entities[e.nbt.id]=(facts.entities[e.nbt.id]??0)+1;
  return {facts,data,structure};
}
function checkBlockTable(table,block,output) {
  assert.deepEqual(table,{type:'minecraft:block',random_sequence:NS+':blocks/'+block,
    pools:[{rolls:1,conditions:[{condition:'minecraft:survives_explosion'}],
      entries:[{type:'minecraft:item',name:output}]}]},block);
  return table.pools[0].entries[0].name;
}
function graveFacts(jar,id) {
  const {facts,data}=template(jar,id);
  const stockedBlocks={},emptyContainers=[],items={},special={};
  let tombstone;
  for(const b of data.blocks) {
    const nm=data.palette[b.state].Name;
    assert.ok(!b.nbt?.LootTable,id+' also uses a loot table');
    if(b.nbt?.Items?.length){
      stockedBlocks[nm]=(stockedBlocks[nm]??0)+1;
      for(const {id,Count} of b.nbt.Items)items[id]=(items[id]??0)+Count;
    } else if(b.nbt?.Items)emptyContainers.push(nm);
    if(nm===NS+':rotten_soil')special.rotten_soil=(special.rotten_soil??0)+1;
    if(nm.startsWith(NS+':tombstone_')){assert.ok(!tombstone,id);tombstone=nm;}
  }
  assert.ok(tombstone && stockedBlocks['minecraft:chest']>=1,id);
  const block=tombstone.split(':')[1];
  const table='data/'+NS+'/loot_tables/blocks/'+block+'.json';
  const drop=checkBlockTable(JSON.parse(jar.read(table)),block,tombstone);
  return {...facts,special:{...special,tombstone_block:1},stockedBlocks,emptyContainers,
    fixedItems:items,tombstone,drop,lootSha256:sha256(jar.read(table))};
}
function farmFacts(jar) {
  const {facts,data,structure}=template(jar,'farm');
  assert.equal(facts.template,NS+':mini_ferma');
  assert.deepEqual(facts.entities,{[NS+':pumpkin_spirit']:1,'minecraft:villager':1});
  const villager=data.entities.find(e=>e.nbt.id==='minecraft:villager').nbt;
  const spirit=data.entities.find(e=>e.nbt.id===NS+':pumpkin_spirit').nbt;
  const blocks=name=>data.blocks.filter(b=>data.palette[b.state].Name==='minecraft:'+name);
  assert.equal(blocks('spawner').length,0);
  assert.equal(blocks('composter').length,1);
  assert.equal(blocks('chest').length,1);
  const chest=blocks('chest')[0].nbt;
  assert.equal(chest.LootTable,'minecraft:chests/farm_drop');
  assert.equal(chest.Items?.length??0,0);
  const raw=jar.read('data/minecraft/loot_tables/chests/farm_drop.json');
  const loot=JSON.parse(raw);
  assert.equal(loot.pools.length,1);
  const [{rolls,bonus_rolls,entries}]=loot.pools;
  const weights={};
  for(const e of entries){
    assert.equal(e.type,'minecraft:item');
    assert.ok(!e.conditions && !e.quality && !weights[e.name] && e.weight>0,e.name);
    weights[e.name]=e.weight;
  }
  const memory=villager.Brain.memories;
  return {...facts,biomes:structure.biomes,heightmap:structure.project_start_to_heightmap,
    terrain:structure.terrain_adaptation,profession:{...villager.VillagerData},
    originalMemories:{home:{...memory['minecraft:home'].value},job:{...memory['minecraft:job_site'].value}},
    composterLocal:blocks('composter')[0].pos,persistenceRequired:spirit.PersistenceRequired,
    chest:{table:chest.LootTable,sha256:sha256(raw),prefilled:chest.Items?.length??0,
      rolls,bonus_rolls,weights,totalWeight:Object.values(weights).reduce((s,n)=>s+n,0)}};
}

// 偏移锁定到原件。跳转终点与返回路径都需成立，不能只搜索方法名。
function checkConversion(lines) {
  ordered(lines,'LevelAccessor.m_5776_:',/ifne\s+258/,'Entity.m_6060_:',/ifeq\s+258/,
    'class net/minecraft/server/level/ServerLevel',/ifeq\s+107/,'SEARED_SPIRIT_NOT_DESPAWN:',
    'MobSpawnType.MOB_SUMMONED:', 'EntityType.m_262496_:',/ifnull\s+107/,
    'Entity.m_146922_:', 'Entity.m_5618_:', 'Entity.m_5616_:', 'Entity.m_146926_:',
    /107: aload\s+7/, 'Entity.m_9236_:', 'Level.m_5776_:',/ifne\s+123/,'Entity.m_146870_:',
    'String item.trident.thunder','ParticleTypes.f_123756_:',/bipush\s+10/,'ServerLevel.m_8767_:', '258: return');
}
function checkSoil(lines) {
  ordered(lines,'checkGamemode:',/ifeq\s+234/);
  const rolls=lines.filter(l=>l.includes('Math.random:'));
  assert.equal(rolls.length,3);
  const ends=[105,171,234],outcomes=['maggot','minecraft:rotten_flesh','minecraft:bone'];
  const branches=[];
  let remaining=1;
  for(const [i,start] of rolls.entries()){
    const body=lines.filter(l=>parseInt(l)>=parseInt(start)&&parseInt(l)<ends[i]);
    assert.equal(parseInt(start),i===0?21:ends[i-1]);
    ordered(body,'Math.random:', 'double 0.25d','dcmpg',new RegExp('ifge\\s+'+ends[i]+'$'),
      'class net/minecraft/server/level/ServerLevel');
    if(i===0)ordered(body,'MAGGOT:', 'MobSpawnType.MOB_SUMMONED:', 'EntityType.m_262496_:',/ifnull\s+102/,'Entity.m_146922_:');
    else {
      ordered(body,'class net/minecraft/world/entity/item/ItemEntity',i===1?'Items.f_42583_':'Items.f_42500_',
        /bipush\s+10/,'ItemEntity.m_32010_:','ServerLevel.m_7967_:');
      const add=body.findIndex(l=>l.includes('ServerLevel.m_7967_:'));
      assert.match(body[add+1],/: pop$/);
    }
    if(i<2)assert.match(body.at(-1),/goto\s+234$/);
    const probability=remaining*0.25;
    branches.push({kind:i===0?'MOB_SUMMONED':'ItemEntity',outcome:i===0?NS+':'+outcomes[i]:outcomes[i],probability});
    remaining-=probability;
  }
  assert.match(lines.at(-1),/234: return$/);
  return [...branches,{kind:'none',probability:remaining}];
}
function checkCallback(lines,procedure){
  ordered(lines,'Block.onDestroyedByPlayer:',/istore\s+7/,procedure+'.execute:',/iload\s+7/,'ireturn');
  assert.ok(!lines.some(l=>/: (if|goto|[al]?return)/.test(l)),'Unexpected callback guard');
}

function checkSpawn(lines) {
  ordered(lines,'m_262451_:', /astore\s+8/,/aload\s+8/,/ifnull\s+28/, /aload\s+8/,
    /ServerLevel\.m_47205_:\(Lnet\/minecraft\/world\/entity\/Entity;\)V/,/28: aload\s+8/,'30: areturn');
}
function checkExplosion(lines) {
  ordered(lines,'LootContextParams.f_81464_:',/ifnull\s+46/,'fconst_1','Float.floatValue:','fdiv',
    'RandomSource.m_188501_:',/fload\s+4/,'fcmpg',/ifgt\s+44/,'iconst_1',/goto\s+45/,
    '44: iconst_0','45: ireturn','46: iconst_1','47: ireturn');
}
function verifyEngine(files) {
  const names=['world.level.Explosion','world.level.storage.loot.predicates.ExplosionCondition',
    'world.level.storage.loot.LootPool','world.entity.EntityType','world.level.ServerLevelAccessor',
    'server.level.ServerLevel','world.level.entity.PersistentEntitySectionManager',
    'world.level.NaturalSpawner','server.level.ServerPlayerGameMode'].map(n=>'net.minecraft.'+n);
  const api=inspect(files.srg,names);
  const body=(c,m)=>api.code(names.find(n=>n.endsWith('.'+c)),m);
  ordered(body('EntityType','m_262496_'),'m_262455_:','areturn');
  checkSpawn(body('EntityType','m_262455_'));
  ordered(body('ServerLevelAccessor','m_47205_'),'Entity.m_20199_:', 'Stream.forEach:', 'return');
  ordered(body('ServerLevel','m_7967_'),'m_8872_:','ireturn');
  ordered(body('ServerLevel','m_8872_'),'PersistentEntitySectionManager.m_157533_:',/ifeq\s+44/,
    'onAddedToWorld:', '44: iconst_0', 'ireturn');
  ordered(body('PersistentEntitySectionManager','m_157533_'),'m_157538_:');
  ordered(body('PersistentEntitySectionManager','m_157538_'),'EntityJoinLevelEvent.', 'IEventBus.post:',
    /ifeq\s+38/,'iconst_0','ireturn','addEntityWithoutEvent:');
  ordered(body('NaturalSpawner','m_186524_'),'Mob.m_21532_:', /ifne\s+26/, 'Mob.m_8023_:',
    /ifeq\s+82/, /goto\s+26/,'Entity.getClassification:', 'MobCategory.MISC:');
  ordered(body('Explosion','m_46075_'),'BlockInteraction.DESTROY_WITH_DECAY:',/if_acmpne\s+397/,
    'LootContextParams.f_81464_:', 'f_46017_:', 'LootParams$Builder.m_287286_:', 'BlockState.m_287290_:','BlockState.onBlockExploded:');
  checkExplosion(body('ExplosionCondition','test'));
  ordered(body('LootPool','m_79053_'),'NumberProvider.m_142683_:', 'NumberProvider.m_142688_:',
    'LootContext.m_78945_:', 'fmul', 'Mth.m_14143_:', 'iadd');
  ordered(body('ServerPlayerGameMode','m_9280_'),'ForgeHooks.onBlockBreakEvent:', 'iconst_m1',
    /if_icmpne\s+33/,'iconst_0','ireturn','m_9295_:', /ifeq\s+137/,'removeBlock:', 'ireturn',
    'removeBlock:', 'Block.m_6240_:');
  ordered(body('ServerPlayerGameMode','removeBlock'),'BlockState.onDestroyedByPlayer:');

  const fake='net.minecraftforge.common.util.FakePlayer',events='net.minecraftforge.event.ForgeEventFactory';
  const forge=inspect(files.uni,[fake,events]);
  for(const method of ['checkSpawnPosition','checkSpawnPositionSpawner'])
    forge.in(events,method,'MobSpawnEvent$PositionCheck."<init>":',1);
  const deploy='com.simibubi.create.content.kinetics.deployer.Deployer';
  const create=inspect(files.create,[deploy+'Handler',deploy+'FakePlayer']);
  ordered(create.code(deploy+'Handler','activateInner'),'tryHarvestBlock:');
  ordered(create.code(deploy+'Handler','tryHarvestBlock'),'ForgeHooks.onBlockBreakEvent:',
    'iconst_m1',/if_icmpne\s+32/,'iconst_0','ireturn','BlockState.onDestroyedByPlayer:',
    /ifne\s+242/,'iconst_1','ireturn',/ifne\s+261/,'ireturn','Block.m_49874_:');
  // One header pass also checks the invokedynamic consumer in the void add-with-passengers loop.
  const javap=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const headers=execFileSync(javap,['-J-Duser.language=en','-v','-p','-classpath',Object.values(files).join(path.delimiter),
    'net.minecraft.world.level.ServerLevelAccessor',fake,deploy+'FakePlayer',
    ...['SearedSpiritNotDespawn','Maggot','PumpkinSpirit'].map(n=>ROOT+'entity.'+n+'Entity')],{encoding:'utf8',maxBuffer:8388608});
  assert.ok(headers.includes('REF_invokeInterface net/minecraft/world/level/LevelWriter.m_7967_:(Lnet/minecraft/world/entity/Entity;)Z'));
  for(const [name,base] of [[fake,'net.minecraft.server.level.ServerPlayer'],[deploy+'FakePlayer',fake],
    [ROOT+'entity.PumpkinSpiritEntity','net.minecraft.world.entity.animal.Animal'],
    ...['SearedSpiritNotDespawn','Maggot'].map(n=>[ROOT+'entity.'+n+'Entity','net.minecraft.world.entity.monster.Monster'])])
    assert.ok(headers.includes('class '+name+' extends '+base),name);
}
function verifyBiC(file,jar) {
  const spirit=ROOT+'procedures.PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure';
  const destroy=ROOT+'procedures.GraveDestroyerProcedure';
  const soil=ROOT+'procedures.RottenSoilPriRazrushieniiBlokaIghrokomProcedure';
  const soilBlock=ROOT+'block.RottenSoilBlock',registry=ROOT+'init.BornInChaosV1ModEntities';
  const [pumpkin,seared,maggot]=['PumpkinSpirit','SearedSpiritNotDespawn','Maggot'].map(n=>ROOT+'entity.'+n+'Entity');
  const stones=jar.names.filter(n=>/^net\/mcreator\/borninchaosv\/block\/Tombstone\w+Block\.class$/.test(n))
    .map(n=>n.slice(0,-6).replaceAll('/','.')).sort();
  assert.equal(stones.length,19);
  const api=inspect(file,[spirit,destroy,soil,soil+'$1',soilBlock,registry,pumpkin,seared,maggot,...stones]);
  const registrations=api.code(registry,'<clinit>');
  for(const id of ['pumpkin_spirit','seared_spirit_not_despawn','maggot']){
    const start=registrations.findIndex(l=>l.endsWith('String '+id));
    assert.ok(start>=0,id);
    const entry=registrations.slice(start,registrations.findIndex((l,i)=>i>start&&l.includes('putstatic'))+1);
    ordered(entry,'MobCategory.MONSTER:', 'Field '+id.toUpperCase()+':');
  }
  for(const name of [pumpkin,seared]){
    api.in(name,name.split('.').pop(),'m_21530_:',1);
    ordered(api.code(name,'m_6785_'),'iconst_0','ireturn');
  }
  api.in(maggot,null,'m_21530_:',0);
  ordered(api.code(pumpkin,'m_8099_'),'HurtByTargetGoal','NearestAttackableTargetGoal','class net/minecraft/world/entity/monster/Monster');
  for(const name of [seared,maggot])ordered(api.code(name,'m_8099_'),'NearestAttackableTargetGoal','class net/minecraft/world/entity/player/Player');
  api.in(pumpkin,'m_6075_','PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure.execute:',1);
  checkConversion(api.code(spirit,'execute'));
  for(const name of [soilBlock,...stones]){
    const procedure=(name===soilBlock?soil:destroy).split('.').pop();
    checkCallback(api.code(name,'onDestroyedByPlayer'),procedure);
    api.in(name,null,procedure+'.execute:',1);
    api.definesNone(name,/^(onBlockExploded|onDestroyedByExplosion|m_7592_)$/);
  }
  ordered(api.code(soilBlock,'m_7753_'),/bipush\s+15/,'ireturn');
  ordered(api.code(destroy,'execute'),'class net/minecraft/server/level/ServerPlayer',/ifeq\s+100/,
    'String born_in_chaos_v1:grave_ravager','ServerAdvancementManager.m_136041_:',
    'AdvancementProgress.m_8193_:',/ifne\s+100/,'AdvancementProgress.m_8219_:',
    'PlayerAdvancements.m_135988_:', 'pop', /goto\s+64/,'100: return');
  api.in(destroy,'execute','GameType',0);
  ordered(api.code(soil+'$1','checkGamemode'),'class net/minecraft/server/level/ServerPlayer',
    'ServerPlayerGameMode.m_9290_:','GameType.SURVIVAL:',/if_acmpne\s+29/,
    'iconst_1',/goto\s+30/,'29: iconst_0','30: ireturn');
  return checkSoil(api.code(soil,'execute'));
}

// Keep the guard conclusion tied to the actual Java policy, not a second implementation in JS.
function checkBridge(read) {
  const java=rel=>read(rel).replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
  const guard=java('portal/OverworldSpawnGuard');
  assert.ok(guard.includes('positionCheck(MobSpawnEvent.PositionCheckevent)'));
  assert.ok(guard.includes('getCategory()==MobCategory.MONSTER||entityinstanceofMonster'));
  assert.ok(guard.includes('denyOverworldEnvironmentalSpawn(level.dimension().equals(Level.OVERWORLD),event.getSpawnType()==MobSpawnType.NATURAL,hostile,namespace)){event.setResult(Event.Result.DENY)'));
  assert.ok(java('domain/OverworldSpawnPolicy').includes('if(!overworld||!natural||!hostile)returnfalse;return!"minecraft".equals(namespace);'));
  assert.ok(java('domain/PocketPopulation').includes('CHILDREN=Set.of(IMP,"born_in_chaos_v1:maggot")'));
  assert.ok(java('portal/TowerSummons').includes('mob.getSpawnType()==MobSpawnType.MOB_SUMMONED'));
  const pocket=java('portal/InstanceSpawnGuard');
  ordered(pocket.split(';'),'summon(EntityJoinLevelEventevent)','PocketPopulation.managedChild(id,true)',
    'roster.filtersPocket(tier,door,content)','PocketPopulation.limit(','event.setCanceled(true)');
}
function scan(file=sourceFile()){
  assert.ok(file,'Set MOZU_BIC_JAR or MOZU_MODS_DIR');
  const jar=archive(file);
  checkPin('BiC',jar.sha256,pin.sha256);
  const files={bic:file,...extraFiles(file,manifest),uni:process.env.MOZU_FORGE_UNIVERSAL_JAR||forgeDefault('universal')};
  const sources=[{file:pin.file,sha256:jar.sha256}];
  for(const [name,filename,expected] of [
    ['srg','forge-1.20.1-47.4.10-srg.jar','957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f'],
    ['uni','forge-1.20.1-47.4.10-universal.jar','bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1'],
    ['create','create-1.20.1-6.0.8.jar',manifest.find(x=>x.file==='create-1.20.1-6.0.8.jar').sha256]]){
    const hash=sha256(fs.readFileSync(files[name]));
    checkPin(name,hash,expected);
    sources.push({file:filename,sha256:hash});
  }

  const farm=farmFacts(jar);
  const perGrave=jar.names.filter(n=>/^data\/born_in_chaos_v1\/worldgen\/structure_set\/grave[^/]*\.json$/.test(n))
    .sort().map(n=>graveFacts(jar,path.basename(n,'.json')));
  assert.equal(perGrave.length,19);
  assert.equal(new Set(perGrave.map(g=>g.tombstone)).size,19);
  const advancement=json(jar,'advancements/grave_ravager');
  const soil=json(jar,'loot_tables/blocks/rotten_soil');
  const blockDrop=checkBlockTable(soil,'rotten_soil','minecraft:dirt');
  checkBridge(rel=>fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge',rel+'.java'),'utf8'));
  const branches=verifyBiC(file,jar);
  verifyEngine(files);
  return {schema:2,sources,scope:'锁定原件、桥接守卫和指定回调静态审查，未修改建筑生成或实机验收',
    guard:{overworld:'NATURAL',conversion:'MOB_SUMMONED',coversConversion:false,
      pocket:'InstanceSpawnGuard 条件式检查 maggot 共享上限，灼烧之魂未列入该子怪集合'},
    farm:{...farm,spirit:{base:'Animal',category:'MONSTER',conversion:'born_in_chaos_v1:seared_spirit_not_despawn',
      condition:'server baseTick + isOnFire',persistentTarget:true,removeOnNull:true,
      failure:'spawn 返回创建的引用，入场取消仍可非空。原实体按逻辑侧检查后 discard，无回滚。'}},
    graves:{count:perGrave.length,
      rottenSoilException:perGrave.filter(g=>!g.special.rotten_soil).map(g=>g.set),
      soilBlocks:perGrave.reduce((n,g)=>n+(g.special.rotten_soil??0),0),
      prefilledChests:perGrave.reduce((n,g)=>n+g.stockedBlocks['minecraft:chest'],0),
      animalGraves:perGrave.filter(g=>Object.keys(g.entities).length).map(g=>g.set),
      callback:'onDestroyedByPlayer 在父实现返回后执行，返回 false 也不跳过过程',
      advancement:{id:NS+':grave_ravager',frame:advancement.display.frame,parent:advancement.parent,
        criteria:advancement.criteria,rewards:advancement.rewards,gate:'ServerPlayer + !isDone'},
      rottenSoil:{gate:'SURVIVAL',branches,blockDrop,lightBlock:15,
        failure:'召唤和两次物品投放均不核实最终入场，不重抽'},
      explosion:'survives_explosion 无半径时通过，有半径时 random.nextFloat() <= 1 / radius',
      perGrave},
    fingerprints:Object.fromEntries(['advancements/grave_ravager','loot_tables/blocks/rotten_soil']
      .map(name=>[name,sha256(jar.read('data/'+NS+'/'+name+'.json'))]))};
}
if(require.main===module){
  const result=scan();
  if(process.argv.length===3 && process.argv[2]==='--write')fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  else if(process.argv.length===2)assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  else throw Error('Expected no options (check) or --write');
  console.log('Verified',result.sources.length,'sources,',result.graves.count,'graves,',result.graves.prefilledChests,
    'stocked chests,',result.graves.soilBlocks,'soil blocks,',result.farm.chest.totalWeight,'farm pool weight');
}
module.exports={scan,sourceFile,checkConversion,checkSoil,checkCallback,checkBlockTable,checkSpawn,checkExplosion,checkBridge};
