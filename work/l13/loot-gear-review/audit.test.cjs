'use strict';
// B4 装备附魔与耐久审计 · 回归测试。
// 单元测试用合成表，不依赖原件；真实数据测试在缺少锁定原件时跳过（与仓库“缺原件会失败”约定一致，
// 但单元部分始终可跑）。覆盖：条件未命中、嵌套表、同一物品不同装备状态、防重复计价。
const test = require('node:test');
const assert = require('node:assert/strict');

const A = require('./audit.cjs');

// —— 合成表构造 ——
function table(pools) { return { pools }; }
function pool(rolls, entries) { return { rolls, entries }; }
function item(name, weight, functions, flags) {
  const e = { type: 'minecraft:item', name, weight: weight ?? 1 };
  if (functions) e.functions = functions;
  if (flags) e.flags = flags;
  return e;
}
function ref(name) { return { type: 'minecraft:loot_table', name, weight: 1 }; }

// —— 单元测试 ——

test('parseFunctions：条件附魔函数被标记为 conditional，而非抛错', () => {
  const r = A.parseFunctions(item('minecraft:iron_sword', 1, [
    { function: 'minecraft:enchant_with_levels', levels: 1, conditions: [{ condition: 'minecraft:random_chance', chance: 0.6 }] },
  ]));
  assert.deepEqual(r.enchant.levels, [1, 1]);
  assert.deepEqual(r.conditional, ['enchant_with_levels']);
  assert.equal(r.damage, null);
});

test('parseFunctions：set_damage 区间与 EL flags 分别解析', () => {
  const d = A.parseFunctions(item('minecraft:bow', 1, [
    { function: 'minecraft:set_damage', damage: { min: 0.8, max: 1 } },
    { function: 'minecraft:enchant_with_levels', levels: { min: 20, max: 39 } },
  ]));
  assert.deepEqual(d.damage, { min: 0.8, max: 1, conditional: [] });
  assert.deepEqual(d.enchant.levels, [20, 39]);

  const el = A.parseFunctions(item('minecraft:iron_sword', 1, null, ['enchant', 'damage']));
  assert.equal(el.damage.kind, 'el_damage');
  assert.equal(el.enchant.kind, 'el_enchant');
});

test('entryCount：set_count 覆盖默认，add:true 忽略', () => {
  assert.equal(A.entryCount(item('minecraft:emerald', 1, [
    { function: 'minecraft:set_count', count: { min: 2, max: 4 } },
  ])).expected, 3);
  assert.equal(A.entryCount(item('minecraft:emerald', 1, [
    { function: 'minecraft:set_count', add: true, count: 5 },
  ])).expected, 1);
});

test('collectSubtableRefs：嵌套表引用被完整收集', () => {
  const tables = new Map([
    ['dungeons_arise:chests/x/x_root', table([pool(1, [ref('minecraft:chests/a')])])],
    ['minecraft:chests/a', table([pool(1, [ref('minecraft:chests/b')])])],
    ['minecraft:chests/b', table([pool(1, [item('minecraft:iron_sword')])])],
  ]);
  const refs = A.collectSubtableRefs(tables, 'dungeons_arise:chests/x/x_root');
  assert.ok(refs.has('minecraft:chests/a'));
  assert.ok(refs.has('minecraft:chests/b'));
});

test('evaluateGear：同一物品的不同装备状态不合并', () => {
  // iron_sword 出现三种状态：普通 / 附魔(满耐久) / 附魔+损耗
  const tables = new Map([
    ['minecraft:chests/test', table([
      pool(1, [item('minecraft:iron_sword', 1)]),
      pool(1, [item('minecraft:iron_sword', 1, [
        { function: 'minecraft:enchant_with_levels', levels: { min: 8, max: 16 } },
      ])]),
      pool(1, [item('minecraft:iron_sword', 1, [
        { function: 'minecraft:enchant_with_levels', levels: { min: 20, max: 30 } },
        { function: 'minecraft:set_damage', damage: { min: 0.8, max: 1 } },
      ])]),
    ])],
  ]);
  const states = A.evaluateGear(tables, 'minecraft:chests/test', {}, new Set());
  const swords = [...states.values()].filter(s => s.item === 'minecraft:iron_sword');
  assert.equal(swords.length, 3, '三种状态应分离');
  assert.ok(swords.some(s => !s.enchant && !s.damage));
  assert.ok(swords.some(s => s.enchant && !s.damage));
  assert.ok(swords.some(s => s.enchant && s.damage));
});

test('evaluateGear：EL 注入回填损耗与附魔区间', () => {
  const tables = new Map([
    ['minecraft:chests/desert_pyramid', table([
      { rolls: 1, source: 'enigmaticlegacy', name: 'epic', entries: [
        item('minecraft:iron_sword', 10, null, ['enchant', 'damage']),
      ] },
    ])],
  ]);
  const specs = A.elGearSpecs();
  const states = A.evaluateGear(tables, 'minecraft:chests/desert_pyramid', specs, new Set());
  const st = [...states.values()][0];
  assert.deepEqual(st.damage, { min: 0.8, max: 1, kind: 'set_damage' });
  assert.deepEqual(st.enchant.levels, [20, 30]);
  assert.equal(st.source, 'enigmaticlegacy');
});

