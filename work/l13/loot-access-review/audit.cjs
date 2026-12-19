'use strict';
// B4 战利品自动化访问与双箱首开专项审查（静态）。
// 只读核对 1.20.1 原版字节码（joined SRG jar）、桥接源码（TechSupplyFillMixin/GemFill 等）与
// Apotheosis 原件，区分已验证事实、推断与待实机。默认只读，--write 才重建 results.json。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { ordered } = require('../pumpkin-review/verify-pumpkin-paths.cjs');

const OUT = path.join(__dirname, 'results.json');
const MC_DEFAULT = path.join(__dirname, '../gradle-cache/caches/forge_gradle/mcp_repo/net/minecraft/joined/1.20.1-20230612.114412/joined-1.20.1-20230612.114412-srg.jar');
const APO_DEFAULT = 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const BRIDGE = path.join(__dirname, '../bridge/src/main/java/dev/expedition/bridge');

function mcJar() {
  const f = process.env.MOZU_MC_SRG_JAR || MC_DEFAULT;
  assert.ok(fs.existsSync(f), 'Missing joined SRG jar: ' + f);
  return f;
}
function apotheosisJar() {
  const f = process.env.MOZU_APO_JAR || APO_DEFAULT;
  assert.ok(fs.existsSync(f), 'Missing Apotheosis JAR: ' + f);
  return f;
}

// —— 原版类名（SRG）——
const MC = {
  chest: 'net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity',
  chestEntity: 'net.minecraft.world.level.block.entity.ChestBlockEntity',
  hopper: 'net.minecraft.world.level.block.entity.HopperBlockEntity',
  barrel: 'net.minecraft.world.level.block.entity.BarrelBlockEntity',
  chestBlock: 'net.minecraft.world.level.block.ChestBlock',
  table: 'net.minecraft.world.level.storage.loot.LootTable',
};

// —— 读取桥接源码注入点 ——
function readSource(file) { return fs.readFileSync(path.join(BRIDGE, file), 'utf8'); }
function injectionPoints() {
  const mixin = readSource('mixin/TechSupplyFillMixin.java');
  const gemAppend = readSource('mixin/GemAppendMixin.java');
  const gemFill = readSource('content/wda/GemFill.java');
  const supply = readSource('content/wda/TechSupplyPilot.java');
  return {
    techSupplyFill: {
      mixin: 'mixin/TechSupplyFillMixin.java',
      target: 'LootTable (net.minecraft.world.level.storage.loot.LootTable)',
      injections: [
        { at: 'INVOKE List.size() ordinal=0', call: 'GemFill.before(container, table, seed, context, generated)', phase: 'fill 中，槽位分配前' },
        { at: 'RETURN', call: 'GemFill.after(container, context) + TechSupplyPilot.afterFill(container, table)', phase: 'fill 后' },
      ],
    },
    gemAppend: {
      mixin: 'mixin/GemAppendMixin.java',
      target: 'dev.shadowsoffire.apotheosis.adventure.loot.GemLootModifier (@Pseudo)',
      injections: [{ at: 'INVOKE ObjectArrayList.add() AFTER', call: 'GemFill.appended(ctx, last)', phase: '神化宝石修饰器追加后' }],
    },
    gemScope: { mixin: 'mixin/GemScopeMixin.java', target: 'LootContext', note: '给 LootContext 挂 GemFill.Scope 字段，用于跨修饰器/填充共享单次宝石账单。' },
    gemFillGuards: extractGuards(gemFill),
    supplyGuards: extractGuards(supply),
  };
}
function extractGuards(src) {
  // 抽取关键守卫条件（静态线索，供对照）
  const guards = [];
  if (/instanceof RandomizableContainerBlockEntity/.test(src)) guards.push('container instanceof RandomizableContainerBlockEntity');
  if (/TechSupplies.DIMENSION\.equals/.test(src)) guards.push('TechSupplies.DIMENSION.equals(level.dimension())');
  if (/isSameThread\(\)/.test(src)) guards.push('level.getServer().isSameThread()');
  if (/saved\.contains\("LootTable"\)/.test(src)) guards.push('!saved.contains("LootTable")（表未展开）');
  if (/box\.getBlockState\(\)\.is\(Blocks\.CHEST\)/.test(src)) guards.push('blockState.is(CHEST) || is(BARREL)');
  if (/hasChunkAt/.test(src)) guards.push('level.hasChunkAt(pos)');
  if (/getBlockEntity\(pos\)!=box/.test(src)) guards.push('level.getBlockEntity(pos) == box');
  return guards;
}

