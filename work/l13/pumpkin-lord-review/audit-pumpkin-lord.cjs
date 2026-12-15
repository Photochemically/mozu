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
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');
const { inspect, forgeDefault, checkPin } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { ordered, checkResident, checkTransition } = require('../pumpkin-review/verify-pumpkin-paths.cjs');

const REPORT = path.join(__dirname, 'pumpkin-lord-review.json');
const NS = 'born_in_chaos_v1';
const root = 'net.mcreator.borninchaosv.';
const en = n => root + 'entity.' + n + 'Entity';
const proc = n => root + 'procedures.' + n + 'Procedure';
const modE = 'net.mcreator.borninchaosv.init.BornInChaosV1ModEntities.';

function scan(bicFile, forgeSrg, manifest) {
  const pin = manifest.find(p => p.file.startsWith('born_in_chaos_'));
  assert.ok(pin, 'manifest 缺少 born_in_chaos 锁定条目');
  const jar = archive(bicFile);
  checkPin('BiC', jar.sha256, pin.sha256);
  const srg = archive(forgeSrg);
  checkPin('Forge SRG', srg.sha256, '957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  const J = f => JSON.parse(jar.read(f));
  const digest = f => crypto.createHash('sha256').update(jar.read(f)).digest('hex');

  const sources = [
    { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
    { file: 'forge-1.20.1-47.4.10-srg.jar', sha256: srg.sha256, role: '默认掉落路径（EntityType.getDefaultLootTable）' },
  ];

  // ---- 触发：转化药剂 ----
  const ELIXIR = root + 'item.TransmutingElixirItem';
  const ELIXIR_PROC = proc('TransmutingElixirPriShchielchkiePKMPoBloku');
  const elixir = inspect(bicFile, [ELIXIR, ELIXIR_PROC]);
  elixir.defines(ELIXIR, 'm_6225_'); // useOn
  elixir.in(ELIXIR, 'm_6225_', 'TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute:', 1);
  elixir.in(ELIXIR, 'm_6225_', 'InteractionResult.SUCCESS:', 1);
  elixir.in(ELIXIR, 'm_6225_', 'UseOnContext.m_43722_:', 1); // getItemInHand 传入过程
  // 过程签名：无 Player 参数（LevelAccessor, d, d, d, ItemStack）
  assert.ok(!elixir.sig(ELIXIR_PROC, 'execute').includes('Player'), '药剂过程不接收玩家参数');
  const el = elixir.code(ELIXIR_PROC, 'execute');
  ordered(el, 'INFERNAL_EVIL_PUMPKIN:', 'if_acmpeq', 'INFERNAL_EVIL_PUMPKIN_S:', 'if_acmpne',
    'ItemStack.m_41774_:', 'Blocks.f_50016_:', 'LevelAccessor.m_7731_:', 'LORD_PUMPKINHEAD:', 'EntityType.m_262496_:');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'ItemStack.m_41774_:'), 7, '药剂有七处消耗分支');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'LevelAccessor.m_7731_:'), 7, '药剂有七处写方块分支');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'EntityType.m_262496_:'), 1, '只有南瓜分支生成实体');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'Entity.m_146922_:'), 1, '生成后仅设置朝向');
  // 反例：移除失败不检查、生成失败仅跳过朝向；无门槛
  ordered(elixir.code(ELIXIR_PROC, 'execute'), 'LevelAccessor.m_7731_:', 'pop'); // setBlock 结果被丢弃
  ordered(elixir.code(ELIXIR_PROC, 'execute'), 'EntityType.m_262496_:', 'ifnull', 'Entity.m_146922_:');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'm_6106_'), 0, '药剂过程不得读 LevelData');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'm_6907_'), 0, '药剂过程不得遍历玩家');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'Difficulty'), 0, '药剂过程不得查难度');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'GameRules'), 0, '药剂过程不得查游戏规则');
  assert.equal(elixir.count(ELIXIR_PROC, 'execute', 'Math.random:'), 0, '药剂过程无随机');
  // 五条普通方块转化分支（无召唤）：原版字段用 MCP 名
  for (const f of ['f_152600_', 'f_50722_', 'f_50080_', 'f_50723_',
    'f_152490_', 'f_50090_', 'f_50374_', 'f_50719_', 'f_50075_', 'DARK_METAL_BLOCK']) {
    assert.ok(elixir.count(ELIXIR_PROC, 'execute', '.' + f + ':') >= 1, '药剂转化的方块字段 ' + f);
  }

  // ---- 领主链实体（5 个战斗实体 + 1 个骑乘坐骑） ----
  const lordEntities = ['LordPumpkinhead', 'LordPumpkinheadWithoutaHorse', 'LordPumpkinheadHead',
    'LordTheHeadless', 'LordsFelsteed'];
  const minions = ['MrsPumpkin', 'PumpkinBomb', 'PumpkinBruiser', 'PumpkinDunce', 'SenorPumpkin'];
  const procs = ['LordPumpkinheadPriObnovlieniiTikaSushchnosti', 'LordPumpkinheadTic',
    'LordPumpkinheadHeadPriObnovlieniiTikaSushchnosti', 'LordPumpkinheadPriRanieniiSushchnosti',
    'LordPumpkinheadhit', 'LordPumpkinheadHeadhit', 'LordTheHeadlessPriRanieniiSushchnosti',
    'LordsFelsteedPriRanieniiSushchnosti', 'LordPumpkinheadWithoutaHorsePriNachalnomPrizyvieSushchnosti',
    'LordPumpkinheadDed', 'HeadlesP', 'FelsteedPar'];
  const reg = root + 'init.BornInChaosV1ModEntities';
  const api = inspect(bicFile, [reg, ELIXIR, ELIXIR_PROC,
    ...lordEntities.map(en), ...minions.map(en), ...procs.map(proc)]);

  // 注册名顺序（供桥接识别）
  ordered(api.code(reg, '<clinit>'), 'String lord_pumpkinhead', 'Field LORD_PUMPKINHEAD:',
    'String lords_felsteed', 'Field LORDS_FELSTEED:', 'String lord_pumpkinhead_withouta_horse',
    'Field LORD_PUMPKINHEAD_WITHOUTA_HORSE:', 'String lord_the_headless', 'Field LORD_THE_HEADLESS:',
    'String lord_pumpkinhead_head', 'Field LORD_PUMPKINHEAD_HEAD:', 'String riding_lords_felsteed',
    'Field RIDING_LORDS_FELSTEED:');

  const persistence = {};
  for (const name of lordEntities) persistence[name] = checkResident(api, en(name), true);
  for (const name of minions) persistence[name] = checkResident(api, en(name), false);

  // 主领主属性：666 生命 / 20 攻 / 12 甲
  ordered(api.code(en('LordPumpkinhead'), 'createAttributes'), 'Attributes.f_22276_:', 'double 666.0d',
    'Attributes.f_22284_:', 'double 20.0d', 'Attributes.f_22281_:', 'double 12.0d');

  // 阶段一：tick → PriObnovlieniiTikaSushchnosti；受伤 → PriRanieniiSushchnosti；无 die
  api.in(en('LordPumpkinhead'), 'm_6075_', 'LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure.execute:', 1);
  api.in(en('LordPumpkinhead'), 'm_6469_', 'LordPumpkinheadPriRanieniiSushchnostiProcedure.execute:', 1);
  api.definesNone(en('LordPumpkinhead'), /^m_6667_$/);
  const p1 = api.code(proc('LordPumpkinheadPriObnovlieniiTikaSushchnosti'), 'execute');
  checkTransition(p1, 30, 'LORDS_FELSTEED', 'LORD_PUMPKINHEAD_WITHOUTA_HORSE');
  assert.equal(api.count(proc('LordPumpkinheadPriObnovlieniiTikaSushchnosti'), 'execute', 'EntityType.f_20465_:'), 3, '一转二三道闪电');
  ordered(p1, 'EntityType.f_20465_:', 'ServerLevel.m_7967_:', 'iconst_1', 'LevelData.m_5565_:');
  ordered(p1, 'Blocks.f_49990_:', 'Blocks.f_49991_:', 'Blocks.f_50576_:', 'Blocks.f_50037_:', 'Blocks.f_50038_:',
    'FEL_SOIL:', 'LevelAccessor.m_7731_:');
  ordered(p1, 'Entity.m_5830_:', 'Entity.m_20077_:', 'Math.random:', 'double 0.5d', 'double 3.0d',
    'Entity.m_6021_:', 'Math.random:', 'double 0.5d', 'double 3.0d', 'Entity.m_6021_:');

  // 阶段二：finalizeSpawn → WithoutaHorse...；tick → Tic；受伤 → hit；无 die
  api.in(en('LordPumpkinheadWithoutaHorse'), 'm_6518_', 'LordPumpkinheadWithoutaHorsePriNachalnomPrizyvieSushchnostiProcedure.execute:', 1);
  api.in(en('LordPumpkinheadWithoutaHorse'), 'm_6075_', 'LordPumpkinheadTicProcedure.execute:', 1);
  api.in(en('LordPumpkinheadWithoutaHorse'), 'm_6469_', 'LordPumpkinheadhitProcedure.execute:', 1);
  api.definesNone(en('LordPumpkinheadWithoutaHorse'), /^m_6667_$/);
  const p2 = api.code(proc('LordPumpkinheadTic'), 'execute');
  checkTransition(p2, 20, 'LORD_THE_HEADLESS', 'LORD_PUMPKINHEAD_HEAD');
  ordered(p2, 'String item.totem.use', 'LORD_THE_HEADLESS:', 'EntityType.m_262496_:',
    'LORD_PUMPKINHEAD_HEAD:', 'EntityType.m_262496_:');
  ordered(p2, 'FEL_SOIL:', 'LevelAccessor.m_7731_:');

  // 阶段三：头（最终击败）+ 无头（伴生）
  api.in(en('LordPumpkinheadHead'), 'm_6075_', 'LordPumpkinheadHeadPriObnovlieniiTikaSushchnostiProcedure.execute:', 1);
  api.in(en('LordPumpkinheadHead'), 'm_6469_', 'LordPumpkinheadHeadhitProcedure.execute:', 1);
  api.in(en('LordPumpkinheadHead'), 'm_6667_', 'LordPumpkinheadDedProcedure.execute:', 1);
  ordered(api.code(en('LordPumpkinheadHead'), 'm_6667_'), 'Monster.m_6667_:', 'DamageSource.m_7639_:',
    'LordPumpkinheadDedProcedure.execute:');
  api.in(en('LordTheHeadless'), 'm_6075_', 'HeadlesPProcedure.execute:', 1);
  api.in(en('LordTheHeadless'), 'm_6469_', 'LordTheHeadlessPriRanieniiSushchnostiProcedure.execute:', 1);
  api.definesNone(en('LordTheHeadless'), /^m_6667_$/);
  ordered(api.code(proc('LordPumpkinheadHeadPriObnovlieniiTikaSushchnosti'), 'execute'), 'FEL_SOIL:', 'LevelAccessor.m_7731_:');
  ordered(api.code(proc('HeadlesP'), 'execute'), 'FEL_SOIL:', 'LevelAccessor.m_7731_:');

  // 坐骑 LordsFelsteed
  api.in(en('LordsFelsteed'), 'm_6075_', 'FelsteedParProcedure.execute:', 1);
  api.in(en('LordsFelsteed'), 'm_6469_', 'LordsFelsteedPriRanieniiSushchnostiProcedure.execute:', 1);

  // ---- 受伤召唤（伴生仆从） ----
  const p1hurt = api.code(proc('LordPumpkinheadPriRanieniiSushchnosti'), 'execute');
  ordered(p1hurt, 'LivingEntity.m_21223_:', 'float 40.0f', 'fcmpl');
  // 领主受伤门槛用自定义效果 BLOCK_BREAK/CURSEOFTHE_BOAT + 原版抗性（与 Sir 的 MAGIC_DEPLETION 不同）
  assert.ok(api.count(proc('LordPumpkinheadPriRanieniiSushchnosti'), 'execute', 'BLOCK_BREAK:') >= 1);
  assert.ok(api.count(proc('LordPumpkinheadPriRanieniiSushchnosti'), 'execute', 'MobEffects.f_19606_:') >= 1, '原版伤害抗性');
  for (const m of ['MRS_PUMPKIN', 'PUMPKIN_BOMB', 'PUMPKIN_BRUISER', 'PUMPKIN_DUNCE', 'SENOR_PUMPKIN'])
    assert.ok(api.count(proc('LordPumpkinheadPriRanieniiSushchnosti'), 'execute', m + ':') >= 1, '主领主仆从 ' + m);
  assert.equal(api.count(proc('LordPumpkinheadPriRanieniiSushchnosti'), 'execute', 'EntityType.m_262496_:'), 7, '主领主受伤七处召唤点');
  const p2hurt = api.code(proc('LordPumpkinheadhit'), 'execute');
  ordered(p2hurt, 'LivingEntity.m_21223_:', 'float 20.0f', 'fcmpl', 'LivingEntity.m_21233_:', 'float 10.0f');
  assert.equal(api.count(proc('LordPumpkinheadhit'), 'execute', 'EntityType.m_262496_:'), 5, '无马受伤五处召唤点');
  assert.equal(api.count(proc('LordPumpkinheadHeadhit'), 'execute', 'EntityType.m_262496_:'), 1, '头受伤一处召唤点');

  // ---- 头死亡：进度 + 清雨 + 音效 ----
  const ded = api.code(proc('LordPumpkinheadDed'), 'execute');
  ordered(ded, 'ifnonnull', 'iconst_0', 'LevelData.m_5565_:', 'class net/minecraft/server/level/ServerPlayer',
    'String born_in_chaos_v1:pumpkin_lord', 'm_8193_:', 'ifne', 'm_135988_:');
  assert.equal(api.count(proc('LordPumpkinheadDed'), 'execute', 'm_6907_'), 0, '领主死亡过程不得遍历玩家');
  assert.equal(api.count(proc('LordPumpkinheadDed'), 'execute', 'String entity.wither.death'), 2, '凋灵死亡音双端');

  // ---- 默认掉落路径 ----
  const upstream = inspect(forgeSrg, ['net.minecraft.world.entity.EntityType']);
  ordered(upstream.code('net.minecraft.world.entity.EntityType', 'm_20677_'),
    'DefaultedRegistry.m_7981_:', 'String entities/', 'ResourceLocation.m_246208_:');
  const lootFiles = {};
  const lootNames = ['lord_pumpkinhead', 'lord_pumpkinhead_withouta_horse', 'lord_the_headless',
    'lord_pumpkinhead_head', 'lords_felsteed'];
  for (const id of lootNames) {
    const has = jar.names.includes('data/' + NS + '/loot_tables/entities/' + id + '.json');
    lootFiles[id] = has;
  }
  assert.deepEqual(lootFiles, {
    lord_pumpkinhead: false, lord_pumpkinhead_withouta_horse: false, lord_the_headless: false,
    lord_pumpkinhead_head: true, lords_felsteed: false,
  }, '仅头颅有掉落表文件');
  const headLoot = J('data/' + NS + '/loot_tables/entities/lord_pumpkinhead_head.json');
  assert.equal(headLoot.type, 'minecraft:entity');
  assert.deepEqual(headLoot.pools.map(p => [p.rolls, p.entries.length]),
    [[1, 1], [1, 1], [1, 1], [1, 2], [1, 1], [1, 1], [1, 1]]);
  const headLootItems = headLoot.pools.flatMap(p => p.entries.map(e => e.name)).filter(Boolean);
  assert.deepEqual(headLootItems, ['born_in_chaos_v1:soulbane', 'born_in_chaos_v1:pumpkinhandgun',
    'born_in_chaos_v1:magical_holiday_candy', 'born_in_chaos_v1:lord_pumpkinheads_lamp',
    'born_in_chaos_v1:lord_pumpkinheads_hat_helmet', 'born_in_chaos_v1:pumpkin_bullet',
    'born_in_chaos_v1:bagof_candy', 'born_in_chaos_v1:smoldering_infernal_ember']);

  // ---- 进度数据 ----
  const adv = J('data/' + NS + '/advancements/pumpkin_lord.json');
  assert.equal(adv.display.frame, 'challenge');
  assert.equal(adv.rewards.experience, 90);
  assert.equal(adv.parent, NS + ':transmutalogy');
  assert.deepEqual(adv.criteria, { pumpkin_lord_0: { trigger: 'minecraft:impossible' } });

  return {
    schema: 1,
    title: 'BiC 1.7.5 领主南瓜头 Lord Pumpkinhead 首领链离线兼容审查',
    date: '2026-12-15',
    sources,
    trigger: {
      item: { registry: NS + ':transmuting_elixir', cls: ELIXIR, hook: 'useOn (m_6225_)' },
      procedure: {
        cls: ELIXIR_PROC + '.class',
        branches: 7,
        pumpkins: ['born_in_chaos_v1:infernal_evil_pumpkin', 'born_in_chaos_v1:infernal_evil_pumpkin_s'],
        consume: 'ItemStack.shrink(1) 无条件先于写入与召唤',
        replace: 'setBlock(AIR, flag 3)，返回值丢弃（移除失败不检查）',
        summon: 'EntityType.spawn(LORD_PUMPKINHEAD, MOB_SUMMONED) 一次；返回 null 仅跳过朝向设置',
        sounds: ['born_in_chaos_v1:zombie_clown_attack', 'entity.wither.spawn'],
        particle: 'INTOXICATIND_BOMB_PART',
        vanillaTransmutes: [
          ['minecraft:raw_gold_block', 'minecraft:ancient_debris'],
          ['minecraft:obsidian', 'minecraft:crying_obsidian'],
          ['minecraft:amethyst_block', 'minecraft:diamond_block'],
          ['minecraft:slime_block', 'minecraft:honey_block'],
          ['minecraft:iron_block', 'born_in_chaos_v1:dark_metal_block'],
        ],
        noChecks: ['难度', '维度', '游戏规则', '冷却', '已有首领', '玩家/模式'],
      },
    },
    bossChain: {
      phase1: {
        registry: NS + ':lord_pumpkinhead', cls: en('LordPumpkinhead'),
        attributes: { health: 666, attack: 20, armor: 12, followRange: 26 },
        tick: 'LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure',
        hurt: 'LordPumpkinheadPriRanieniiSushchnostiProcedure',
        die: null,
        transition: 'health<30 → discard + LORDS_FELSTEED + LORD_PUMPKINHEAD_WITHOUTA_HORSE + 3×真实闪电 + setRaining(true)',
        terrain: 'fel_soil（普通方块，无方块实体）',
      },
      phase2: {
        registry: NS + ':lord_pumpkinhead_withouta_horse', cls: en('LordPumpkinheadWithoutaHorse'),
        onSpawn: 'LordPumpkinheadWithoutaHorsePriNachalnomPrizyvieSushchnostiProcedure',
        tick: 'LordPumpkinheadTicProcedure', hurt: 'LordPumpkinheadhitProcedure', die: null,
        transition: 'health<20 → discard + 图腾音 + LORD_THE_HEADLESS + LORD_PUMPKINHEAD_HEAD',
        terrain: 'fel_soil',
      },
      phase3: {
        head: { registry: NS + ':lord_pumpkinhead_head', cls: en('LordPumpkinheadHead'),
          tick: 'LordPumpkinheadHeadPriObnovlieniiTikaSushchnostiProcedure', hurt: 'LordPumpkinheadHeadhitProcedure',
          die: 'LordPumpkinheadDedProcedure（最终击败：授进度 + 清雨 + 凋灵死亡音）' },
        headless: { registry: NS + ':lord_the_headless', cls: en('LordTheHeadless'),
          tick: 'HeadlesPProcedure（与 Sir 无头骑士共用）', hurt: 'LordTheHeadlessPriRanieniiSushchnostiProcedure', die: null },
      },
      mount: { registry: NS + ':lords_felsteed', cls: en('LordsFelsteed'), tick: 'FelsteedParProcedure', hurt: 'LordsFelsteedPriRanieniiSushchnostiProcedure' },
    },
    minions: {
      roster: ['born_in_chaos_v1:mrs_pumpkin', 'born_in_chaos_v1:pumpkin_bomb', 'born_in_chaos_v1:pumpkin_bruiser',
        'born_in_chaos_v1:pumpkin_dunce', 'born_in_chaos_v1:senor_pumpkin'],
      sites: { phase1Hurt: 7, phase2Hurt: 5, headHurt: 1 },
      gate: { phase1: 'health<40 + 自定义效果 BLOCK_BREAK/CURSEOFTHE_BOAT + 原版抗性', phase2: 'health<20 且 <最大生命-10 + 同效果门槛' },
      cap: '无实例总量上限',
      persistence: '五仆从均不强制持久（普通 Monster 消失规则）',
    },
    persistence: {
      bossChain: { 'lord_pumpkinhead': true, 'lord_pumpkinhead_withouta_horse': true, 'lord_pumpkinhead_head': true, 'lord_the_headless': true, 'lords_felsteed': true },
      minions: { 'mrs_pumpkin': false, 'pumpkin_bomb': false, 'pumpkin_bruiser': false, 'pumpkin_dunce': false, 'senor_pumpkin': false },
      note: '坐骑 riding_lords_felsteed 为 Animal 骑乘体，非战斗链，单列。',
    },
    terrain: { block: NS + ':fel_soil', blockEntity: false, writes: '五实体逐刻 setBlock 直写', intercept: '不在桥接既有三层事件拦截内' },
    lightning: { count: 3, real: true, at: 'phase1→2', note: '比 Sir 的多两道；同样未设 visualOnly' },
    weather: { phase1to2: 'setRaining(true)', headDeath: 'setRaining(false)', scope: '所在维度 LevelData' },
    advancement: {
      id: NS + ':pumpkin_lord', frame: 'challenge', xp: 90, parent: NS + ':transmutalogy',
      grant: 'LordPumpkinheadDedProcedure 向 damageSource.getEntity()（须 ServerPlayer 且未完成）授予一次',
      deathCancellation: 'Head.die 先 super.die 后过程；Forge onLivingDeath 取消死亡仍会授进度（与 Sir 同）',
    },
    loot: {
      headTable: 'data/' + NS + '/loot_tables/entities/lord_pumpkinhead_head.json',
      defaultPath: 'Forge EntityType.getDefaultLootTable = namespace:entities/注册名',
      onlyHeadDrops: true,
      items: headLootItems,
    },
    crossPocket: { teleports: { tick: '±3', hurt: '±7', headHurt: '±13' }, moveTo: 'Entity.moveTo（m_6021_），无边界钳制' },
    differencesFromSir: [
      '触发：转化药剂 useOn（两种南瓜，shrink+写空气+召唤） vs 玩家破坏 onDestroyedByPlayer（仅 _s 南瓜）',
      '阶段一 666 血/20 攻/12 甲 vs 160/9/6',
      '一转二 3 道真实闪电 vs 1 道',
      '地形 fel_soil（无 BE） vs fel_soil_destructible（带 BE 计数器）',
      '最终击败 lord_pumpkinhead_head vs pumpkinhead',
      '仆从五类（Mrs Pumpkin/Bomb/Bruiser/Dunce/Senor） vs 单一 Mr Pumpkin',
      '全链 5 实体持久 vs 主身与 Mr Pumpkin 非持久',
      '进度 pumpkin_lord（challenge +90） vs pumpkin_sir（goal +30）',
      '掉落 8 件含灵魂之祸/南瓜手枪/领主帽 vs 爵士表',
    ],
    risks: [
      { id: 'LR1', level: 'high', area: '重复触发/消耗错配', text: '药剂 shrink(1) 先于写方块与召唤，且 setBlock 结果被丢弃：受保护位置写空气失败仍消耗药剂并照常召唤；南瓜可被重新放置后再次转化，无冷却、无去重。' },
      { id: 'LR2', level: 'high', area: '重载/断线', text: '战斗链 5 实体虽强制持久，但阶段为“弃旧召新”、无阶段进度字段；触发南瓜被写空气移除，一次性；断线/重载后只恢复“恰好还活着”的实体，阶段链可能断裂。' },
      { id: 'LR3', level: 'medium', area: '地形', text: 'fel_soil 由 setBlock 直写（无 BE），绕开桥接三层事件拦截；口袋岛屿被持续替换。' },
      { id: 'LR4', level: 'medium', area: '闪电与火', text: '一转二 3 道真实闪电（比 Sir 多两道），点火/伤害/铜与避雷针变化不被拦截。' },
      { id: 'LR5', level: 'medium', area: '天气', text: 'setRaining(true/false) 改所在维度 LevelData；DD 口袋共享维度时跨口袋影响待实机。' },
      { id: 'LR6', level: 'medium', area: '奖励/死亡取消', text: '进度只授直接击杀来源（弹射物/环境可能漏授，待实机）；Head.die 不复查死亡是否被 Forge 取消即授进度；进度不能替代实例完成记录。' },
      { id: 'LR7', level: 'low', area: '和平/难度', text: 'EntityType.spawn 不查难度，和平也能召出，随后按原版规则消失。' },
      { id: 'LR8', level: 'low', area: 'useOn 恒成功', text: '药剂 useOn 对任意方块返回 SUCCESS，非目标方块也会摆手/消耗动画（但不 shrink）。' },
    ],
    bridgeIds: {
      items: [NS + ':transmuting_elixir'],
      blocks: [NS + ':infernal_evil_pumpkin', NS + ':infernal_evil_pumpkin_s'],
      entities: [NS + ':lord_pumpkinhead', NS + ':lord_pumpkinhead_withouta_horse', NS + ':lord_pumpkinhead_head', NS + ':lord_the_headless', NS + ':lords_felsteed'],
      methods: {
        'TransmutingElixirItem.useOn (m_6225_)': '药剂触发入口',
        'TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute': '识别两种南瓜 → shrink → setBlock AIR → EntityType.spawn(LORD_PUMPKINHEAD)',
        'LordPumpkinheadEntity.baseTick (m_6075_) → PriObnovlieniiTikaSushchnosti': '阶段一 health<30 转阶段',
        'LordPumpkinheadEntity.hurt (m_6469_) → PriRanieniiSushchnosti': '阶段一受伤召仆从',
        'LordPumpkinheadWithoutaHorseEntity.finalizeSpawn (m_6518_)': '阶段二入列时',
        'LordPumpkinheadWithoutaHorseEntity.baseTick (m_6075_) → LordPumpkinheadTic': '阶段二 health<20 转阶段',
        'LordPumpkinheadHeadEntity.die (m_6667_) → LordPumpkinheadDed': '最终击败（进度+清雨）',
      },
      callOrder: 'useOn → 药剂过程 → spawn lord_pumpkinhead → [tick health<30] → spawn lords_felsteed + lord_pumpkinhead_withouta_horse + 3×闪电 → [tick health<20] → spawn lord_the_headless + lord_pumpkinhead_head → 击杀 head → 进度+掉落',
    },
    verdict: '领主与爵士两条链独立；领主全链暂缓正式接入，保留主世界与药剂原行为。本目录只做审查，不改任何游戏配置。',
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

module.exports = { scan };