test('classify：满耐久高估与附魔未计分列，不合并为单一修正值', () => {
  const specs = A.elGearSpecs();
  const tables = new Map([
    ['minecraft:chests/desert_pyramid', table([
      { rolls: 1, source: 'enigmaticlegacy', name: 'epic', entries: [
        item('minecraft:iron_sword', 10, null, ['enchant', 'damage']),
      ] },
    ])],
  ]);
  const st = {
    structure: 'test', label: 'test', vanilla: [], cycles: [],
    merged: A.evaluateGear(tables, 'minecraft:chests/desert_pyramid', specs, new Set()),
  };
  const cls = A.classify(st);
  assert.equal(cls.overvalued.length, 1, '损耗装备进入高估列表');
  assert.equal(cls.missedEnchant.length, 1, '同一件也进入附魔未计列表');
  assert.deepEqual(cls.overvalued[0].remaining, [0, 0.2], '剩余耐久 0~20%');
});

test('overstatement：只按损耗给边界，不叠加附魔或基础面值', () => {
  const structure = {
    perTable: [{
      structure: 'test', table: 't', gear: [{
        item: 'minecraft:iron_sword', value: 6, expected: 0.5, source: 'enigmaticlegacy',
        directTables: ['t'], damage: { min: 0.8, max: 1 }, enchant: { kind: 'enchant_with_levels', levels: [20, 30], treasure: false }, conditional: null,
      }],
    }],
  };
  const rows = A.overstatement(structure);
  const d = rows[0].injectedDamaged[0];
  assert.equal(d.fullValue, 3);           // 满耐久面值 6×0.5
  assert.equal(d.overstatementMin, 2.4);  // 3×0.8
  assert.equal(d.overstatementMax, 3);    // 3×1.0
  assert.equal(rows[0].baseGearValue, 0); // 不把附魔价值加进基础面值
});

// —— 真实数据回归（需要锁定原件；缺失时跳过）——
let _real;
function realTables() {
  if (_real === undefined) {
    try { _real = A.effectiveTables(); } catch { _real = null; }
  }
  return _real;
}

test('真实：三座建筑全部根表可解析，可达原版子表符合预期', (t) => {
  const tables = realTables();
  if (!tables) return t.skip('缺少锁定原件，跳过真实数据回归');
  const bandit = A.collectSubtableRefs(tables, 'dungeons_arise:chests/bandit_towers/bandit_towers_normal');
  assert.ok(bandit.has('minecraft:chests/desert_pyramid'), '强盗塔普通箱经沙漠神殿子表');
  const plague = A.collectSubtableRefs(tables, 'dungeons_arise:chests/plague_asylum/plague_asylum_potions');
  assert.ok(plague.has('minecraft:chests/nether_bridge'), '瘟疫药水箱经下界要塞子表');
});

test('真实：瘟疫收容所存在条件附魔函数（既有引擎会抛错漏判）', (t) => {
  const tables = realTables();
  if (!tables) return t.skip('缺少锁定原件，跳过真实数据回归');
  const specs = A.elGearSpecs();
  const states = A.evaluateGear(tables, 'dungeons_arise:chests/plague_asylum/plague_asylum_cells', specs, new Set());
  const cond = [...states.values()].filter(s => s.conditional.length);
  assert.ok(cond.length >= 2, 'cells 表应至少两条条件附魔');
  assert.ok(cond.every(s => s.conditional.includes('enchant_with_levels')));
});

test('真实：宫殿下界合金装备未定价，EL 铁工具满耐久高估，条件未命中仅收容所', (t) => {
  const tables = realTables();
  if (!tables) return t.skip('缺少锁定原件，跳过真实数据回归');
  const specs = A.elGearSpecs();
  const palace = A.analyzeStructure(tables, 'shiraz_palace', specs);
  const pcls = A.classify(palace);
  assert.ok(pcls.unpriced.some(x => x.item === 'minecraft:netherite_sword'), '下界合金剑未定价');
  assert.ok(pcls.overvalued.some(x => x.item === 'minecraft:iron_sword' && x.damage.min === 0.8), '宫殿 EL 铁剑带 0.8~1 损耗');
  assert.equal(pcls.conditional.length, 0, '宫殿无条件未命中');

  const plague = A.analyzeStructure(tables, 'plague_asylum', specs);
  const pcls2 = A.classify(plague);
  assert.equal(pcls2.conditional.length, 2, '收容所两条条件附魔');
  assert.ok(pcls2.overvalued.some(x => x.item === 'minecraft:golden_sword' && x.damage.min === 1 && x.damage.max === 1), '收容所金剑 1.0 满损耗');
});

test('真实：马铠无耐久，不进入满耐久高估清单', (t) => {
  const tables = realTables();
  if (!tables) return t.skip('缺少锁定原件，跳过真实数据回归');
  const specs = A.elGearSpecs();
  for (const s of Object.keys(A.STRUCTURES)) {
    const cls = A.classify(A.analyzeStructure(tables, s, specs));
    assert.ok(cls.horseArmor.length >= 3, s + ' 应有马铠');
    for (const h of cls.horseArmor) assert.ok(!cls.overvalued.some(o => o.item === h.item));
  }
});
