// 领主南瓜头 Lord Pumpkinhead 首领链离线兼容审查：只读核对锁定原件。
// 追踪：转化药剂 useOn → 两种地狱南瓜 → 消耗/移除/召唤 → 领主三阶段 → 伴生仆从
// → 头死亡进度与默认掉落 → 地形/天气/跨口袋移动/存档恢复风险。
// 复用 ../pumpkin-review 的 inspect、checkResident、checkTransition、ordered 与 checkPin。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/pumpkin-lord-review/audit-pumpkin-lord.cjs            # 与已提交证据比对
//   ... 同上 ... --write                                                   # 重建证据
// Forge SRG 原件默认取项目 gradle-cache（相对路径），可设 MOZU_FORGE_SRG_JAR 覆盖。
// 缺原件或指令对不上时报错退出，不得视为通过。不写游戏文件、不执行模组代码。
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive } = require('../audit-lib.cjs');
const { inspect, forgeDefault, checkPin } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { ordered, checkResident, checkTransition } = require('../pumpkin-review/verify-pumpkin-paths.cjs');

const REPORT = path.join(__dirname, 'pumpkin-lord-review.json');
const NS = 'born_in_chaos_v1';
const root = 'net.mcreator.borninchaosv.';
const en = n => root + 'entity.' + n + 'Entity';
const proc = n => root + 'procedures.' + n + 'Procedure';

const id = name => NS + ':' + name;
const spawn = 'EntityType.m_262496_:';
const write = 'LevelAccessor.m_7731_:';
const hp = 'LivingEntity.m_21223_:';
const move = 'Entity.m_6021_:';
const matches = (s, test) => typeof test === 'string' ? s.includes(test) : test.test(s);

// ordered 适合跨调用追踪。条件跳转、栈顶参数、丢弃返回值必须逐条相邻匹配。
function adjacent(lines, ...tests) {
  const at = lines.findIndex((_, i) => tests.every((t, k) =>
    i + k < lines.length && matches(lines[i + k], t)));
  assert.ok(at >= 0, 'Missing adjacent instructions: ' + tests.join(' → '));
  return at;
}
function occurrences(lines, test, n) {
  assert.equal(lines.filter(l => matches(l, test)).length, n, 'Unexpected count for ' + test);
}
const jump = (op, pc) => new RegExp('\\b' + op + '\\s+' + pc + '$');
const at = pc => new RegExp('^\\s*' + pc + ':');
const field = name => '.' + name + ':';

