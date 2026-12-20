'use strict';
// B4 替代方案与兼容性审查回归：只读复算 + 边界样本 + 分级矩阵与安全断言。
// 运行（仓库根目录）：node --test work/l13/loot-material-substitution-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, CATALOG, MATERIAL_BLOCKS, TIER_SKIP, BASIC_METALS, TIER_CEILING,
  keepFraction, keepFractionFor, classify, recipeIO, lootDrops, verifySubstitute,
  scanBlocks, classifyPreloaded, pinnedJar, loadRecipes, reverseIndex,
} = require('./audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'substitution audit drift; re-run with --write');
});

test('候选 100 个材料方块，逐类与 8 座建筑分布一致', () => {
  const r = compute();
  const sum = Object.values(r.positionsByBlock).reduce((a, b) => a + b, 0);
  assert.equal(sum, 100);
  assert.deepEqual(r.positionsByBlock['minecraft:netherite_block'], 3);
  assert.deepEqual(r.positionsByBlock['minecraft:ancient_debris'], 14);
  assert.deepEqual(r.positionsByBlock['minecraft:diamond_block'], 17);
  assert.deepEqual(r.positionsByBlock['minecraft:deepslate_diamond_ore'], 9);
  assert.deepEqual(r.positionsByBlock['minecraft:gold_block'], 38);
  assert.deepEqual(r.positionsByBuilding['shiraz_palace'], 53);
  assert.deepEqual(r.positionsByBuilding['mechanical_nest'], 19);
});

test('与合并审计的 100 个位置逐块一致', () => {
  const merged = JSON.parse(fs.readFileSync(path.join(__dirname, '../loot-static-sources-review/results.json'), 'utf8'));
  assert.equal(merged.recoverableBlocks.length, 100);
  const mine = new Set(compute().positionsByBlock && []);
  const theirs = new Set(merged.recoverableBlocks.map((p) => JSON.stringify([p.folder, p.template, p.block, p.pos])));
  const wda = pinnedJar('wda');
  const candidates = new Set(compute().candidates);
  const scan = scanBlocks(wda, candidates);
  const mineKeys = new Set(scan.map((p) => JSON.stringify([p.folder, p.template, p.block, p.pos])));
  assert.deepEqual([...mineKeys].sort(), [...theirs].sort());
  assert.equal(mine.size, 0); // 上一行已用 Set 精确比较
});

test('分级矩阵：apex 零直出、钻石对齐 late 成长组、bulk 不设上限', () => {
  assert.deepEqual(TIER_CEILING.apex, [0, 0, 0.01, 0.05, 0.12]);
  assert.deepEqual(TIER_CEILING.growth, [0, 0, 0.20, 0.35, 0.55]);
  assert.deepEqual(keepFractionFor('minecraft:netherite_block', 1), 0);
  assert.deepEqual(keepFractionFor('minecraft:netherite_block', 5), 0.12);
  assert.deepEqual(keepFractionFor('minecraft:diamond_block', 1), 0);
  assert.deepEqual(keepFractionFor('minecraft:diamond_block', 5), 0.55);
  assert.deepEqual(keepFractionFor('minecraft:gold_block', 1), 1); // bulk 不设上限
  assert.deepEqual(keepFractionFor('minecraft:raw_iron_block', 5), 1);
  const r = compute();
  assert.deepEqual(r.keepRatios, { tier1: 0.57, tier2: 0.57, tier3: 0.6237, tier4: 0.6695, tier5: 0.7334 });
});

test('所有替代方块安全：已注册、掉落低价值、不加工成越级', () => {
  const r = compute();
  const client = pinnedJar('client');
  const byInput = reverseIndex(loadRecipes());
  for (const [block, meta] of Object.entries(CATALOG)) {
    assert(meta.substitutes.length >= 2, block + ' needs alternatives');
    for (const s of meta.substitutes) {
      const v = verifySubstitute(client, byInput, s);
      assert(v.registered, 'unregistered substitute ' + s);
      assert(v.dropSafe, 'high-value drop for ' + s + ': ' + JSON.stringify(v.drops));
      assert(v.processableToTierSkip.length === 0, 'tier-skip processing for ' + s);
      assert(v.safe, 'unsafe substitute ' + s);
    }
  }
});

