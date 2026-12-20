'use strict';
// B4 · WDA 可拆建筑材料审查回归：只读复算 + 指纹 + 重复计数 + 拼片复用 +
// 产出数量 + 不可逆配方反例 + 择一取得。
// 运行（仓库根目录）：node --test work/l13/loot-building-block-review/audit.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  compute, pinnedJar, pins, CATALOG, GROUPS, vanillaReverseRecipes, vanillaDrop, sourceMap,
  scanTargetBlocks, tplId,
} = require('./audit.cjs');
const base = require('../loot-static-sources-review/audit.cjs');

const OUT = path.join(__dirname, 'results.json');

test('results.json 与复算一致（只读回归）', () => {
  const onDisk = JSON.parse(fs.readFileSync(OUT, 'utf8'));
  assert.deepEqual(compute(), onDisk, 'audit drift; re-run with --write');
});

test('指纹：五份锁定原件与预期 SHA-256 一致', () => {
  for (const key of ['wda', 'vanilla', 'client', 'forge', 'create', 'ie']) {
    const jar = pinnedJar(key);
    assert.equal(jar.sha256, pins[key], key + ' fingerprint drift');
  }
});

test('候选口径：29 座候选全部可引用，非候选目录单列', () => {
  const r = compute();
  assert.equal(r.candidates.length, 29);
  assert.equal(r.totals.candidateTemplates, 624);
  assert.equal(r.totals.candidateUnlinkedRows, 0, 'candidate templates with target blocks must all be reachable');
  assert.equal(r.totals.candidateRows + r.totals.otherRows, r.totals.scannedRows);
  // 每个候选位置都能追溯到至少一个候选建筑。
  assert.equal(r.totals.candidateRows, r.totals.candidateLinkedRows);
});

test('重复计数：候选位置逐块去重，按块汇总等于总位置数', () => {
  const r = compute();
  const byBlock = Object.values(r.positionsByBlock).reduce((a, b) => a + b, 0);
  assert.equal(byBlock, r.totals.candidateRows);
  // 逐块计数与按建筑、按分组汇总一致。
  const byBuilding = Object.values(r.positionsByBuilding).reduce((a, b) => a + b, 0);
  const byGroup = Object.values(r.positionsByGroup).reduce((a, b) => a + b, 0);
  assert.equal(byBlock, byBuilding);
  assert.equal(byBlock, byGroup);
});

test('拼片复用：别名/替代把缺失模板映射回源模板，源模板才在 reachable 图', () => {
  const sm = sourceMap();
  assert.equal(sm.size, 2, 'two template substitutions from wda-alias-audit.json');
  const r = compute();
  const wda = pinnedJar('wda');
  const candidates = base.loadCandidates();
  const folders = new Set(candidates.map((c) => c.folder));
  const rows = scanTargetBlocks(wda, folders).filter((x) => x.candidate);
  // 每个候选模板 ID（经替代消解后）都出现在拼接图里。
  const templates = new Map();
  const { readNbt } = require('../audit-lib.cjs');
  for (const name of wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n))) {
    const folder = name.split('/')[3];
    const template = name.split('/').slice(4).join('/');
    const raw = readNbt(wda.read(name));
    const joints = raw.blocks.filter((b) => raw.palette[b.state].Name === 'minecraft:jigsaw');
    templates.set('dungeons_arise:' + folder + '/' + template.replace(/\.nbt$/, ''), { jigsawPools: joints.map((b) => b.nbt.pool) });
  }
  const graph = base.linkedTemplates(wda, candidates, templates);
  for (const row of rows) {
    const id = sm.get(tplId(row.folder, row.template)) || tplId(row.folder, row.template);
    assert(graph.byFile.has(id), 'unreachable candidate template ' + id);
  }
  assert.equal(r.graph.length, 29);
});