function checkElixir(lines) {
  const conversions = [
    ['f_50450_', 'FEL_SOIL', 'minecraft:magma_block', id('fel_soil')],
    ['f_152600_', 'f_50722_', 'minecraft:raw_gold_block', 'minecraft:ancient_debris'],
    ['f_50080_', 'f_50723_', 'minecraft:obsidian', 'minecraft:crying_obsidian'],
    ['f_152490_', 'f_50090_', 'minecraft:amethyst_block', 'minecraft:diamond_block'],
    ['f_50374_', 'f_50719_', 'minecraft:slime_block', 'minecraft:honey_block'],
    ['f_50075_', 'DARK_METAL_BLOCK', 'minecraft:iron_block', id('dark_metal_block')],
  ];
  const shrink = 'ItemStack.m_41774_:';
  const blocks = lines.flatMap(l => l.match(/(?:ModBlocks|Blocks)\.(\w+):/)?.slice(1) || []);
  assert.deepEqual(blocks, ['INFERNAL_EVIL_PUMPKIN','INFERNAL_EVIL_PUMPKIN_S','f_50016_',
    ...conversions.flatMap(([from, to]) => [from, to])]);
  occurrences(lines, shrink, 7);
  occurrences(lines, write, 7);
  occurrences(lines, spawn, 1);
  ordered(lines, '.INFERNAL_EVIL_PUMPKIN:', jump('if_acmpeq',50), '.INFERNAL_EVIL_PUMPKIN_S:',
    jump('if_acmpne',457), at(50), shrink, 'Blocks.f_50016_:', write, 'class net/minecraft/server/level/ServerLevel',
    '.LORD_PUMPKINHEAD:', 'MobSpawnType.MOB_SUMMONED:', spawn, jump('ifnull',148), 'Entity.m_146922_:',
    at(148), 'String born_in_chaos_v1:zombie_clown_attack', 'String entity.wither.spawn',
    '.INTOXICATIND_BOMB_PART:', at(457),
    ...conversions.flatMap(([from,to]) => [field(from), 'if_acmpne', shrink, field(to), write]));
  for (const [i,line] of lines.entries()) {
    if (line.includes(shrink)) assert.match(lines[i-1], /iconst_1$/);
    if (line.includes(write)) assert.match(lines[i+1], /:\s+pop$/);
  }
  adjacent(lines,'Blocks.f_50016_:','Block.m_49966_:','iconst_3',write,/:\s+pop$/);
  occurrences(lines, /m_6106_|m_6907_|Difficulty|GameRules|Math\.random:/, 0);
  return { pumpkinInputs:['infernal_evil_pumpkin','infernal_evil_pumpkin_s'].map(id),
    shrinkAndWriteSites:7, otherConversions:conversions.map(c => c.slice(2)),
    nativeOrder:['shrink(1)','setBlock(AIR,3) → pop','server spawn attempt LORD_PUMPKINHEAD','if non-null set rotation'] };
}

// 顺序为触发下限、同一失败出口、抗性/标记持续时间、首次随机分流、静态召唤分支。
const waves = [
  { lower:40, skip:2422, resistance:100, marker:140, split:0.45, alternate:1361, end:1675,
    choices:[[0.30,558],[0.15,661],[0.35,781],[0.35,1266]], loops:[[674,778],[1159,1263]], exits:[873,1675] },
  { lower:20, skip:2011, resistance:80, marker:120, split:0.30, alternate:950, end:1264,
    choices:[[0.30,624],[0.13,731],[0.30,853]], loops:[[744,850]], exits:[1264] },
  { lower:30, skip:1288, resistance:30, marker:40, split:0.35, alternate:541, end:541,
    choices:[], loops:[], exits:[] },
];