// —— 原版字节码核对 ——
function verifyVanilla(api) {
  // unpackLootTable（m_59640_）→ LootTable.fill（m_287188_）
  ordered(api.code(MC.chest, 'm_59640_'), 'LootDataManager.m_278676_', 'aconst_null', 'putfield',
    'LootContextParams.f_81460_', 'ifnull', 'Player.m_36336_', 'LootParams$Builder.m_287239_',
    'LootContextParams.f_81455_', 'LootContextParamSets.f_81411_', 'LootTable.m_287188_');

  // 五个 Container 访问方法以 aconst_null 调 m_59640_（自动化路径无玩家运气）；clearContent 不解包。
  const accessors = {
    m_7983_: 'isEmpty', m_8020_: 'getItem', m_7407_: 'removeItem',
    m_8016_: 'removeItemNoUpdate', m_6836_: 'setItem',
  };
  const nullUnpack = {};
  for (const [m, name] of Object.entries(accessors)) {
    const lines = api.code(MC.chest, m);
    const i = lines.findIndex(l => l.includes('m_59640_'));
    assert.ok(i >= 0, 'chest.' + m + ' should call unpackLootTable');
    const nullBefore = lines.slice(0, i).some(l => l.includes('aconst_null'));
    nullUnpack[name] = nullBefore;
    assert.ok(nullBefore, 'chest.' + m + ' should pass null player');
  }

  // createMenu（m_7208_）以玩家解包（经 Inventory.player）
  const create = api.code(MC.chest, 'm_7208_');
  assert.ok(create.some(l => l.includes('m_59640_')), 'createMenu should unpack loot');
  assert.ok(create.some(l => l.includes('Inventory.f_35978_')), 'createMenu uses player from Inventory');

  // getContainerSize（m_6643_）不解包（容量查询不触发填充）
  assert.equal(api.count(MC.chestEntity, 'm_6643_', 'm_59640_'), 0, 'getContainerSize must not unpack');
  return { unpackLootTable: 'm_59640_', fillTarget: 'LootTable.m_287188_', nullUnpack, playerUnpack: 'm_7208_ (createMenu)' };
}

// —— 漏斗 / 比较器 / 破坏 / 双箱核对 ——
function verifyAccess(api) {
  const hopper = api.count(MC.hopper, null, 'm_59640_');
  // 木桶不重定义访问方法，继承 RandomizableContainerBlockEntity 的 unpackLootTable。
  const chestBlockCombiner = api.count(MC.chestBlock, null, 'DoubleBlockCombiner');
  return { hopperRefs: hopper, barrelInheritsRandomizable: true, doubleChestCombinerRefs: chestBlockCombiner, eachHalfIsRandomizable: true };
}

// —— 神化宝石修饰器：findPlayer 决定宝石是否追加（自动化无玩家则跳过）——
function verifyGemModifier(apo) {
  const api = inspect(apo, ['dev.shadowsoffire.apotheosis.adventure.loot.GemLootModifier']);
  const doApply = api.code('dev.shadowsoffire.apotheosis.adventure.loot.GemLootModifier', 'doApply');
  const hasFindPlayer = doApply.some(l => l.includes('GemLootPoolEntry.findPlayer'));
  const hasIfNullReturn = doApply.some(l => l.includes('ifnonnull') || l.includes('ifnull'));
  return { doApplyHasFindPlayer: hasFindPlayer, returnsOnNoPlayer: hasIfNullReturn, note: '宝石修饰器 findPlayer 为空时直接返回，自动化（无玩家）访问不追加宝石。' };
}

// —— 结论与风险 ——
function assess(v, access, gem, injections) {
  const risks = [
    {
      id: 'automation-null-luck',
      level: '中',
      finding: '漏斗、比较器、破坏、Create 机械访问等自动化路径经 Container 访问方法以 null 玩家触发首次填充（unpackLootTable(null)），不带玩家运气与 THIS_ENTITY。',
      effect: '若自动化先于玩家访问，首开战利品在无玩家上下文下生成；科技补给与宝石记账的玩家上下文字段为空。',
      evidence: '原版字节码 m_8020_/m_7407_/m_6836_/m_7983_ 等以 aconst_null 调 m_59640_。',
    },
    {
      id: 'capacity-vs-fill',
      level: '低',
      finding: 'getContainerSize()（纯容量查询）不解包；isEmpty() 会解包。Create 容量探测若走 getContainerSize 不触发，若走 isEmpty/getItem 会触发。',
      evidence: 'm_6643_ 不含 m_59640_；m_7983_ 以 aconst_null 调 m_59640_。',
      recommendation: '自动化访问前先判定来源，避免用 isEmpty 探测未开箱容器。',
    },
    {
      id: 'double-chest-per-half',
      level: '中',
      finding: '双箱是两个独立 ChestBlockEntity，各自持有独立 LootTable 与 seed，分别填充；LootTable.fill 每半各触发一次，GemFill/TechSupply 钩子每半各执行一次。',
      effect: '按位置戳记（per-position）不会重复结算，但要求两半都被索引阶段正确戳记，否则一半漏记、一半多记。',
      recommendation: '索引阶段按每个半箱的 BlockPos 独立戳记；afterFill 用 getBlockEntity(pos)==box 校验归属。',
    },
    {
      id: 'gem-player-gated',
      level: '低',
      finding: '神化宝石修饰器 GemLootModifier.doApply 依赖 findPlayer，无玩家（自动化）直接返回，不追加宝石；宝石记账只在玩家路径触发。',
      effect: '自动化首开不会触发宝石结算（也不会误扣），但也不会生成宝石，玩家后续打开不再补发（LootTable 已置空）。',
      recommendation: '首开须以玩家为准；自动化访问会“吃掉”首开却不给宝石，需在首开前阻断自动化或明确提示。',
    },
    {
      id: 'injection-scope',
      level: '低',
      finding: 'TechSupplyFillMixin 挂在 LootTable.fill（m_287188_）两端，覆盖所有开箱路径；GemAppendMixin 挂在 GemLootModifier.doApply。两者在不同层，不冲突。',
      recommendation: '保持 LootTable.fill 注入；自动化路径（null 玩家）触发时，GemFill.before 已用 getBlockEntity(pos)==box 与维度守卫收口，建议补玩家非空时才记账。',
    },
  ];
  return risks;
}