test('产出数量：六种可逆方块的逆向配方数量正确（1 方块 → N 物品）', () => {
  const client = pinnedJar('client');
  const rev = vanillaReverseRecipes(client);
  assert.deepEqual(rev.get('minecraft:coal_block'), { item: 'minecraft:coal', count: 9 });
  assert.deepEqual(rev.get('minecraft:copper_block'), { item: 'minecraft:copper_ingot', count: 9 });
  assert.deepEqual(rev.get('minecraft:waxed_copper_block'), { item: 'minecraft:copper_ingot', count: 9 });
  assert.deepEqual(rev.get('minecraft:lapis_block'), { item: 'minecraft:lapis_lazuli', count: 9 });
  assert.deepEqual(rev.get('minecraft:hay_block'), { item: 'minecraft:wheat', count: 9 });
  assert.deepEqual(rev.get('minecraft:raw_copper_block'), { item: 'minecraft:raw_copper', count: 9 });
});

test('不可逆配方反例：石英/切制铜/紫水晶块/萤石/海晶灯/书架没有逆向配方', () => {
  const client = pinnedJar('client');
  const rev = vanillaReverseRecipes(client);
  for (const id of ['minecraft:quartz_block', 'minecraft:smooth_quartz', 'minecraft:quartz_pillar',
    'minecraft:chiseled_quartz_block', 'minecraft:quartz_bricks', 'minecraft:cut_copper',
    'minecraft:waxed_cut_copper', 'minecraft:waxed_oxidized_cut_copper', 'minecraft:amethyst_block',
    'minecraft:glowstone', 'minecraft:sea_lantern', 'minecraft:bookshelf']) {
    assert(!rev.has(id), id + ' must have no shapeless decomposition recipe');
  }
  // 目录与实测一致：这些块 reverse 为 null。
  const r = compute();
  for (const id of ['minecraft:quartz_block', 'minecraft:smooth_quartz', 'minecraft:cut_copper',
    'minecraft:waxed_cut_copper', 'minecraft:amethyst_block', 'minecraft:glowstone',
    'minecraft:sea_lantern', 'minecraft:bookshelf']) {
    assert.equal(r.catalog[id].reverse, null);
  }
});

test('掉落与择一取得：萤石/海晶灯/书架破坏掉资源，精准保留方块本体', () => {
  const client = pinnedJar('client');
  const glow = vanillaDrop(client, 'minecraft:glowstone');
  assert(glow.silk);
  const dust = glow.entries.find((e) => e.item === 'minecraft:glowstone_dust');
  assert.deepEqual([dust.min, dust.max], [2, 4]);
  assert(dust.fortune);

  const sea = vanillaDrop(client, 'minecraft:sea_lantern');
  assert(sea.silk);
  const crys = sea.entries.find((e) => e.item === 'minecraft:prismarine_crystals');
  assert.deepEqual([crys.min, crys.max], [2, 3]);

  const shelf = vanillaDrop(client, 'minecraft:bookshelf');
  const book = shelf.entries.find((e) => e.item === 'minecraft:book');
  assert.equal(book.min, 3);
  assert.equal(book.max, 3);
  assert(!book.fortune);
  assert(shelf.silk);

  const cluster = vanillaDrop(client, 'minecraft:amethyst_cluster');
  assert(cluster.silk);
  const shards = cluster.entries.filter((e) => e.item === 'minecraft:amethyst_shard');
  assert.equal(shards.length, 2);
  // 分支一：合适工具（铁镐+）→ 4 碎片（受时运）；分支二：其他工具 → 2 碎片。
  assert(shards.some((e) => e.min === 4 && e.max === 4 && e.fortune));
  assert(shards.some((e) => e.min === 2 && e.max === 2 && !e.fortune));

  const budding = vanillaDrop(client, 'minecraft:budding_amethyst');
  assert(budding.self, 'budding_amethyst drops nothing (growth block)');
});