function checkWave(lines, index) {
  const w = waves[index];
  const head = index === 2;
  const noHorse = index === 1;
  const cmp = 'float ' + w.lower + '.0f';
  const exit = jump(head ? 'iflt' : 'ifle', w.skip);
  const upper = ['float 10.0f','fsub','fcmpg',jump('ifge',w.skip)];
  const blocked = ['LivingEntity.m_21023_:',jump('ifne',w.skip)];
  const chance = ['Math.random:', 'double ' + w.split + 'd', 'dcmpg', jump('ifge',w.alternate)];
  adjacent(lines,cmp,'fcmpl',exit);
  if (noHorse) adjacent(lines,...upper);
  adjacent(lines,...blocked);
  adjacent(lines,...chance);
  adjacent(lines,at(w.skip),'Entity.m_20159_:');
  const effect = (name,ticks) => [name, new RegExp('push\\s+' + ticks + '$'), 'LivingEntity.m_7292_:'];
  ordered(lines,hp,cmp,exit,...(noHorse ? [hp,'LivingEntity.m_21233_:',...upper] : []),
    '.BLOCK_BREAK:',...blocked,...effect('MobEffects.f_19606_:',w.resistance),...effect('.BLOCK_BREAK:',w.marker),
    ...(head ? effect('MobEffects.f_19619_:',400) : []),...chance);
  const first = ['MRS_PUMPKIN','PUMPKIN_BRUISER','PUMPKIN_DUNCE','SENOR_PUMPKIN'];
  const sites = head ? [] : noHorse ? first : first.concat(first.slice(-2));
  const roster = [...sites,'PUMPKIN_BOMB'];
  assert.deepEqual(lines.flatMap(l => l.match(/ModEntities\.(\w+):/)?.slice(1) || []), roster);
  occurrences(lines,spawn,roster.length);
  const body = lines.filter(l => parseInt(l) < w.skip);
  const checks = [];
  let choice = 0;
  for (const [group,end] of w.exits.entries()) {
    const enter = noHorse ? 297 : group === 0 ? 237 : 930;
    checks.push('BlockState.m_60815_:', jump('ifeq',enter), 'Blocks.f_50125_:', jump('if_acmpne',end), at(enter));
    for (const mob of group === 0 ? first : first.slice(-2)) {
      if (mob !== 'SENOR_PUMPKIN') {
        const [p,next] = w.choices[choice++];
        checks.push('Math.random:','double '+p+'d','dcmpg',jump('ifge',next));
      }
      if (mob === 'PUMPKIN_DUNCE') {
        const [start,stop] = w.loops[group];
        adjacent(body,at(start),'iconst_2',jump('if_icmpge',stop));
        checks.push('iconst_0',at(start),jump('if_icmpge',stop),field(mob),spawn,
          /iinc\s+\d+, 1$/,jump('goto',start));
        adjacent(body,jump('goto',start),at(stop));
      } else checks.push(field(mob),spawn);
      if (mob !== 'SENOR_PUMPKIN' || group || noHorse) checks.push(jump('goto',end));
    }
  }
  ordered(body,...chance,...checks,...(head ? [] : [at(w.alternate)]),'.PUMPKIN_BOMB:',spawn,at(w.end));
  return { preHitLower:w.lower, inclusive:head, upperExclusive:noHorse ? 'maxHealth - 10' : null,
    requiresBlockBreakAbsent:true, resistanceTicks:w.resistance, blockBreakTicks:w.marker,
    glowTicks:head ? 400 : 0, randomBelow:w.split, below:head ? 'bomb' : 'position checks',
    otherwise:head ? 'none' : 'bomb', spawnSites:roster, directAttemptCeiling:Math.max(1,2*w.loops.length) };
}


// 直接取 teleportTo 前的坐标运算。附近搜船的半径不能作为位移。
function checkMoves(lines, offsets) {
  const calls = lines.flatMap((l,i) => l.includes(move) ? [i] : []);
  assert.equal(calls.length,offsets.length);
  for (const [i,vector] of offsets.entries()) {
    const args = vector.flatMap((v,axis) => {
      const load = ['dload_1','dload_3',/dload\s+5$/][axis];
      if (!v) return [load];
      const value = v === 1 ? 'dconst_1' : 'double ' + Math.abs(v).toFixed(1) + 'd';
      return [load,value,v<0 ? 'dsub' : 'dadd'];
    });
    adjacent(lines.slice(calls[i]-args.length,calls[i]+1),...args,move);
  }
  return offsets;
}

function checkAttributes(lines, expected) {
  const keys = ['maxHealth','armor','attackDamage','followRange'];
  return Object.fromEntries([22276,22284,22281,22277].map((f,i) => {
    const key = 'Attributes.f_'+f+'_:';
    occurrences(lines,key,1);
    adjacent(lines,key,'double '+expected[i]+'.0d');
    return [keys[i],expected[i]];
  }));
}

function checkTick(lines, index) {
  const soil = index === 4 ? 'FEL_SOIL_DESTRUCTIBLE' : 'FEL_SOIL';
  const head = index === 2;
  ordered(lines,'Blocks.f_49990_:','Blocks.f_49991_:','Blocks.f_50576_:','Blocks.f_50037_:','Blocks.f_50038_:',
    field(soil),write,'Entity.m_5830_:','Entity.m_20077_:');
  occurrences(lines,write,1);
  if (!head) ordered(lines,'Entity.m_20077_:','Math.random:','double 0.5d','ifge',move,
    'Math.random:','double 0.5d','ifge',move);
  return { write:soil, escapeOffsets:checkMoves(lines,head ? [[1,2,0]] : [[3,3,0],[0,3,3]]) };
}

