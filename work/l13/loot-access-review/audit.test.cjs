'use strict';
// B4 战利品自动化访问与双箱首开审查 · 回归测试。
// 缺原件/字节码对不上会直接抛错失败，不跳过。
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const A = require('./audit.cjs');
const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');

function api() { return inspect(A.mcJar(), Object.values(A.MC)); }

test('字节码：五个访问方法以 null 玩家解包，createMenu 以玩家解包', () => {
  const a = api();
  const v = A.verifyVanilla(a);
  assert.deepEqual(v.nullUnpack, { isEmpty: true, getItem: true, removeItem: true, removeItemNoUpdate: true, setItem: true });
  assert.equal(v.playerUnpack, 'm_7208_ (createMenu)');
  assert.equal(v.fillTarget, 'LootTable.m_287188_');
});

test('字节码：容量查询 getContainerSize 不解包', () => {
  const a = api();
  assert.equal(a.count(A.MC.chestEntity, 'm_6643_', 'm_59640_'), 0);
});

test('字节码：漏斗与双箱组合器存在', () => {
  const a = api();
  const acc = A.verifyAccess(a);
  assert.ok(acc.hopperRefs >= 2, '漏斗应引用 unpackLootTable');
  assert.ok(acc.doubleChestCombinerRefs >= 1, 'ChestBlock 应使用 DoubleBlockCombiner');
});

test('字节码：神化宝石修饰器依赖 findPlayer', () => {
  const gem = A.verifyGemModifier(A.apotheosisJar());
  assert.equal(gem.doApplyHasFindPlayer, true);
  assert.equal(gem.returnsOnNoPlayer, true);
});

test('访问矩阵：自动化路径触发填充且无玩家上下文，容量查询不触发', () => {
  const matrix = A.accessMatrix();
  const hopper = matrix.find(m => m.access === '漏斗抽取');
  const cap = matrix.find(m => m.access === '容量查询 getContainerSize');
  assert.equal(hopper.fillsFirstOpen, true);
  assert.equal(hopper.playerContext, '否');
  assert.equal(cap.fillsFirstOpen, false);
});

test('注入点：TechSupplyFillMixin 挂在 LootTable.fill，GemAppendMixin 挂在 GemLootModifier', () => {
  const inj = A.injectionPoints();
  assert.ok(inj.techSupplyFill.target.includes('LootTable'));
  assert.ok(inj.techSupplyFill.injections.length === 2);
  assert.ok(inj.gemAppend.target.includes('GemLootModifier'));
  assert.ok(inj.gemFillGuards.includes('!saved.contains("LootTable")（表未展开）'));
  assert.ok(inj.gemFillGuards.includes('level.getBlockEntity(pos) == box'));
});

test('风险清单：包含自动化空运气、双箱半箱、宝石玩家门控', () => {
  const a = api();
  const risks = A.assess(A.verifyVanilla(a), A.verifyAccess(a), A.verifyGemModifier(A.apotheosisJar()), A.injectionPoints());
  const ids = risks.map(r => r.id);
  assert.ok(ids.includes('automation-null-luck'));
  assert.ok(ids.includes('double-chest-per-half'));
  assert.ok(ids.includes('gem-player-gated'));
});

test('结果复算：只读模式与已提交 results.json 一致', () => {
  const result = A.main({ write: false });
  const committed = JSON.parse(fs.readFileSync(path.join(__dirname, 'results.json'), 'utf8'));
  assert.deepEqual(result, committed, '审计结果漂移，--write 重建');
});

test('缺原件失败：不存在的 SRG jar 抛错（不跳过）', () => {
  assert.throws(() => inspect('C:/nonexistent-mc.jar', Object.values(A.MC)), /Missing|ENOENT|spawn|Error/);
});
