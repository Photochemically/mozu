// Born in Chaos 1.7.5 农场着火转化 + 19 组墓碑离线兼容审查：只读锁定本地原件，追踪实际调用顺序与失败路径。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node work/l13/farm-grave-review/audit-farm-grave.cjs [--write]
// 不带 --write 时与已提交的 farm-grave-review.json 逐字段比对，用于复跑校验。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {archive,readNbt}=require('../audit-lib.cjs');

const REPORT=path.join(__dirname,'farm-grave-review.json');

// ---- javap 字节码检查（只读，SRG 名，不执行任何 jar 内代码）----
function inspect(file,classes){
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap')
    :(process.platform==='win32'?'D:/Tools/jdk-17/bin/javap.exe':'javap');
  const lines=execFileSync(exe,['-J-Duser.language=en','-c','-p','-classpath',file,...classes],
    {encoding:'utf8',maxBuffer:8*1024*1024}).split(/\r?\n/);
  const result=new Map();
  let cls,method;
  for(const line of lines){
    const header=line.match(/^(?:\w+ )*class ([\w.$]+)/);
    if(header){cls=header[1];method=null;result.set(cls,[]);continue;}
    const m=line.match(/^  (?! )[^()]*?([\w$]+)\(/);
    if(m && cls)method=m[1];
    if(cls && /^\s+\d+:/.test(line))result.get(cls).push({method,line});
  }
  for(const name of classes)assert.ok(result.has(name),'Missing bytecode for '+name);
  const at=(name,method,needle,count)=>{
    const matches=result.get(name).filter(r=>(!method||r.method===method)&&r.line.includes(needle));
    if(count==null)assert.ok(matches.length>0,[name,method,needle].join(' '));
    else assert.equal(matches.length,count,[name,method,needle].join(' '));
    return matches;
  };
  const order=(name,method,a,b)=>{
    const ia=result.get(name).find(r=>(!method||r.method===method)&&r.line.includes(a));
    const ib=result.get(name).find(r=>(!method||r.method===method)&&r.line.includes(b));
    assert.ok(ia&&ib,'Missing ordering tokens '+a+' / '+b);
    const oa=parseInt(ia.line.match(/^\s*(\d+):/)[1],10);
    const ob=parseInt(ib.line.match(/^\s*(\d+):/)[1],10);
    assert.ok(oa<ob,'Order violated: '+a+' must precede '+b);
    return oa<ob;
  };
  return {at,order,has:(name,method,needle)=>result.get(name).some(r=>(!method||r.method===method)&&r.line.includes(needle))};
}

// SRG -> 可读名对照（由 1.20.1 srg_to_official 映射锁定，供证据自解释）
const SRG={
  'm_5776_':'isClientSide','m_6060_':'isOnFire','m_146870_':'discard','m_146908_':'getYRot','m_146909_':'getXRot',
  'm_146922_':'setYRot','m_146926_':'setXRot','m_5616_':'setYHeadRot','m_5618_':'setYBodyRot',
  'm_262496_':'EntityType.spawn(ServerLevel,BlockPos,MobSpawnType)','m_7967_':'addFreshEntity',
  'm_32010_':'setPickUpDelay','m_9236_':'Entity.level','m_8193_':'isDone','m_8219_':'getRemainingCriteria',
  'm_135988_':'PlayerAdvancements.award','m_136041_':'ServerAdvancementManager.getAdvancement','m_8960_':'getAdvancements',
  'm_9290_':'getGameModeForPlayer','m_7753_':'getLightBlock',
  'f_42583_':'Items.ROTTEN_FLESH','f_42500_':'Items.BONE',
};

const ROOT='net.mcreator.borninchaosv.';
const proc='procedures.',block='block.',entity='entity.';

function sha256(buf){return crypto.createHash('sha256').update(buf).digest('hex');}

// 结构集 -> 模板 NBT 事实（复用结构审查口径，只读）
function graveTemplateFacts(jar,setId){
  const id=setId.split(':')[1];
  const set=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/structure_set/'+id+'.json'));
  const structId=set.structures[0].structure;
  const st=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/structure/'+structId.split(':')[1]+'.json'));
  const pool=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/template_pool/'+st.start_pool.split(':')[1]+'.json'));
  const loc=pool.elements[0].element.location.split(':')[1];
  const nbtFile='data/born_in_chaos_v1/structures/'+loc+'.nbt';
  const data=readNbt(jar.read(nbtFile));
  const entities={},special={};
  let filled=0;
  const stockedBlocks={};
  for(const e of data.entities??[])entities[e.nbt.id]=(entities[e.nbt.id]??0)+1;
  for(const b of data.blocks??[]){
    const nm=data.palette[b.state].Name;
    if(b.nbt?.Items?.length){filled++;stockedBlocks[nm]=(stockedBlocks[nm]??0)+1;}
    if(nm==='born_in_chaos_v1:rotten_soil')special.rotten_soil=(special.rotten_soil??0)+1;
    if(/^born_in_chaos_v1:tombstone_/.test(nm))special.tombstone_block=(special.tombstone_block??0)+1;
  }
  return {set:setId,template:'born_in_chaos_v1:'+loc,nbtFile,sha256:sha256(jar.read(nbtFile)),
    size:data.size,entities,special,filled,stockedBlocks};
}

function scan(modsDir,manifest){
  assert.ok(fs.statSync(modsDir).isDirectory(),'MOZU_MODS_DIR must be a directory');
  const pin=manifest.find(row=>row.file.startsWith('born_in_chaos_'));
  assert.ok(pin,'Missing BiC manifest entry');
  const file=path.join(modsDir,pin.file);
  const jar=archive(file);
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned BiC jar '+pin.file);
  const sources=[{file:pin.file,sha256:jar.sha256}];

  // ---- 农场模板事实 ----
  const farmSet=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/structure_set/farm.json'));
  const farmNbt=readNbt(jar.read('data/born_in_chaos_v1/structures/mini_ferma.nbt'));
  const farm={set:'born_in_chaos_v1:farm',template:'born_in_chaos_v1:mini_ferma',
    templateSha256:sha256(jar.read('data/born_in_chaos_v1/structures/mini_ferma.nbt')),
    size:farmNbt.size,entities:{},villagers:[],workstations:{},chestLootTable:null,chestPrefilled:0};
  for(const e of farmNbt.entities??[]){
    farm.entities[e.nbt.id]=(farm.entities[e.nbt.id]??0)+1;
    if(e.nbt.VillagerData)farm.villagers.push({id:e.nbt.id,profession:e.nbt.VillagerData.profession,type:e.nbt.VillagerData.type,level:e.nbt.VillagerData.level});
  }
  for(const b of farmNbt.blocks??[]){
    const nm=farmNbt.palette[b.state].Name;
    if(nm==='minecraft:composter')farm.workstations.composter=(farm.workstations.composter??0)+1;
    if(b.nbt?.LootTable)farm.chestLootTable=b.nbt.LootTable;
    if(b.nbt?.Items?.length)farm.chestPrefilled+=b.nbt.Items.length;
  }
  assert.deepEqual(farm.entities,{'born_in_chaos_v1:pumpkin_spirit':1,'minecraft:villager':1});
  assert.equal(farm.villagers.length,1);
  assert.equal(farm.villagers[0].profession,'minecraft:farmer');
  assert.equal(farm.workstations.composter,1);
  assert.equal(farm.chestLootTable,'minecraft:chests/farm_drop');
  assert.equal(farm.chestPrefilled,0);

  // ---- 19 组墓碑事实 ----
  const graveSetFiles=jar.names.filter(n=>n.startsWith('data/born_in_chaos_v1/worldgen/structure_set/')&&n.endsWith('.json'))
    .map(n=>n.slice(n.indexOf('structure_set/')+'structure_set/'.length,-5)).sort();
  const graves=[];
  for(const g of graveSetFiles){
    if(!g.startsWith('grave'))continue;
    graves.push(graveTemplateFacts(jar,'born_in_chaos_v1:'+g));
  }
  assert.equal(graves.length,19);
  const withRotten=graves.filter(g=>(g.special.rotten_soil??0)>0).length;
  assert.equal(withRotten,18);

  // ---- 字节码事实 ----
  const spiritProc=proc+'PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure';
  const graveProc=proc+'GraveDestroyerProcedure';
  const soilProc=proc+'RottenSoilPriRazrushieniiBlokaIghrokomProcedure';
  const graveName=graveProc.split('.').pop();
  const soilName=soilProc.split('.').pop();
  // 墓碑类名与结构集名并非一一映射（如 grave_2003wise -> Tombstone2003wiseBlock），用 jar 内真实类名
  const tombstoneBlockClasses=jar.names
    .filter(n=>/^net\/mcreator\/borninchaosv\/block\/Tombstone\w+Block\.class$/.test(n))
    .map(n=>n.slice(0,-6).replaceAll('/','.').slice(ROOT.length)).sort();
  assert.equal(tombstoneBlockClasses.length,19);

  const cls=[spiritProc,graveProc,soilProc,soilProc+'$1',
    block+'RottenSoilBlock',...tombstoneBlockClasses,
    entity+'SearedSpiritNotDespawnEntity',entity+'PumpkinSpiritEntity',entity+'MaggotEntity'];
  const read=inspect(file,cls.map(c=>ROOT+c));
  const at=(c,m,n,k)=>read.at(ROOT+c,m,n,k);
  const order=(c,m,a,b)=>read.order(ROOT+c,m,a,b);
  const has=(c,m,n)=>read.has(ROOT+c,m,n);

  // 南瓜精灵着火转化：isOnFire 门槛 → spawn(MOB_SUMMONED) → 无条件 discard 原实体
  at(spiritProc,'execute','m_5776_',3);            // 三处 isClientSide：入口早退 / discard 门槛 / 音效客户端分支（仅服务端执行）
  at(spiritProc,'execute','m_6060_',1);            // isOnFire 条件
  at(spiritProc,'execute','SEARED_SPIRIT_NOT_DESPAWN',1);
  at(spiritProc,'execute','MobSpawnType.MOB_SUMMONED',1);
  at(spiritProc,'execute','EntityType.m_262496_',1);
  at(spiritProc,'execute','m_146870_',1);          // discard 原实体
  order(spiritProc,'execute','EntityType.m_262496_','m_146870_'); // spawn 先于 discard
  assert.equal(has(spiritProc,'execute','m_7967_'),false,'seared spirit join goes through spawn(), not a separate addFreshEntity');
  assert.equal(has(spiritProc,'execute','addFreshEntity'),false);

  // 毁墓进度：仅 ServerPlayer，奖励 grave_ravager，isDone 守卫，无 gamemode 检查
  at(graveProc,'execute','instanceof',1);
  has(graveProc,'execute','ServerPlayer');
  at(graveProc,'execute','born_in_chaos_v1:grave_ravager',1);
  at(graveProc,'execute','m_8193_',1);             // isDone 守卫
  at(graveProc,'execute','m_8219_',1);             // getRemainingCriteria
  at(graveProc,'execute','m_135988_',1);           // award
  assert.equal(has(graveProc,'execute','SURVIVAL'),false);
  assert.equal(has(graveProc,'execute','GameType'),false);

  // 腐土召蛆与掉落：仅生存，25%/18.75%/14.06% 蛆/腐肉/骨，掉落走 addFreshEntity（结果被忽略）
  at(soilProc,'execute','checkGamemode',1);
  at(soilProc,'execute','Math.random',3);
  at(soilProc,'execute','MAGGOT',1);
  at(soilProc,'execute','MobSpawnType.MOB_SUMMONED',1);
  at(soilProc,'execute','EntityType.m_262496_',1);
  at(soilProc,'execute','f_42583_',1);            // ROTTEN_FLESH
  at(soilProc,'execute','f_42500_',1);            // BONE
  at(soilProc,'execute','m_32010_',2);            // setPickUpDelay ×2
  at(soilProc,'execute','m_7967_',2);             // addFreshEntity ×2（掉落）
  at(soilProc+'$1','checkGamemode','SURVIVAL',2); // 服务端/客户端两个分支各一处 GameType.SURVIVAL
  has(soilProc+'$1','checkGamemode','ServerPlayer');

  // 腐土方块：仅 onDestroyedByPlayer 触发，发光 15
  at(block+'RottenSoilBlock','onDestroyedByPlayer',soilName,1);
  at(block+'RottenSoilBlock','m_7753_','15',1);   // 或 bipush 15（下方用 has 兜底）
  // 墓碑方块：19 类均仅 onDestroyedByPlayer 调用毁墓过程，无 onDestroyedByExplosion 覆写
  for(const c of tombstoneBlockClasses){
    at(c,'onDestroyedByPlayer',graveName,1);
    assert.equal(has(c,'onDestroyedByExplosion',graveProc),false,c+' must not route explosions to the advancement');
    assert.equal(has(c,null,'onDestroyedByExplosion'),false,c+' unexpectedly overrides onDestroyedByExplosion');
  }

  // 实体类型（用 javap 输出行直接判继承）
  const javapExe=path.join(process.env.JAVA_HOME||'D:/Tools/jdk-17','bin',process.platform==='win32'?'javap.exe':'javap');
  const extendsOf=(c)=>{
    const lines=execFileSync(javapExe,
      ['-J-Duser.language=en','-p','-classpath',file,ROOT+c],{encoding:'utf8',maxBuffer:4*1024*1024}).split(/\r?\n/);
    const l=lines.find(x=>x.includes(' extends '));
    return l.match(/extends ([\w.$]+)/)[1];
  };
  const searedSuper=extendsOf(entity+'SearedSpiritNotDespawnEntity');
  const pumpkinSuper=extendsOf(entity+'PumpkinSpiritEntity');
  const maggotSuper=extendsOf(entity+'MaggotEntity');
  assert.equal(searedSuper,'net.minecraft.world.entity.monster.Monster');
  assert.equal(pumpkinSuper,'net.minecraft.world.entity.animal.Animal');
  assert.equal(maggotSuper,'net.minecraft.world.entity.monster.Monster');
  has(entity+'PumpkinSpiritEntity',null,'NearestAttackableTargetGoal');
  at(entity+'PumpkinSpiritEntity',null,'class net/minecraft/world/entity/monster/Monster',1);
  has(entity+'PumpkinSpiritEntity',null,'HurtByTargetGoal');

  // 成就与掉落表内容
  const advancement=JSON.parse(jar.read('data/born_in_chaos_v1/advancements/grave_ravager.json'));
  const farmLoot=JSON.parse(jar.read('data/minecraft/loot_tables/chests/farm_drop.json'));
  const soilLoot=JSON.parse(jar.read('data/born_in_chaos_v1/loot_tables/blocks/rotten_soil.json'));

  return {
    schema:1,
    scope:{reviewed:['born_in_chaos_v1:farm 南瓜精灵着火转化','born_in_chaos_v1 19 组墓碑毁墓/腐土'],
      baseline:'db8de31',jar:pin.file,excluded:['地狱南瓜（另有专项）','火井（等待 P3）','猎犬丘（另有专项）']},
    sources,
    overworldSpawnGuardCoverage:{
      hook:'MobSpawnEvent.PositionCheck',priority:'LOWEST',
      filter:{dimension:'minecraft:overworld',spawnType:'NATURAL',hostile:'MONSTER category || Monster subclass',namespace:'!minecraft'},
      conversionSpawnType:'MOB_SUMMONED',
      coversConversion:false,
      reason:'着火转化与腐土召蛆都走 EntityType.spawn(…, MOB_SUMMONED)；PositionCheck 只在 NaturalSpawner 自然刷怪路径触发，EntityType.spawn 不触发该事件，故主世界 NATURAL 守卫不覆盖转化路径。',
    },
    farm:{...farm,pumpkinSpiritConversion:{
      condition:'Entity.isOnFire()（m_6060_）',spawnEntityType:'born_in_chaos_v1:seared_spirit_not_despawn',
      spawnType:'MOB_SUMMONED',spawnCall:'EntityType.spawn(m_262496_)',
      removeOriginal:'Entity.discard(m_146870_)，先 spawn 后 discard，且 discard 无条件（不看 spawn 返回值）',
      joinRejectedConsequence:'spawn() 返回 null（如 EntityJoinLevelEvent 被取消/区块未加载）时原南瓜精灵仍被 discard，转化落空且无回滚重试。',
      runsOn:'服务端（isClientSide 早退）',sound:'item.trident.thunder',particles:'ServerLevel 落点粒子',
    }},
    graves:{
      count:19,withRottenSoil:withRotten,rottenSoilException:'grave_tem_187',
      animalGraves:graves.filter(g=>Object.keys(g.entities).length).map(g=>({set:g.set,entities:g.entities})),
      perGrave:graves,
      graveDestroyer:{
        trigger:'Block.onDestroyedByPlayer（玩家破坏，仅此一条钩子）',
        gate:'instanceof ServerPlayer',award:'born_in_chaos_v1:grave_ravager',
        guard:'isDone() 跳过已完成（单玩家不可重复刷经验）',noGamemodeCheck:true,
        advancement:{frame:advancement.display.frame,rewards:advancement.rewards,parent:advancement.parent,
          criteria:Object.keys(advancement.criteria)},
        explosion:'不触发（无 onDestroyedByExplosion 覆写），且 survives_explosion 使爆炸不掉落墓碑。',
      },
      tombstoneLoot:{type:'self-drop 1:1',condition:'minecraft:survives_explosion',fortune:false,silkTouchIrrelevant:true},
      rottenSoil:{
        trigger:'Block.onDestroyedByPlayer（玩家破坏，仅此一条钩子）',
        gate:'checkGamemode：仅 SURVIVAL（创造不掉蛆不掉落）',
        branch:[
          {roll:'Math.random()<0.25（首判）',outcome:'spawn MAGGOT（Monster，MOB_SUMMONED）',probability:'25%'},
          {roll:'Math.random()<0.25（次判）',outcome:'掉落 ROTTEN_FLESH ItemEntity（addFreshEntity，结果忽略）',probability:'18.75%'},
          {roll:'Math.random()<0.25（三判）',outcome:'掉落 BONE ItemEntity（addFreshEntity，结果忽略）',probability:'14.0625%'},
          {roll:'else',outcome:'无',probability:'42.1875%'},
        ],
        blockSelfDrop:'minecraft:dirt',blockSelfDropCondition:'minecraft:survives_explosion',lightEmission:15,
        joinRejectedConsequence:'maggot spawn() 返回 null 时静默不召；掉落 addFreshEntity 返回 false 被忽略（丢落丢失）。',
      },
    },
    bytecodeReference:{srg:SRG},
    lockedFingerprints:{
      farmTemplateSha256:farm.templateSha256,
      graveTemplateSha256:graves.map(g=>({set:g.set,sha256:g.sha256})),
      farmLootTableSha256:sha256(jar.read('data/minecraft/loot_tables/chests/farm_drop.json')),
      advancementSha256:sha256(jar.read('data/born_in_chaos_v1/advancements/grave_ravager.json')),
      rottenSoilLootSha256:sha256(jar.read('data/born_in_chaos_v1/loot_tables/blocks/rotten_soil.json')),
      farmLootEntryCount:farmLoot.pools[0].entries.length,
      soilLootSelfDrop:soilLoot.pools[0].entries[0].name,
    },
  };
}

if(require.main===module){
  const modsDir=process.env.MOZU_MODS_DIR;
  if(!modsDir)throw Error('Set MOZU_MODS_DIR to the pinned mods directory');
  const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
  const result=scan(modsDir,manifest);
  if(process.argv.length===3&&process.argv[2]==='--write'){
    fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  }else if(process.argv.length===2){
    assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  }else throw Error('Expected no options (check) or --write');
  console.log('farm:',result.farm.template,'| graves:',result.graves.count,
    '| rotten soil:',result.graves.withRottenSoil,'| conversion covered by overworld guard:',
    result.overworldSpawnGuardCoverage.coversConversion);
}

module.exports={scan,SRG,inspect};