function checkStage(lines, threshold, target, first, second) {
  checkTransition(lines,threshold,first,second);
  adjacent(lines,'float '+threshold+'.0f','fcmpg',jump('ifge',target));
  ordered(lines,field(first),spawn,field(second),spawn,at(target),'Entity.m_5830_:');
  occurrences(lines,spawn,2);
  return { below:threshold, discardThenAttempt:[first,second] };
}

function checkSecondary(api) {
  const tick = 'm_6075_', death = 'm_6153_';
  const linked = (entity,hook,procedure) => {
    api.in(en(entity),hook,procedure+'Procedure.execute:',1);
    return api.code(proc(procedure),'execute');
  };
  const bomb = linked('PumpkinBomb',tick,'PumpkinBombPriObnovlieniiTikaSushchnosti');
  ordered(bomb,'Entity.m_146870_:','Level$ExplosionInteraction.NONE:', '.INFERNAL_FLAME:',
    'BlockState.m_60815_:','Blocks.f_50752_:','if_acmpeq','.FEL_SOIL:',write);
  const bruiser = linked('PumpkinBruiser',death,'PumpkinBruiserDeathTimeIsReached');
  ordered(bruiser,'Math.random:','double 0.36d','dcmpg',jump('ifge',246),'.PUMPKIN_DUNCE:',spawn);
  occurrences(bruiser,spawn,1);
  ordered(linked('PumpkinDunce',death,'PumpkinDunceDeathTimeIsReached'),
    'DamageTypes.f_268565_:', '.INFERNAL_FLAME:');
  ordered(linked('MrsPumpkin',tick,'MrsPumpkinPriObnovlieniiTikaSushchnosti'),
    'double 10.0d','AABB.m_82400_:','LevelAccessor.m_6443_:','LordPumpkinheadEntity',
    'SirPumpkinheadEntity','LordsFelsteedEntity','MobEffects.f_19605_:');
  api.in(root+'block.FelSoilBlock','m_141947_','FelSoilKoghdaSushchnostKhoditPoBlokuProcedure.execute:',1);
  ordered(api.code(proc('FelSoilKoghdaSushchnostKhoditPoBloku'),'execute'),'DamageTypes.f_268434_:');
  const attack = proc('LordPumpkinheadatack');
  ordered(api.code(attack,'onEntityAttacked'),'DamageSource.m_7639_:','execute:');
  const boundary = [hp,'LivingEntity.m_21233_:','fconst_2','fdiv','float 50.0f','fsub'];
  ordered(api.code(attack,'execute'),'LordPumpkinheadEntity',...boundary,'fcmpl',jump('ifle',313),
    '.SOUL_STRATIFICATION:',...boundary,'fcmpg',jump('ifgt',679),'.LIVING_BOMB:');
  const effect = 'LivingBombKazhdyiTikVoVriemiaEffiekta';
  api.in(root+'potion.LivingBombMobEffect','m_6742_',effect+'Procedure.execute:',1);
  const living = api.code(proc(effect),'execute');
  const explosion = ['aconst_null','Level$ExplosionInteraction.MOB:','Level.m_254849_:'];
  ordered(living,'.LIVING_BOMB:','MobEffectInstance.m_19557_:',/bipush\s+10$/,jump('if_icmpne',913),
    ...Array(3).fill([...explosion,jump('goto',445)]).flat(),...explosion,at(445),at(913));
  occurrences(living,'Level$ExplosionInteraction.MOB:',4);
  for (const name of ['LordPumpkinheadWithoutaHorse','LordPumpkinheadHead'])
    api.in(en(name),'m_6504_','PumpkinPistol2ProjectileEntity.shoot:',1);
  for (const [hook,hit] of [['m_5790_','PumpkinLordPistolHit'],['m_8060_','PumpkinLordPistolBlockHit']]) {
    const impact = linked('PumpkinPistol2Projectile',hook,hit);
    ordered(impact,'DamageTypes.f_268565_:', '.INFERNAL_FLAME:');
    occurrences(impact,/ExplosionInteraction|LevelAccessor\.m_7731_:/,0);
  }
  return { bruiserDeath:{below:0.36,attempt:'PUMPKIN_DUNCE'}, dunceDeath:['EXPLOSION damage type','INFERNAL_FLAME'],
    bomb:['NONE explosion interaction','INFERNAL_FLAME','conditional FEL_SOIL write'],
    rangedImpacts:['EXPLOSION damage type','INFERNAL_FLAME'],
    livingBomb:{durationCheck:10, alternativeNullSourceMobExplosionSites:4}, mrsPumpkin:'area regeneration' };
}

