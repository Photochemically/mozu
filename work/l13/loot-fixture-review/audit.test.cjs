'use strict';
// B4 展示架与机关本体回收审查回归：只读复算 + 反例边界 + 分类断言。
// 运行（仓库根目录）：node --test work/l13/loot-fixture-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, pinnedJar, files, pins, FIXTURE_BLOCKS, FIXTURE_ENTITIES, NON_BODY_BLOCKS,
  RELATED_CONVERTIBLE, BASE_VALUE, blockDrop, recipeIngredients, valueOf, loadRecipes,
  loadItemTags, scanTemplates, loadPools,
} = require('./audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'audit drift; re-run with --write');
});

test('原件指纹：缺原件或指纹漂移显式失败', () => {
  assert.ok(fs.existsSync(files.wda), 'missing WDA fixture');
  assert.ok(fs.existsSync(files.client), 'missing client fixture');
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  assert.equal(wda.sha256, pins.wda);
  assert.equal(client.sha256, pins.client);
});

test('十类本体齐全：7 方块 + 3 实体；红石块单独列为可拆解对照', () => {
  assert.equal(FIXTURE_BLOCKS.size, 7);
  assert.equal(FIXTURE_ENTITIES.size, 3);
  assert(FIXTURE_BLOCKS.has('minecraft:hopper'));
  assert(FIXTURE_BLOCKS.has('minecraft:observer'));
  assert(FIXTURE_ENTITIES.has('minecraft:item_frame'));
  assert(FIXTURE_ENTITIES.has('minecraft:glow_item_frame'));
  assert(FIXTURE_ENTITIES.has('minecraft:armor_stand'));
  assert(RELATED_CONVERTIBLE.has('minecraft:redstone_block'));
  // 材料方块不属于“本体”审查范围（已由材料替代审查结算）。
  assert(!FIXTURE_BLOCKS.has('minecraft:iron_block'));
  assert(!FIXTURE_BLOCKS.has('minecraft:gold_block'));
});

test('方块掉落表：本体自掉落；活塞头/移动活塞无掉落表（非独立本体）', () => {
  const client = pinnedJar('client');
  for (const id of FIXTURE_BLOCKS) {
    const drop = blockDrop(client, id);
    assert(drop.hasTable, id + ' missing loot table');
    assert(drop.drops.includes(id), id + ' does not drop itself');
  }
  for (const id of NON_BODY_BLOCKS) {
    const drop = blockDrop(client, id);
    assert.equal(drop.hasTable, false, id + ' should have no loot table');
  }
});

test('有效工具：镐类本体需镐，比较器徒手即掉', () => {
  const r = compute();
  assert.equal(r.fixtures['minecraft:hopper'].mineable, 'pickaxe');
  assert.equal(r.fixtures['minecraft:observer'].mineable, 'pickaxe');
  assert.equal(r.fixtures['minecraft:comparator'].mineable, null);
  assert.equal(r.fixtures['minecraft:comparator'].validTool, '无需工具（徒手即掉）');
});

test('分类：十类本体均不可逆拆解（只能节省制作成本）', () => {
  const r = compute();
  for (const id of [...FIXTURE_BLOCKS, ...FIXTURE_ENTITIES]) {
    assert.equal(r.fixtures[id].dropsSelf, true, id + ' should drop itself');
    assert.equal(r.fixtures[id].disassemblable, false, id + ' should not be disassemblable');
  }
});

test('估值：基础材料值取自 values.json，不可倒算成必得回收物', () => {
  assert.equal(BASE_VALUE['minecraft:iron_ingot'], 4);
  assert.equal(BASE_VALUE['minecraft:redstone'], 3);
  assert.equal(BASE_VALUE['minecraft:quartz'], 2);
  const r = compute();
  // 这些是本体的“合成成本估值”，不是“回收到的原料”。本体不可拆回原料。
  assert.equal(r.fixtures['minecraft:hopper'].baseValue, 20);      // 5 铁锭 + 箱
  assert.equal(r.fixtures['minecraft:dispenser'].baseValue, 9);    // 弓(3 线) + 红石
  assert.equal(r.fixtures['minecraft:dropper'].baseValue, 3);      // 红石
  assert.equal(r.fixtures['minecraft:piston'].baseValue, 7);       // 铁 + 红石
  assert.equal(r.fixtures['minecraft:sticky_piston'].baseValue, 9); // 活塞 + 黏液
  assert.equal(r.fixtures['minecraft:comparator'].baseValue, 11);  // 3 红石火把 + 石英
  assert.equal(r.fixtures['minecraft:observer'].baseValue, 8);     // 2 红石 + 石英
  assert.equal(r.fixtures['minecraft:item_frame'].baseValue, 1);   // 皮革
  assert.equal(r.fixtures['minecraft:armor_stand'].baseValue, 0);  // 木棍 + 石台阶
  assert.equal(r.fixtures['minecraft:glow_item_frame'].baseValue, null); // 荧光墨囊未定价
});

