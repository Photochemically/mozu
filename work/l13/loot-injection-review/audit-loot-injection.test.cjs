// 神化战利品注入复核反例测试：调用被测模型函数（parseRule/matchesRule/firstMatch/dimMatches/isCategorizable）
// 与 buildEvidence 的字节码结论，固化为会失败的负例断言。
// 运行：MOZU_APO_JAR=<...> MOZU_MC_JAR=<...> node --test work/l13/loot-injection-review/audit-loot-injection.test.cjs
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const A = require('./audit-loot-injection.cjs');

const APO = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const haveApo = fs.existsSync(APO);

function evidence() {
  return A.buildEvidence();
}

test('匹配语义：.*chests.* 命中 WDA 箱路径、不命中 blocks 路径', () => {
  const rule = A.parseRule('.*chests.*|0.3');
  assert.strictEqual(rule.chance, 0.3);
  assert.strictEqual(A.matchesRule(rule, 'dungeons_arise:chests/merchant_campsite/merchant_campsite_map'), true);
  assert.strictEqual(A.matchesRule(rule, 'dungeons_arise:blocks/stone'), false);
});

test('反例：minecraft:chests.* 不命中他命名空间的箱（域名过滤）', () => {
  const rule = A.parseRule('minecraft:chests.*|0.35');
  assert.strictEqual(A.matchesRule(rule, 'minecraft:chests/simple_dungeon'), true);
  assert.strictEqual(A.matchesRule(rule, 'dungeons_arise:chests/x'), false);
});

test('首个匹配规则优先：WDA 箱吃 .*chests.*，原版箱吃 minecraft:chests.*', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.analysis.affixItem.ruleForWda.regex, '.*chests.*');
  assert.strictEqual(e.analysis.affixItem.ruleForWda.chance, 0.3);
  assert.strictEqual(e.analysis.affixItem.ruleForVanilla.regex, 'chests.*');
  assert.strictEqual(e.analysis.affixItem.ruleForVanilla.chance, 0.35);
});

test('维度过滤反例：额外词缀物品条目全部维度限定 => 口袋维度候选为 0 => 不注入', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.affixLootEntries.total, 100);
  assert.strictEqual(e.affixLootEntries.dimensionless, 0);
  assert.strictEqual(e.affixLootEntries.pocketCandidates, 0);
  assert.strictEqual(e.analysis.affixItem.injectsInPocket, false);
});

test('反例：空维度集合匹配任意维度（核心宝石在口袋可用）', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.gems.pocketCandidates, 13);
  assert.strictEqual(A.dimMatches([], 'dimdoors:dungeon_pockets'), true);
  assert.strictEqual(A.dimMatches(['minecraft:overworld'], 'dimdoors:dungeon_pockets'), false);
});

test('按表 vs 按物品：宝石/额外词缀按表一次，转换按物品', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.bytecode.gem.perTable, true);
  assert.strictEqual(e.bytecode.affixItem.perTable, true);
  assert.strictEqual(e.bytecode.convert.perItem, true);
});

test('玩家条件：宝石与额外词缀要求玩家，转换不要求', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.bytecode.gem.requiresPlayer, true);
  assert.strictEqual(e.bytecode.affixItem.requiresPlayer, true);
  assert.strictEqual(e.bytecode.convert.requiresPlayer, false);
});

test('可转换物品判定：工具/武器/护甲可转，食物/锭不可转', () => {
  assert.strictEqual(A.isCategorizable('minecraft:iron_pickaxe'), true);
  assert.strictEqual(A.isCategorizable('minecraft:bow'), true);
  assert.strictEqual(A.isCategorizable('minecraft:leather_chestplate'), true);
  assert.strictEqual(A.isCategorizable('minecraft:iron_ingot'), false);
  assert.strictEqual(A.isCategorizable('minecraft:map'), false);
  assert.strictEqual(A.isCategorizable('minecraft:golden_apple'), false);
});

test('反例：把锭/食物当可转换物会错误放大转换面', () => {
  assert.strictEqual(A.isCategorizable('minecraft:diamond'), false);
  assert.strictEqual(A.isCategorizable('minecraft:emerald'), false);
});

test('维度稀有度反例：口袋维度未列入 GEM_DIM_RARITIES / AFFIX_CONVERT_RARITIES => 无钳制（全稀有度）', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.analysis.pocketListedInGemRarities, false);
  assert.strictEqual(e.analysis.pocketListedInConvertRarities, false);
  assert.strictEqual(e.analysis.gem.pocketClamp, null);
  assert.strictEqual(e.analysis.convert.pocketClamp, null);
});

test('反例：单靠维度配置无法区分同一口袋维度内不同门级', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.analysis.tierDistinguishableByDimension, false);
  // 两个稀有度钳制表都只按维度键，不含门级键
  const convertKeys = Object.keys(e.configDefaults.convertRarities);
  const gemKeys = Object.keys(e.configDefaults.gemDimRarities);
  assert.ok(!convertKeys.some((k) => /iv|iii|tier|level/.test(k)));
  assert.ok(!gemKeys.some((k) => /iv|iii|tier|level/.test(k)));
});

test('修饰器顺序与每表一次：affix_conversion 先于 affix_loot/gems', { skip: !haveApo }, () => {
  const e = evidence();
  assert.deepStrictEqual(e.globalLootModifiers.order, ['apotheosis:affix_conversion', 'apotheosis:affix_loot', 'apotheosis:gems', 'apotheosis:affix_hook', 'apotheosis:warden_tendril']);
  assert.strictEqual(e.bytecode.forge.appliedOncePerTopLevelTable, true);
  assert.strictEqual(e.globalLootModifiers.replace, false);
});

test('WDA 箱全用 LootTable（无预装 Items）且引用原版子表', { skip: !haveApo }, () => {
  const e = evidence();
  const map = e.wdaTables.merchant_campsite['dungeons_arise:chests/merchant_campsite/merchant_campsite_map'];
  assert.ok(map.subTables.includes('minecraft:chests/village/village_weaponsmith'));
  assert.ok(map.categorizableItems.some((i) => /leather_(helmet|chestplate|leggings|boots)/.test(i)));
});

test('转换路径反例：.*blocks.* 先匹配 => 方块掉落表 0% 转换', { skip: !haveApo }, () => {
  const e = evidence();
  assert.strictEqual(e.analysis.convert.ruleForBlockDrop.regex, '.*blocks.*');
  assert.strictEqual(e.analysis.convert.ruleForBlockDrop.chance, 0);
});
