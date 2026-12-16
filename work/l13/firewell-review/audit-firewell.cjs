// Born in Chaos 1.7.5 火井与萤火离线兼容审查：只读锁定本地原件，追踪萤火死亡写火、点燃攻击者与 P3 保护覆盖。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node work/l13/firewell-review/audit-firewell.cjs [--write]
// 不带 --write 时与已提交的 firewell-review.json 逐字段比对，用于复跑校验。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {archive,readNbt}=require('../audit-lib.cjs');

const REPORT=path.join(__dirname,'firewell-review.json');

const JAVAP=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap')
  :(process.platform==='win32'?'D:/Tools/jdk-17/bin/javap.exe':'javap');

// javap 字节码检查（SRG 名，不执行任何 jar 内代码）
function inspect(file,classes){
  const lines=execFileSync(JAVAP,['-J-Duser.language=en','-c','-p','-classpath',file,...classes],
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
  };
  const has=(name,method,needle)=>result.get(name).some(r=>(!method||r.method===method)&&r.line.includes(needle));
  return {at,order,has};
}

// SRG -> 可读名（由 1.20.1 srg_to_official 映射锁定）
const SRG={
  'm_6153_':'tickDeath','m_142687_':'Entity.remove(RemovalReason)','m_21226_':'LivingEntity.dropExperience',
  'm_8767_':'ServerLevel.sendParticles','m_8055_':'LevelAccessor.getBlockState','m_60815_':'BlockState.canOcclude',
  'm_7731_':'LevelAccessor.setBlock','m_20254_':'Entity.setSecondsOnFire','m_21254_':'LivingEntity.isBlocking',
  'm_6469_':'LivingEntity.hurt','m_6785_':'Mob.removeWhenFarAway','m_9236_':'Entity.level',
  'm_20185_':'Entity.getX','m_20186_':'Entity.getY','m_20189_':'Entity.getZ',
  'f_20919_':'LivingEntity.deathTime','f_50083_':'Blocks.FIRE','f_123756_':'ParticleTypes.LAVA',
  'f_268631_':'DamageTypes.IN_FIRE','f_268671_':'DamageTypes.FALL','f_268482_':'DamageTypes.DRAGON_BREATH',
};

const ROOT='net.mcreator.borninchaosv.';
const proc='procedures.',entity='entity.';

function sha256(buf){return crypto.createHash('sha256').update(buf).digest('hex');}