test('配方估值递归：弓→线、红石火把→红石，未知原料向上传播 null', () => {
  const client = pinnedJar('client');
  const recipes = loadRecipes(client);
  const tags = loadItemTags(client);
  assert.equal(valueOf('minecraft:bow', recipes, tags), 6);
  assert.equal(valueOf('minecraft:redstone_torch', recipes, tags), 3);
  assert.equal(valueOf('minecraft:chest', recipes, tags), 0);
  assert.equal(valueOf('minecraft:glow_ink_sac', recipes, tags), null);
});

test('反例：空槽盔甲架的 {} 槽位不算已装备', () => {
  const { archive, readNbt } = require('../audit-lib.cjs');
  const wda = pinnedJar('wda');
  const raw = readNbt(wda.read('data/dungeons_arise/structures/aviary/aviary_part_4.nbt'));
  const stands = (raw.entities || []).filter((e) => e.nbt?.id === 'minecraft:armor_stand');
  assert.equal(stands.length, 8);
  const r = compute();
  // 聚合后的展示实体按 folder|type 计数；空槽盔甲架不应出现在展示实体名单。
  assert.equal(r.doubleCount.displayEntities['aviary|minecraft:armor_stand'], undefined,
    'empty {} slots must not count as equipped');
});

test('反例：无固定/无敌的展示框与盔甲架仍可掉落', () => {
  const r = compute();
  for (const [type, f] of Object.entries(r.entityFlags)) {
    assert.equal(f.fixed, 0, type + ' should have no Fixed frames');
    assert.equal(f.invulnerable, 0, type + ' should have no Invulnerable');
    assert.equal(f.marker, 0, type + ' should have no Marker stands');
  }
  // 隐形框只是外观，不阻止掉落：机械巢穴与浴场有大量隐形框。
  assert(r.entityFlags['minecraft:item_frame'].invisible > 0);
});

test('互斥拼片不得直接相加：机械巢穴 crossing 组与 start 组', () => {
  const r = compute();
  const crossing = r.mutuallyExclusivePools.find((p) => /mechanical_nest_crossing$/.test(p.pool));
  assert(crossing, 'mechanical_nest_crossing pool missing');
  for (const alt of ['crossing_6', 'crossing_7', 'crossing_8', 'crossing_9']) {
    assert(crossing.alternatives.some((a) => a.endsWith('/mechanical_nest_' + alt)), alt + ' should be an alternative');
  }
  // start_0 在单元素池中（固定起始件），不列入互斥组。
  const start = r.mutuallyExclusivePools.find((p) => /mechanical_nest_start$/.test(p.pool));
  assert.equal(start, undefined, 'single-element start pool must not be marked mutually exclusive');
});

test('候选/引用/非候选区分：keep_kayra 与 aviary 非候选、无引用路径', () => {
  const r = compute();
  const keep = r.byPiece.find((p) => p.folder === 'keep_kayra');
  assert(keep && !keep.candidate && !keep.linked);
  const aviary = r.byPiece.find((p) => p.folder === 'aviary');
  assert(aviary && !aviary.candidate && !aviary.linked);
  const nest = r.byPiece.find((p) => p.folder === 'mechanical_nest');
  assert(nest && nest.candidate && nest.linked);
});

test('重复计价边界：预装漏斗本体与内装钻石分属两个维度', () => {
  const r = compute();
  const windmill = r.doubleCount.preloadedContainers.find((c) =>
    c.folder === 'illager_windmill' && c.type === 'minecraft:hopper');
  assert(windmill, 'windmill preloaded hopper should be flagged');
  // 本体估值是 5 铁锭的“合成成本”，不是把漏斗当 5 铁锭必得。
  assert.equal(r.fixtures['minecraft:hopper'].baseValue, 20);
  assert.equal(r.fixtures['minecraft:hopper'].disassemblable, false);
});

test('覆盖：819 模板、29 候选、624 引用、63 活塞头排除', () => {
  const r = compute();
  assert.equal(r.coverage.allTemplates, 819);
  assert.equal(r.coverage.candidateFolders, 29);
  assert.equal(r.coverage.candidateTemplates, 631);
  assert.equal(r.coverage.linkedTemplates, 624);
  assert.equal(r.coverage.actualGeneration, 'unknown-offline');
  assert.equal(r.doubleCount.pistonHeadExcluded, 63);
});

test('结构材料结算不含本体（红石组件明确不替换）', () => {
  const r = compute();
  // compute() 内部已断言 Kind 枚举不含 7 类本体；此处再核对 fixture 位置不进入结算名单。
  for (const id of FIXTURE_BLOCKS) assert(r.fixtures[id].kind === 'block');
  assert.ok(r.notes.protected.includes('ProtectedBlocks'));
});