test('tuff 是唯一会加工成基础金属的候选（次要提示，非越级）', () => {
  const r = compute();
  const tuff = r.catalog['minecraft:ancient_debris'].substitutes.find((s) => s.drops && s.drops[0] === 'minecraft:tuff');
  assert(tuff);
  assert(tuff.safe);
  assert(tuff.processableToTierSkip.length === 0);
  assert(tuff.processableToBasic.includes('minecraft:gold_nugget'));
  // 除 tuff 外，其余替代方块都不产出基础金属。
  for (const meta of Object.values(r.catalog)) {
    for (const s of meta.substitutes) {
      if (s.drops && s.drops[0] !== 'minecraft:tuff')
        assert.equal(s.processableToBasic.length, 0, s.drops[0] + ' unexpectedly produces basic metals');
    }
  }
});

test('六处预装分类：4 展示 + 2 机关，机关不清空不改动', () => {
  const pre = classifyPreloaded();
  assert.equal(pre.length, 6);
  const hoppers = pre.filter((p) => p.kind === 'hopper');
  assert.equal(hoppers.length, 2);
  for (const h of hoppers) {
    assert.equal(h.role, 'mechanism');
    assert.match(h.note, /不清空漏斗、不改机关/);
  }
  const display = pre.filter((p) => p.role === 'display');
  assert.equal(display.length, 4);
  assert(display.some((d) => d.item === 'minecraft:netherite_hoe' && d.class === 'apex'));
  assert(display.some((d) => d.item === 'minecraft:enchanted_golden_apple' && d.class === 'artifact'));
  assert(display.some((d) => d.item === 'minecraft:diamond_helmet' && d.class === 'gear'));
});

test('规则约束：保留五级地图、玩家建造挖掘、不整栋禁止破坏', () => {
  const r = compute();
  assert.match(r.notes.rule, /五级均可出现/);
  assert.match(r.notes.rule, /建造与挖掘/);
  assert.match(r.notes.rule, /不整栋禁止破坏/);
  for (const c of r.candidates) assert.equal(typeof c, 'string');
  assert.equal(r.candidates.length, 29);
});

test('classify 与 recipeIO 边界', () => {
  assert.equal(classify('minecraft:netherite_block'), 'apex');
  assert.equal(classify('minecraft:diamond_block'), 'bulk');
  assert.equal(classify('minecraft:cyan_concrete'), 'unknown');
  assert.equal(classify('not_a_valid_id'), 'invalid');
  const io = recipeIO({
    type: 'minecraft:crafting_shapeless',
    ingredients: [{ item: 'minecraft:stone' }, { tag: 'forge:gems' }],
    result: { item: 'minecraft:smooth_stone' },
  });
  assert(io.inputs.has('minecraft:stone'));
  assert(!io.inputs.has('forge:gems'));
  assert(io.outputs.has('minecraft:smooth_stone'));
});

test('lootDrops 处理 alternatives：深层钻石矿掉落含钻石（越级），替代深板岩仅掉低价值', () => {
  const client = pinnedJar('client');
  const ore = JSON.parse(client.read('data/minecraft/loot_tables/blocks/deepslate_diamond_ore.json'));
  const oreDrops = [...lootDrops(ore)];
  assert(oreDrops.includes('minecraft:diamond'));
  assert(TIER_SKIP.has('minecraft:diamond'));
  const deepslate = JSON.parse(client.read('data/minecraft/loot_tables/blocks/deepslate.json'));
  const deepslateDrops = [...lootDrops(deepslate)];
  assert(deepslateDrops.length > 0);
  assert(deepslateDrops.every((d) => !TIER_SKIP.has(d) && !BASIC_METALS.has(d)));
});
