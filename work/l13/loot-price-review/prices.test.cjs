'use strict';
// B4 未定价物品候选单价 · 自动化回归。
// 覆盖：漏项、重复 ID、与既有价格冲突、null 值、复算一致性、来源/期望/概率保留。
const test = require('node:test');
const assert = require('node:assert/strict');

const { extract, decisions, existingPrices, generate } = require('./prices.cjs');
const prices = require('./prices.json');

const EXTERNAL_COUNTS = {
  nether_bastion_treasure: 10,
  overworld_mineshaft: 6,
  overworld_stronghold_library: 1,
};
const ARROW_IDS = [
  'silentgear:arrow',
  'apotheosis:obsidian_arrow',
  'apotheosis:broadhead_arrow',
  'apotheosis:explosive_arrow',
  'apotheosis:iron_mining_arrow',
  'apotheosis:diamond_mining_arrow',
];

test('提取覆盖 23 项：堡垒 10 + 矿井 6 + 图书馆 1 + 地牢 6 箭', () => {
  const rows = extract();
  assert.equal(rows.length, 23);
  const byId = new Map(rows.map(r => [r.id, r]));
  assert.equal(byId.size, 23, 'no duplicate ids');
  const kindCount = {};
  for (const r of rows) kindCount[r.kind] = (kindCount[r.kind] || 0) + 1;
  assert.equal(kindCount.external, 17);
  assert.equal(kindCount.arrow, 6);
  for (const id of ARROW_IDS) assert(byId.has(id), 'missing arrow ' + id);
});

test('外部来源保留来源表、期望件数与概率（抽样核对）', () => {
  const byId = new Map(extract().map(r => [r.id, r]));
  const netherite = byId.get('minecraft:netherite_ingot');
  assert.equal(netherite.source, 'minecraft:chests/bastion_treasure');
  assert(Math.abs(netherite.expected - 0.45) < 1e-9);
  assert(Math.abs(netherite.atLeastOnce - 0.385875) < 1e-9);
  const torch = byId.get('minecraft:torch');
  assert.equal(torch.source, 'minecraft:chests/abandoned_mineshaft');
  assert(Math.abs(torch.expected - 7.65) < 1e-9);
  assert(Math.abs(torch.atLeastOnce - 0.657) < 1e-9);
  const eye = byId.get('minecraft:eye_armor_trim_smithing_template');
  assert.equal(eye.source, 'minecraft:chests/stronghold_library');
});

test('无重复 ID 且无与既有 158+99 项价格冲突', () => {
  const rows = extract();
  const existing = existingPrices();
  assert.equal(existing.size >= 158 + 99, true, 'existing price set should cover 158+99');
  for (const r of rows) assert(!existing.has(r.id), 'conflict with existing price: ' + r.id);
  const keys = Object.keys(prices.items);
  assert.equal(new Set(keys).size, keys.length, 'prices.json has no duplicate keys');
});

test('value 为有限非负数或 null，且每条都有 reason 与 sources', () => {
  for (const [id, d] of Object.entries(prices.items)) {
    assert(d.value === null || (Number.isFinite(d.value) && d.value >= 0), 'bad value ' + id);
    assert(typeof d.reason === 'string' && d.reason.length > 0, 'missing reason ' + id);
    assert(Array.isArray(d.sources) && d.sources.length > 0, 'missing sources ' + id);
  }
});

test('null 值必须有明确“无依据”理由（本批 23 项均有配方/用途依据，不应出现零价伪装）', () => {
  for (const [id, d] of Object.entries(prices.items)) {
    assert.notEqual(d.value, 0, id + ' should not be zero (must be null if no basis)');
    if (d.value === null) assert(/无|依据|未知|待定/.test(d.reason), id + ' null needs reason');
  }
});

test('复算一致性：generate() 与 prices.json 逐字段一致', () => {
  assert.deepEqual(generate(), prices);
  assert.equal(prices.schema, 1);
});

test('决策表与提取集一一对应，无多余或缺失决策', () => {
  const dec = decisions();
  const ids = new Set(extract().map(r => r.id));
  const decIds = new Set(Object.keys(dec));
  for (const id of ids) assert(decIds.has(id), 'missing decision ' + id);
  for (const id of decIds) assert(ids.has(id), 'extra decision ' + id);
});

test('下界合金链与深红钢粉的加工关系一致', () => {
  const g = prices.items;
  // 4 残骸/碎片 + 4 金锭(可再生) → 1 锭；非再生瓶颈 = 4 × 10 = 40。
  assert.equal(g['minecraft:netherite_ingot'].value, 40);
  assert.equal(g['minecraft:netherite_scrap'].value, 10);
  assert.equal(g['minecraft:ancient_debris'].value, 10);
  // 深红钢粉与锭同档（1:1 锤击）。
  assert.equal(g['silentgear:crimson_steel_dust'].value, 20);
});