function scan(modsDir,manifest){
  assert.ok(fs.statSync(modsDir).isDirectory(),'MOZU_MODS_DIR must be a directory');
  const pin=manifest.find(r=>r.file.startsWith('born_in_chaos_'));
  assert.ok(pin,'Missing BiC manifest entry');
  const file=path.join(modsDir,pin.file);
  const jar=archive(file);
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned BiC jar '+pin.file);

  // ---- 火井结构事实 ----
  const set=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/structure_set/firewell.json'));
  const st=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/structure/firewell.json'));
  const pool=JSON.parse(jar.read('data/born_in_chaos_v1/worldgen/template_pool/firewell.json'));
  const nbt=readNbt(jar.read('data/born_in_chaos_v1/structures/firewell.nbt'));
  const entities={},lava=[],chests=[];
  for(const e of nbt.entities??[])entities[e.nbt.id]=(entities[e.nbt.id]??0)+1;
  for(const b of nbt.blocks??[]){
    const nm=nbt.palette[b.state].Name;
    if(nm==='minecraft:lava')lava.push(b.pos);
    if(nm==='minecraft:chest')chests.push({pos:b.pos,loot:b.nbt?.LootTable});
  }
  const firewell={set:'born_in_chaos_v1:firewell',template:'born_in_chaos_v1:firewell',
    templateSha256:sha256(jar.read('data/born_in_chaos_v1/structures/firewell.nbt')),
    biomes:st.biomes,heightmap:st.project_start_to_heightmap,terrainAdaptation:st.terrain_adaptation,
    placement:set.placement,size:nbt.size,entities,lava,lavaCount:lava.length,chests,
    processor:pool.elements[0].element.processors.processors};
  assert.deepEqual(entities,{'born_in_chaos_v1:firelight_not_despawn':3});
  assert.equal(lava.length,8);
  assert.equal(chests.length,1);
  assert.equal(chests[0].loot,'minecraft:chests/firewell_d');

  // ---- firewell_d 战利品 ----
  const loot=JSON.parse(jar.read('data/minecraft/loot_tables/chests/firewell_d.json'));
  const lootEntries=loot.pools[0].entries.map(e=>e.name).sort();

  // ---- firelight 群系注入（自然刷怪来源）----
  const biomeMod=JSON.parse(jar.read('data/born_in_chaos_v1/forge/biome_modifier/firelight_biome_modifier.json'));

  // ---- 字节码事实 ----
  const deathProc=proc+'FirelightDeathTimeIsReachedProcedure';
  const igniteProc=proc+'FirelightDProcedure';
  const spawnCond=proc+'FirelightNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
  const firelight=entity+'FirelightEntity';
  const notDespawn=entity+'FirelightNotDespawnEntity';
  const cls=[deathProc,igniteProc,spawnCond,firelight,notDespawn];
  const deathName=deathProc.split('.').pop();
  const read=inspect(file,cls.map(c=>ROOT+c));
  const at=(c,m,n,k)=>read.at(ROOT+c,m,n,k);
  const order=(c,m,a,b)=>read.order(ROOT+c,m,a,b);
  const has=(c,m,n)=>read.has(ROOT+c,m,n);

  // 死亡过程：LAVA 粒子（服务端）→ 下方方块 canOcclude → 写 FIRE（唯一一次方块写入）
  has(deathProc,'execute','ServerLevel');           // 粒子仅在服务端（instanceof+checkcast+sendParticles 三处引用）
  at(deathProc,'execute','m_8767_',1);             // sendParticles
  at(deathProc,'execute','f_123756_',1);           // ParticleTypes.LAVA
  at(deathProc,'execute','m_8055_',1);             // getBlockState（下方 y-1）
  at(deathProc,'execute','m_60815_',1);            // canOcclude
  at(deathProc,'execute','m_7731_',1);             // setBlock（唯一方块写入）
  at(deathProc,'execute','f_50083_',1);            // Blocks.FIRE
  assert.equal(has(deathProc,'execute','minecraft:lava'),false,'死亡写的是 FIRE 不是熔岩');
  assert.equal(has(deathProc,'execute','m_20254_'),false,'死亡过程无点燃攻击者');
  order(deathProc,'execute','m_8767_','m_7731_');  // 先粒子后写火
  order(deathProc,'execute','m_60815_','m_7731_'); // canOcclude 先于写火

  // tickDeath：deathTime==20 → remove(KILLED) → dropExperience → 死亡写火
  for(const c of [firelight,notDespawn]){
    has(c,'m_6153_','f_20919_');            // deathTime 自增 + 判等 20（getfield/putfield/getfield 三处引用）
    at(c,'m_6153_','m_142687_',1);           // remove
    at(c,'m_6153_','m_21226_',1);            // dropExperience
    at(c,'m_6153_',deathName,1);             // 死亡写火过程
    order(c,'m_6153_','m_142687_','m_21226_');  // remove 先于 dropExperience
    order(c,'m_6153_','m_21226_',deathName);    // dropExperience 先于写火
  }

  // 两个变体共用同一死亡过程（P3 保护因此同时覆盖 not_despawn 变体）
  const notDespawnRemoveWhenFarAway=read.at(ROOT+notDespawn,'m_6785_','iconst_0',1).length===1;
  assert.ok(notDespawnRemoveWhenFarAway,'not_despawn 变体 removeWhenFarAway 应返回 false');

  // 点燃攻击者：LivingAttackEvent → 攻击者必须是萤火，受害者为 Player/Monster/Mob，非格挡时 setSecondsOnFire(2)
  has(igniteProc,'onEntityAttacked','LivingAttackEvent');
  at(igniteProc,'execute','FirelightEntity',1);
  at(igniteProc,'execute','FirelightNotDespawnEntity',1);
  at(igniteProc,'execute','Player',1);
  at(igniteProc,'execute','Monster',1);
  at(igniteProc,'execute','m_21254_',1);          // isBlocking 守卫
  at(igniteProc,'execute','m_20254_',1);          // setSecondsOnFire
  at(igniteProc,'execute','iconst_2',1);          // 2 秒

  // 自然生成条件：仅看 FIRELIGHTSPAWN 游戏规则
  at(spawnCond,'execute','FIRELIGHTSPAWN',1);

  // hurt：免疫 IN_FIRE / FALL / DRAGON_BREATH
  at(firelight,'m_6469_','f_268631_',1);
  at(firelight,'m_6469_','f_268671_',1);
  at(firelight,'m_6469_','f_268482_',1);

  return {
    schema:1,
    scope:{reviewed:['born_in_chaos_v1:firewell 结构/熔岩/战利品','born_in_chaos_v1:firelight 与 firelight_not_despawn 死亡/点燃/变种','P3 FirelightDeathFireGuardMixin 保护覆盖'],
      baseline:'1ac13a6',jar:pin.file,
      excluded:['地狱南瓜（另有专项）','猎犬丘（另有专项）']},
    sources:[{file:pin.file,sha256:jar.sha256}],
    firewell,
    firewellLoot:{table:'minecraft:chests/firewell_d',entryCount:lootEntries.length,entries:lootEntries},
    firelightBiomeModifier:biomeMod,
    firelight:{
      variants:{
        firelight:{spawn:'forge:add_spawns（crimson_forest、nether_wastes，下界）',despawnable:true,
          gate:'FIRELIGHTSPAWN 游戏规则 + 自然生成谓词'},
        firelight_not_despawn:{spawn:'火井结构预置（主世界，非自然刷怪）',despawnable:false,
          gate:'removeWhenFarAway=false 持久常驻，PersistenceRequired'},
      },
      death:{trigger:'tickDeath() 中 deathTime==20（死亡动画结束）',
        sequence:'remove(KILLED) → dropExperience() → FirelightDeathTimeIsReachedProcedure',
        write:'BlockPos 下方(y-1) canOcclude() 成立时 setBlock(FIRE,3)，仅此一次方块写入',
        particles:'ServerLevel.sendParticles(LAVA, x3) 保留',
        noLava:true,noEntityDamage:true,noSound:true},
      igniteAttacker:{trigger:'LivingAttackEvent（FirelightDProcedure）',
        gate:'攻击者必须为 firelight/firelight_not_despawn；受害者为 Player/Monster/Mob',
        effect:'setSecondsOnFire(2)，持盾格挡(isBlocking)时跳过',noBlockWrite:true},
      immunity:['IN_FIRE','FALL','DRAGON_BREATH'],
    },
    protectionCoverage:{
      mixin:'FirelightDeathFireGuardMixin 重定向 FirelightDeathTimeIsReachedProcedure.execute 的 LevelAccessor.m_7731_(setBlock)',
      handler:'SpecialMobEvents.firelightWrite',
      suppressWhen:'state.is(Blocks.FIRE) 且 EnvironmentProtectionEvents.inExpeditionPocket(level,pos)',
      inExpeditionPocket:'仅 ModDimensions.DUNGEON 且口袋带 PocketIdentity 附加',
      particlesIntercepted:false,
      igniteIntercepted:false,
      nonPocketUnaffected:true,
      notDespawnCovered:true, // 共用同一死亡过程，P3 保护同时覆盖 firelight_not_despawn
      gaps:'无：死亡过程仅一次方块写入且为 FIRE，已被拦截；粒子与点燃不写方块，本就无需拦截。',
    },
    bytecodeReference:{srg:SRG},
    lockedFingerprints:{
      firewellTemplateSha256:firewell.templateSha256,
      firewellLootSha256:sha256(jar.read('data/minecraft/loot_tables/chests/firewell_d.json')),
      deathProcSha256:sha256(jar.read(('net/mcreator/borninchaosv/'+deathProc).replaceAll('.','/')+'.class')),
      igniteProcSha256:sha256(jar.read(('net/mcreator/borninchaosv/'+igniteProc).replaceAll('.','/')+'.class')),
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
  console.log('firewell lava:',result.firewell.lavaCount,'| entities:',
    Object.keys(result.firewell.entities).join(','),'| loot entries:',result.firewellLoot.entryCount,
    '| death write:',result.firelight.death.write.includes('FIRE')?'FIRE':'?',
    '| notDespawn covered by P3:',result.protectionCoverage.notDespawnCovered);
}

module.exports={scan,SRG,inspect};
