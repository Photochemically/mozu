'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { analyzeTable, resolveCountSpec, expectedRolls } = require('./loot-table.cjs');

function near(a, b, eps = 1e-9) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }

test('固定 rolls 直接条目：期望 = 权重占比 × rolls', () => {
  const tables = new Map([['t', { pools: [{ rolls: 2, entries: [
    { type: 'minecraft:item', name: 'minecraft:diamond', weight: 1 },
    { type: 'minecraft:item', name: 'minecraft:coal', weight: 3 },
  ] }] }]]);
  const r = analyzeTable(tables, 't');
  near(r.items.get('minecraft:diamond').expected, 2 * (1 / 4));
  near(r.items.get('minecraft:coal').expected, 2 * (3 / 4));
});

test('uniform rolls 与 set_count 期望取均值', () => {
  const tables = new Map([['t', { pools: [{ rolls: { min: 2, max: 4 }, entries: [
    { type: 'minecraft:item', name: 'minecraft:iron_ingot', weight: 1, functions: [{ function: 'minecraft:set_count', count: { min: 2, max: 6 } }] },
  ] }] }]]);
  const r = analyzeTable(tables, 't');
  // rolls 均值 3，count 均值 4，权重 1/1
  near(r.items.get('minecraft:iron_ingot').expected, 3 * 4);
});

test('嵌套 loot_table 期望传播', () => {
  const tables = new Map([
    ['parent', { pools: [{ rolls: 1, entries: [
      { type: 'minecraft:loot_table', name: 'child', weight: 1 },
      { type: 'minecraft:empty', weight: 3 },
    ] }] }],
    ['child', { pools: [{ rolls: 1, entries: [
      { type: 'minecraft:item', name: 'minecraft:diamond', weight: 1 },
    ] }] }],
  ]);
  const r = analyzeTable(tables, 'parent');
  near(r.items.get('minecraft:diamond').expected, (1 / 4) * 1);
});

test('random_chance 池条件按概率折减', () => {
  const tables = new Map([['t', { pools: [{ rolls: 1, conditions: [{ condition: 'minecraft:random_chance', chance: 0.5 }], entries: [
    { type: 'minecraft:item', name: 'minecraft:diamond' },
  ] }] }]]);
  const r = analyzeTable(tables, 't');
  near(r.items.get('minecraft:diamond').expected, 0.5);
  near(r.items.get('minecraft:diamond').atLeastOnce, 0.5);
});

test('empty 条目压低选中概率（SG 已知值 1.41%）', () => {
  const entries = [
    { type: 'minecraft:empty', weight: 20 },
    { type: 'minecraft:item', name: 'silentgear:crimson_iron_ingot', weight: 35 },
    { type: 'minecraft:item', name: 'silentgear:blaze_gold_nugget', weight: 35 },
    { type: 'minecraft:item', name: 'silentgear:blaze_gold_ingot', weight: 15 },
    { type: 'minecraft:item', name: 'silentgear:crimson_steel_ingot', weight: 1 },
  ];
  const tables = new Map([['sg', { pools: [{ rolls: { min: 1, max: 2 }, entries }] }]]);
  const r = analyzeTable(tables, 'sg');
  near(r.items.get('silentgear:crimson_steel_ingot').atLeastOnce, 1 - ((105 / 106) + (105 / 106) ** 2) / 2);
});