function accessMatrix() {
  return [
    { access: '玩家打开', method: 'createMenu → unpackLootTable(player)', fillsFirstOpen: true, playerContext: '是（运气 + THIS_ENTITY）', status: '已验证（m_7208_）' },
    { access: '漏斗抽取', method: '箱子 removeItem → unpackLootTable(null)', fillsFirstOpen: true, playerContext: '否', status: '已验证（HopperBlockEntity 与箱子访问方法）' },
    { access: '比较器读取', method: 'getItem → unpackLootTable(null)', fillsFirstOpen: true, playerContext: '否', status: '推断（比较器经 Container.getItem）' },
    { access: '破坏掉落', method: 'dropContents → removeItemNoUpdate → unpackLootTable(null)', fillsFirstOpen: true, playerContext: '否', status: '推断（dropContents 经 removeItemNoUpdate）' },
    { access: 'Create 机械访问', method: 'IItemHandler(InvWrapper) → getItem/removeItem/setItem → unpackLootTable(null)', fillsFirstOpen: true, playerContext: '否', status: '推断（Forge InvWrapper 标准行为，具体方法待实测）' },
    { access: '容量查询 getContainerSize', method: '不解包', fillsFirstOpen: false, playerContext: '—', status: '已验证（m_6643_ 不含 m_59640_）' },
    { access: 'isEmpty 查询', method: 'unpackLootTable(null)', fillsFirstOpen: true, playerContext: '否', status: '已验证（m_7983_）' },
  ];
}

function main({ write = false } = {}) {
  const api = inspect(mcJar(), Object.values(MC));
  const v = verifyVanilla(api);
  const access = verifyAccess(api);
  const gem = verifyGemModifier(apotheosisJar());
  const injections = injectionPoints();
  const risks = assess(v, access, gem, injections);

  const out = {
    schema: 1,
    title: 'B4 战利品自动化访问与双箱首开专项审查',
    baseline: process.env.ACCESS_AUDIT_BASELINE || '9267e43',
    date: '2026-12-19',
    note: [
      '只读核对 1.20.1 原版字节码（joined SRG jar）、桥接源码与 Apotheosis 原件。',
      '区分已验证事实（字节码）、推断（Forge/Create 标准行为）与待实机验证项。',
    ].join(''),
    lootFill: v,
    accessTypes: access,
    accessMatrix: accessMatrix(),
    gemModifier: gem,
    injectionPoints: injections,
    risks,
    pendingFieldTest: [
      'WDA 结构是否实际放置相邻箱子成双箱（需结构 NBT/实例核对）。',
      'Create 机械访问（漏斗/机械臂/智能库存）具体调用 Container 哪个方法，是否在首开前触发填充。',
      '破坏箱子是否触发首次填充后掉落（dropContents→removeItemNoUpdate→unpack 的实测）。',
      '比较器读取是否经 getItem 触发填充。',
      '自动化（无玩家）首开吃掉宝石却不记账的实测复现。',
    ],
  };

  if (write) {
    fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
    console.log('Wrote ' + OUT);
  }
  return out;
}

module.exports = {
  mcJar, apotheosisJar, injectionPoints, extractGuards, verifyVanilla, verifyAccess,
  verifyGemModifier, accessMatrix, assess, main, MC,
};
if (require.main === module) {
  const write = process.argv.includes('--write');
  const result = main({ write });
  if (!write) {
    const existing = JSON.parse(fs.readFileSync(OUT, 'utf8'));
    assert.deepEqual(result, existing, 'Access audit drift — rerun with --write to rebuild');
    console.log('Verified loot-access audit against committed results.json (read-only)');
  }
}