function checkLoot(table) {
  assert.equal(table.type,'minecraft:entity');
  assert.deepEqual(table.pools.map(p=>[p.rolls,p.entries.length]),[[1,1],[1,1],[1,1],[1,2],[1,1],[1,1],[1,1]]);
  const entries = table.pools.flatMap(p=>p.entries);
  assert.deepEqual(entries.map(e=>e.name), ['soulbane','pumpkinhandgun','magical_holiday_candy',
    'lord_pumpkinheads_lamp','lord_pumpkinheads_hat_helmet','pumpkin_bullet','bagof_candy','smoldering_infernal_ember'].map(id));
  assert.deepEqual(entries.map(e=>e.weight),[100,100,100,100,19,100,100,1]);
  assert.deepEqual(entries.map(e=>e.functions.map(f=>[f.function,f.count.min,f.count.max,f.limit ?? null])),
    [[1,1],[1,1],[25,50],[0,1],[1,1],[20,30],[3,3],[15,30]].map(([min,max],i) => {
      const functions = [['set_count',min,max,null]];
      if (i === 2) functions.push(['minecraft:looting_enchant',1,3,64]);
      if (i === 4) functions.push(['minecraft:looting_enchant',0,1,1]);
      return functions;
    }));
  return table.pools;
}

function checkForge(file) {
  const names = ['world.entity.EntityType','world.entity.monster.Monster','world.entity.Mob','world.entity.LivingEntity',
    'world.damagesource.DamageSource','world.entity.projectile.AbstractArrow','world.damagesource.DamageSources',
    'world.level.storage.DerivedLevelData','server.MinecraftServer'].map(s=>'net.minecraft.'+s);
  const upstream = inspect(file,names);
  const body = (name,m) => upstream.code(names.find(n=>n.endsWith('.'+name)),m);
  ordered(body('EntityType','m_262496_'),'m_262455_:');
  ordered(body('EntityType','m_262455_'),'ServerLevel.m_47205_:');
  upstream.definesNone(names[1],/^(m_7582_|m_5743_|m_6667_)$/);
  ordered(body('LivingEntity','m_6667_'),'ForgeHooks.onLivingDeath:','return','m_6668_:');
  ordered(body('LivingEntity','m_6668_'),'m_7625_:');
  ordered(body('LivingEntity','m_7625_'),'m_5743_:', 'LootDataManager.m_278676_:', 'LootTable.m_287276_:');
  ordered(body('Mob','m_5743_'),'m_7582_:');
  ordered(body('Mob','m_7582_'),'LivingEntity.m_5743_:');
  ordered(body('LivingEntity','m_5743_'),'EntityType.m_20677_:');
  ordered(body('EntityType','m_20677_'),'DefaultedRegistry.m_7981_:', 'String entities/', 'ResourceLocation.m_246208_:');
  ordered(body('DamageSource','m_7639_'),'f_268569_:');
  ordered(body('DamageSource','m_7640_'),'f_268595_:');
  ordered(body('AbstractArrow','m_5790_'),'m_19749_:', 'ifnonnull','m_269418_:',/aload\s+5/,'m_269418_:');
  ordered(body('DamageSources','m_269418_'),'aload_1','aload_2','m_268998_:');
  ordered(body('MinecraftServer','m_129815_'),'DerivedLevelData."<init>":');
  assert.deepEqual(body('DerivedLevelData','m_5565_').map(l=>l.trim()),['0: return']);
}