test('择一计算：萤石无逆向配方，拆解收益只按掉落 2–4 萤石粉，不按合成成本', () => {
  const r = compute();
  const glow = r.catalog['minecraft:glowstone'];
  assert.equal(glow.verifiedReverse, null);
  assert.equal(glow.drop.item, 'minecraft:glowstone_dust');
  // 可回收清单里萤石按掉落计（无 total，因为不是逆向合成）。
  const entry = r.recoverableTotals.find((t) => t.block === 'minecraft:glowstone');
  assert.equal(entry.method, 'drop');
  assert.deepEqual([entry.perBlockMin, entry.perBlockMax], [2, 4]);
});

test('真实发现：铜几乎全是不可逆切制/上蜡变体，可回收铜极少', () => {
  const r = compute();
  const copper = r.positionsByGroup.copper;
  assert(copper > 30000);
  // 可回收的铜只有 waxed_copper_block / copper_block / raw_copper_block。
  const rev = r.recoverableTotals.filter((t) => t.group === 'copper');
  const recoverablePositions = rev.reduce((s, t) => s + t.positions, 0);
  assert.equal(recoverablePositions, 256 + 2 + 2);
  assert(recoverablePositions < copper / 100, 'recoverable copper should be a tiny fraction');
  // waxed_oxidized_cut_copper 与 waxed_cut_copper 是机械巢穴主体，且不可逆。
  assert(r.catalog['minecraft:waxed_oxidized_cut_copper'].reverse === null);
  assert(r.catalog['minecraft:waxed_cut_copper'].reverse === null);
  assert(r.positionsByBlock['minecraft:waxed_oxidized_cut_copper'] > 10000);
});

test('真实发现：书架是唯一集中的可回收材料，集中在机械巢穴/宫殿/灾厄堡垒', () => {
  const r = compute();
  const shelf = r.recoverableTotals.find((t) => t.block === 'minecraft:bookshelf');
  assert.equal(shelf.positions, 4081);
  assert.equal(shelf.method, 'drop');
  assert.equal(shelf.perBlockMin, 3);
  assert.deepEqual(r.density['minecraft:bookshelf'].top[0], { template: 'mechanical_nest/mechanical_nest_towers_8_special.nbt', count: 1449 });
  const byBuilding = r.positionsByBuilding;
  assert(byBuilding['shiraz_palace'] > 0 && byBuilding['illager_fort'] > 0 && byBuilding['mechanical_nest'] > 0);
});

test('真实发现：石英块无逆向配方，仅 8 处下界石英矿可产石英', () => {
  const r = compute();
  assert(r.catalog['minecraft:quartz_block'].reverse === null);
  assert(r.catalog['minecraft:smooth_quartz'].reverse === null);
  assert(r.positionsByBlock['minecraft:nether_quartz_ore'] === 8);
  assert(r.positionsByGroup.quartz > 20000);
});

test('照明风险：萤石/海晶灯为发光方块，破坏会熄灯并影响刷怪', () => {
  const r = compute();
  assert.equal(r.catalog['minecraft:glowstone'].light, 15);
  assert.equal(r.catalog['minecraft:sea_lantern'].light, 15);
  assert.equal(r.catalog['minecraft:glowstone'].role, 'lighting');
  assert.equal(r.catalog['minecraft:sea_lantern'].role, 'lighting');
});

test('生长/机关邻接：紫水晶块与芽邻近刷怪笼，不作为拆解资源', () => {
  const r = compute();
  assert.equal(r.catalog['minecraft:budding_amethyst'].role, 'growth');
  assert.equal(r.catalog['minecraft:amethyst_cluster'].role, 'growth');
  assert.equal(r.catalog['minecraft:amethyst_block'].reverse, null);
  // 紫水晶簇与芽在邻接清单（生长件），紫水晶块为装饰件按结构邻接汇总。
  assert(r.adjacency.some((a) => a.block === 'minecraft:amethyst_cluster'));
  assert(r.adjacency.some((a) => a.block === 'minecraft:budding_amethyst'));
  assert(r.structuralAdjacency['minecraft:amethyst_block'] === 17);
  // 紫水晶簇破坏掉碎片（2 或 4），不是从母岩拆。
  assert(r.catalog['minecraft:amethyst_cluster'].drop.item === 'minecraft:amethyst_shard');
});