test('EL 强盗塔 1/38 进入神殿路径（已知值 0.0171%）', () => {
  const pyramidEntries = [{ type: 'minecraft:item', name: 'el:unholy_grail', weight: 1 }];
  let rem = 230;
  for (let i = 0; i < 16; i++) { const w = i === 15 ? rem : Math.floor(rem / (16 - i)); rem -= w; pyramidEntries.push({ type: 'minecraft:item', name: 'el:other_' + i, weight: w }); }
  const tables = new Map([
    ['bandit', { pools: [{ rolls: 1, entries: [
      { type: 'minecraft:empty', weight: 35 },
      { type: 'minecraft:loot_table', name: 'village1', weight: 1 },
      { type: 'minecraft:loot_table', name: 'village2', weight: 1 },
      { type: 'minecraft:loot_table', name: 'pyramid', weight: 1 },
    ] }] }],
    ['village1', { pools: [] }],
    ['village2', { pools: [] }],
    ['pyramid', { pools: [{ rolls: { min: 1, max: 2 }, entries: pyramidEntries }] }],
  ]);
  const r = analyzeTable(tables, 'bandit');
  near(r.items.get('el:unholy_grail').atLeastOnce, (1 - ((230 / 231) + (230 / 231) ** 2) / 2) / 38);
});

test('同一物品出现在两个池：期望相加，至少一次不重复计', () => {
  const tables = new Map([['t', { pools: [
    { rolls: 1, entries: [{ type: 'minecraft:item', name: 'minecraft:diamond' }] },
    { rolls: 1, entries: [{ type: 'minecraft:item', name: 'minecraft:diamond' }] },
  ] }]]);
  const r = analyzeTable(tables, 't');
  near(r.items.get('minecraft:diamond').expected, 2);
  near(r.items.get('minecraft:diamond').atLeastOnce, 1);
});

test('递归循环不失控并记录 cycles', () => {
  const tables = new Map([
    ['a', { pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'b' }] }] }],
    ['b', { pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'a' }] }] }],
  ]);
  const r = analyzeTable(tables, 'a');
  assert.ok(r.cycles.has('a') || r.cycles.has('b'));
});

test('缺失表记入 missing 而非崩溃', () => {
  const tables = new Map([['t', { pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', name: 'ghost' }] }] }]]);
  const r = analyzeTable(tables, 't');
  assert.ok(r.missing.has('ghost'));
});

test('非法数量规格记入 warnings', () => {
  const tables = new Map([['t', { pools: [{ rolls: { type: 'minecraft:weird', a: 1 }, entries: [{ type: 'minecraft:item', name: 'minecraft:diamond' }] }] }]]);
  const r = analyzeTable(tables, 't');
  assert.ok(r.warnings.length > 0);
});

test('resolveCountSpec 处理固定/均匀/二项', () => {
  near(resolveCountSpec(3).expected, 3);
  near(resolveCountSpec({ min: 1, max: 3 }).expected, 2);
  near(resolveCountSpec({ type: 'minecraft:uniform', min: 2, max: 6 }).expected, 4);
  near(resolveCountSpec({ type: 'minecraft:binomial', n: 4, p: 0.5 }).expected, 2);
  near(expectedRolls({ rolls: { min: 1, max: 2 } }), 1.5);
});

test('EL 负下限 rolls：非正不抽（[-12,1] → 1/14 抽一次）', () => {
  const spec = resolveCountSpec({ min: -12, max: 1 });
  near(spec.expected, 1 / 14);
  near(spec.pmf.get(0), 13 / 14);
  near(spec.pmf.get(1), 1 / 14);
  const tables = new Map([['t', { pools: [{ rolls: { min: -12, max: 1 }, entries: [{ type: 'minecraft:item', name: 'x:a' }] }] }]]);
  const r = analyzeTable(tables, 't');
  near(r.items.get('x:a').expected, 1 / 14);
  near(r.items.get('x:a').atLeastOnce, 1 / 14);
});

test('DD 省略 minecraft: 前缀的类型与函数名', () => {
  const tables = new Map([['t', { pools: [{ rolls: { min: 2, max: 2 }, entries: [
    { type: 'item', name: 'minecraft:diamond', weight: 4, functions: [{ function: 'set_count', count: { min: 1, max: 2 } }] },
    { type: 'empty', name: 'minecraft:air', weight: 6 },
  ] }] }]]);
  const r = analyzeTable(tables, 't');
  near(r.items.get('minecraft:diamond').expected, 2 * (4 / 10) * 1.5);
});