function scan(bicFile, forgeSrg, manifest) {
  const pin = manifest.find(p => p.file.startsWith('born_in_chaos_'));
  assert.ok(pin, 'manifest 缺少 born_in_chaos 锁定条目');
  const jar = archive(bicFile);
  checkPin('BiC', jar.sha256, pin.sha256);
  const srg = archive(forgeSrg);
  checkPin('Forge SRG', srg.sha256, '957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  const J = f => JSON.parse(jar.read(f));

  const sources = [
    { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
    { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srg.sha256, role: '默认掉落路径（EntityType.getDefaultLootTable）' },
  ];

  // ---- 触发：转化药剂 ----
  const ELIXIR = root + 'item.TransmutingElixirItem';
  const ELIXIR_PROC = proc('TransmutingElixirPriShchielchkiePKMPoBloku');
  // 战斗链的五个实体。额外核对可骑乘坐骑的注册名，避免混用。
  const lordEntities = ['LordPumpkinhead', 'LordPumpkinheadWithoutaHorse', 'LordPumpkinheadHead',
    'LordTheHeadless', 'LordsFelsteed'];
  const minions = ['MrsPumpkin', 'PumpkinBomb', 'PumpkinBruiser', 'PumpkinDunce', 'SenorPumpkin'];
  const procs = ['LordPumpkinheadPriObnovlieniiTikaSushchnosti', 'LordPumpkinheadTic',
    'LordPumpkinheadHeadPriObnovlieniiTikaSushchnosti', 'LordPumpkinheadPriRanieniiSushchnosti',
    'LordPumpkinheadhit', 'LordPumpkinheadHeadhit', 'LordTheHeadlessPriRanieniiSushchnosti',
    'LordsFelsteedPriRanieniiSushchnosti', 'LordPumpkinheadWithoutaHorsePriNachalnomPrizyvieSushchnosti',
    'LordPumpkinheadDed', 'HeadlesP', 'FelsteedPar'];
  const reg = root + 'init.BornInChaosV1ModEntities';
  const related = ['PumpkinBombPriObnovlieniiTikaSushchnosti','PumpkinBruiserDeathTimeIsReached',
    'PumpkinDunceDeathTimeIsReached','MrsPumpkinPriObnovlieniiTikaSushchnosti','FelSoilKoghdaSushchnostKhoditPoBloku',
    'LordPumpkinheadatack','LivingBombKazhdyiTikVoVriemiaEffiekta','PumpkinLordPistolHit','PumpkinLordPistolBlockHit'];
  const items = root+'init.BornInChaosV1ModItems', blocks = root+'init.BornInChaosV1ModBlocks';
  const api = inspect(bicFile,[reg,items,blocks,ELIXIR,ELIXIR_PROC,...lordEntities.map(en),...minions.map(en),
    root+'block.FelSoilBlock',en('PumpkinPistol2Projectile'),
    ...procs.map(proc),...related.map(proc),root+'potion.LivingBombMobEffect']);
  ordered(api.code(items,'<clinit>'),/String transmuting_elixir$/,'Field TRANSMUTING_ELIXIR:');
  for (const key of ['infernal_evil_pumpkin','infernal_evil_pumpkin_s','dark_metal_block','fel_soil','fel_soil_destructible'])
    ordered(api.code(blocks,'<clinit>'),new RegExp('String '+key+'$'),'Field '+key.toUpperCase()+':');
  ordered(api.code(ELIXIR,'m_6225_'),'UseOnContext.m_43722_:','TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute:',
    'InteractionResult.SUCCESS:', 'areturn');
  assert.ok(!api.sig(ELIXIR_PROC,'execute').includes('Player'));
  const trigger = checkElixir(api.code(ELIXIR_PROC,'execute'));
  const exec = i => api.code(proc(procs[i]),'execute');
  const lordIds = ['lord_pumpkinhead','lord_pumpkinhead_withouta_horse','lord_pumpkinhead_head','lord_the_headless','lords_felsteed'];
  const minionIds = ['mrs_pumpkin','pumpkin_bomb','pumpkin_bruiser','pumpkin_dunce','senor_pumpkin'];
  const registry = api.code(reg,'<clinit>');
  for (const key of [...lordIds,...minionIds,'riding_lords_felsteed']) {
    ordered(registry,new RegExp('String '+key+'$'),'Field '+key.toUpperCase()+':');
  }

  const attributes = [[666,20,12,26],[400,13,6,26],[200,9,6,36],[300,20,13,36],[260,16,9,26]];
  const bossChain = {};
  for (const [i,name] of lordEntities.entries()) {
    const cls = en(name), tick = [0,1,2,10,11][i], hurt = 3+i;
    api.in(cls,'m_6075_',procs[tick]+'Procedure.execute:',1);
    ordered(api.code(cls,'m_6469_'),procs[hurt]+'Procedure.execute:', 'Monster.m_6469_:');
    if (i !== 2) api.definesNone(cls,/^m_6667_$/);
    const lines = exec(hurt);
    ordered(lines,'Entity.m_20159_:','Entity.m_8127_:', '/Boat','/ChestBoat','Entity.m_146870_:', '.CURSEOFTHE_BOAT:');
    const r = i === 2 ? 13 : 10;
    bossChain[lordIds[i]] = {
      registry:id(lordIds[i]), cls, persistence:checkResident(api,cls,true),
      attributes:checkAttributes(api.code(cls,'createAttributes'),attributes[i]),
      tick:procs[tick], terrainAndEscape:checkTick(exec(tick),i), hurt:procs[hurt],
      summons:i < 3 ? checkWave(lines,i) : null,
      hurtOffsets:checkMoves(lines,i < 3 ? [[r,1,0.5],[-r,1,0.5],[0.5,1,r],[0.5,1,-r]] : [])
    };
    if (i >= 3) occurrences(lines,spawn,0);
  }
  bossChain.lord_pumpkinhead.transition = checkStage(exec(0),30,869,'LORDS_FELSTEED','LORD_PUMPKINHEAD_WITHOUTA_HORSE');
  bossChain.lord_pumpkinhead_withouta_horse.transition = checkStage(exec(1),20,563,'LORD_THE_HEADLESS','LORD_PUMPKINHEAD_HEAD');
  occurrences(exec(0),'EntityType.f_20465_:',3);
  occurrences(exec(0),'ServerLevel.m_7967_:',3);
  occurrences(exec(0),'m_20874_:',0); // LightningBolt.setVisualOnly(boolean)
  ordered(exec(0),'.LORD_PUMPKINHEAD_WITHOUTA_HORSE:',spawn,
    ...Array(3).fill(['EntityType.f_20465_:','ServerLevel.m_7967_:']).flat(),'iconst_1','LevelData.m_5565_:',at(869));
  ordered(exec(1),'String item.totem.use','.LORD_THE_HEADLESS:');
  api.in(en(lordEntities[1]),'m_6518_',procs[8]+'Procedure.execute:',1);
  ordered(exec(8),'MobEffects.f_19620_:',/bipush\s+20$/,'LivingEntity.m_7292_:');
  const roster = minions.map((name,i)=>({registry:id(minionIds[i]),cls:en(name),...checkResident(api,en(name),false)}));
  const secondary = checkSecondary(api);

  const death = api.code(en(lordEntities[2]),'m_6667_');
  ordered(death,'Monster.m_6667_:','DamageSource.m_7639_:', 'LordPumpkinheadDedProcedure.execute:');
  occurrences(death,/:\s+(if\w*|goto\w*)\b/,0);
  const ded = exec(9);
  adjacent(ded,jump('ifnonnull',6),/:\s+return$/,at(6));
  ordered(ded,'String entity.wither.death','iconst_0','LevelData.m_5565_:', '/ServerPlayer',
    'String born_in_chaos_v1:pumpkin_lord', 'm_8193_:',jump('ifne',312),'m_135988_:');
  occurrences(ded,'m_6907_',0);
  checkForge(forgeSrg);
  const lootFile = key => 'data/'+NS+'/loot_tables/entities/'+key+'.json';
  const withTables = [...lordIds,...minionIds].filter(key=>jar.names.includes(lootFile(key)));
  assert.deepEqual(withTables,['lord_pumpkinhead_head','pumpkin_bruiser','pumpkin_dunce','senor_pumpkin']);
  const pools = checkLoot(J(lootFile('lord_pumpkinhead_head')));
  // ---- 进度数据 ----
  const adv = J('data/' + NS + '/advancements/pumpkin_lord.json');
  assert.equal(adv.display.frame, 'challenge');
  assert.equal(adv.rewards.experience, 90);
  assert.equal(adv.parent, NS + ':transmutalogy');
  assert.deepEqual(adv.criteria, { pumpkin_lord_0: { trigger: 'minecraft:impossible' } });

  return {
    schema:2, date:'2026-12-16', sources, scope:'BiC 1.7.5 + Forge SRG, offline only',
    trigger:{ item:id('transmuting_elixir'),cls:ELIXIR_PROC,...trigger },
    bossChain, minions:{roster,secondary},
    lightning:{attempts:3, explicitVisualOnly:false},
    weather:{calls:['setRaining(true)','setRaining(false)'], derivedLevelDataSetter:'no-op'},
    advancement:{id:id('pumpkin_lord'),frame:adv.display.frame,xp:adv.rewards.experience,parent:adv.parent,
      source:'DamageSource.getEntity() → ServerPlayer', deathCancellationRechecked:false},
    loot:{bundledEntityTables:withTables.map(lootFile),headPools:pools,finalDropsVerified:false},
    risks:['触发与实际入列不同步','阶段替换和断线恢复','直写方块与闪电','跨口袋位移、船和范围效果',
      '仆从和二代召唤归属、数量限制','死亡取消与进度、奖励去重','难度和事件干预'],
    verdict:'只核对原件。隔离验收门仅管理首次触发，未验证后续阶段和最终掉落。'
  };
}

if (require.main === module) {
  const bicFile = process.env.MOZU_BIC_JAR;
  if (!bicFile) throw Error('Set MOZU_BIC_JAR to the pinned local born_in_chaos jar');
  const forgeSrg = process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg');
  for (const f of [bicFile, forgeSrg]) assert.ok(fs.statSync(f).isFile(), 'Missing artifact: ' + f);
  const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', '..', 'work', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));
  const result = scan(bicFile, forgeSrg, manifest);
  if (process.argv.length === 3 && process.argv[2] === '--write') {
    fs.writeFileSync(REPORT, JSON.stringify(result, null, 2) + '\n');
    console.log('written:', REPORT);
  } else if (process.argv.length === 2) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(REPORT, 'utf8')), 'evidence mismatch');
    console.log('evidence matches committed file');
  } else throw Error('Expected no options (check) or --write');
  console.log('pumpkin-lord review ok | sources:', result.sources.length,
    '| lord entities:', Object.keys(result.bossChain).length, '| risks:', result.risks.length);
}

module.exports = { scan, checkElixir, checkWave, checkMoves, checkAttributes, checkStage, checkTick, checkLoot };
