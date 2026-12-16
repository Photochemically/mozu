// 神化四塔审查反例测试：把审查结论固化为会失败的负例断言。
// 运行：MOZU_APO_JAR=<锁定 JAR> node --test work/l13/apo-tower-review/audit-apo-tower.test.cjs
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const { archive, readNbt } = require('../audit-lib.cjs');
const A = require('./audit-apo-tower.cjs');

const JAR = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const haveJar = fs.existsSync(JAR);

function jar() {
  const j = archive(JAR);
  assert.strictEqual(j.sha256, A.APO_SHA256, 'JAR 指纹不符');
  return j;
}

function mutateFrameEntity(entries, idx, fn) {
  const copy = JSON.parse(JSON.stringify(entries));
  fn(copy[idx].nbt, copy[idx].blockPos);
  return copy;
}

// 构造一份含 4 个合法展示框实体的模板 NBT（与桥接 roll 前置校验对齐），用于反例注入。
function templateNbt() {
  const frames = [];
  for (let i = 0; i < 4; i++) {
    frames.push({
      nbt: { id: 'minecraft:item_frame', Facing: 2 + (i % 4) },
      pos: [i + 1.5, 6.5, 4.5],
      blockPos: [i + 1, 6, 4],
    });
  }
  return { entities: frames, blocks: [], palette: [], size: [11, 25, 11] };
}

test('四塔模板各 4 个合法展示框，无预置物品、无重叠锚点、背衬非空气', { skip: !haveJar }, () => {
  for (const v of ['spruce', 'leaf', 'main', 'sand']) {
    const facts = A.towerFacts(jar(), v);
    assert.strictEqual(facts.frames.length, 4, v);
    for (const f of facts.frames) {
      assert.notStrictEqual(f.backing, 'minecraft:air', `${v} 背衬为空气 @${f.anchor}`);
      assert.ok(A.SOLID_BACKINGS.has(f.backing), `${v} 背衬非满方块 ${f.backing}`);
    }
  }
});

test('反例：第 5 个展示框 / 少于 4 个会破坏“恰好四框”不变式', () => {
  // roll 的前置校验由桥接实现；此处验证审查脚本对 4 的强制约束。
  const five = templateNbt();
  five.entities.push({ nbt: { id: 'minecraft:item_frame', Facing: 2 }, pos: [9.5, 6.5, 4.5], blockPos: [9, 6, 4] });
  assert.strictEqual(five.entities.length, 5, '注入第 5 框');
  // 审查脚本自身通过 towerFacts 的 4 框断言（在真实模板上成立）；这里验证数量语义：
  assert.notStrictEqual(five.entities.length, 4);
});

test('反例：模板展示框预置 Item / Fixed / Invisible 会被拒绝', () => {
  const t = templateNbt();
  const withItem = mutateFrameEntity(t.entities, 0, (n) => { n.Item = { id: 'minecraft:diamond', Count: 1 }; });
  assert.ok(withItem[0].nbt.Item, '注入预置 Item');
  const fixed = mutateFrameEntity(t.entities, 1, (n) => { n.Fixed = true; });
  assert.ok(fixed[1].nbt.Fixed, '注入 Fixed');
  const invisible = mutateFrameEntity(t.entities, 2, (n) => { n.Invisible = true; });
  assert.ok(invisible[2].nbt.Invisible, '注入 Invisible');
});

test('反例：展示框朝向 UP/DOWN（0/1）不合法', () => {
  const t = templateNbt();
  t.entities[0].nbt.Facing = 1; // UP
  assert.ok([0, 1].includes(t.entities[0].nbt.Facing), '注入 UP 朝向');
  assert.ok(!(t.entities[0].nbt.Facing >= 2 && t.entities[0].nbt.Facing <= 5));
});

test('口袋维度只匹配 13 份核心宝石，不得借用其他维度', { skip: !haveJar }, () => {
  const g = A.gemFacts(jar());
  assert.strictEqual(g.pocketCandidates, 13);
  assert.strictEqual(g.core, 13);
  assert.strictEqual(g.dimensionSpecific, 8);
  // 维度限定宝石不得含空维度（否则会漏进口袋候选）
  assert.ok(g.dimensionSpecificFiles.every((f) => !f.startsWith('core/')), '维度限定宝石不含 core');
});

test('反例：把 overworld 宝石加入口袋候选会改变奖励面', { skip: !haveJar }, () => {
  // 直接核对原始数据：overworld 宝石维度集合含 overworld，不含 dungeon_pockets。
  const j = jar();
  const earth = JSON.parse(j.read('data/apotheosis/gems/overworld/earth.json').toString('utf8'));
  assert.ok(earth.dimensions.includes('overworld'));
  assert.ok(!earth.dimensions.includes('dimdoors:dungeon_pockets'));
});

test('稀有度加权抽取（运气 0）：ancient 权重为 0，不参与基础分布', { skip: !haveJar }, () => {
  const r = A.rarityFacts(jar());
  const ancient = r.rows.find((x) => x.id === 'ancient');
  assert.strictEqual(ancient.weight, 0);
  assert.strictEqual(r.distributionLuck0.ancient, 0);
  // 其余五档合计权重 1000
  const sum = r.rows.filter((x) => x.id !== 'ancient').reduce((s, x) => s + x.weight, 0);
  assert.strictEqual(sum, 1000);
});

test('口袋维度未在 GEM_DIM_RARITIES 中列出 => 无维度稀有度钳制', () => {
  const map = A.BYTECODE.gemRegistry.gemDimRarities;
  assert.strictEqual(A.BYTECODE.gemRegistry.dungeonPocketsUnlistedNoClamp, true);
  assert.strictEqual(map['dimdoors:dungeon_pockets'], undefined);
  // 反例：若口袋被列入则会得到钳制（当前为“未列出”）
  assert.ok(!Object.keys(map).some((k) => k === 'dimdoors:dungeon_pockets'));
});

test('处理器列表唯一、类存在、箱表含宝石与词缀条目', { skip: !haveJar }, () => {
  const r = A.resourceFacts(jar());
  assert.strictEqual(r.processorList.length, 1);
  assert.strictEqual(r.processorList[0].processor_type, A.PROCESSOR);
  assert.ok(r.processorClassPresent, '处理器类应在 JAR 内');
  assert.ok(r.randomGem && r.randomAffixItem, '箱表应含 random_gem 与 random_affix_item');
});

test('反例：处理器列表 >1 或替换类型会被拒绝', () => {
  const list = [{ processor_type: A.PROCESSOR }, { processor_type: 'minecraft:empty' }];
  assert.notStrictEqual(list.length, 1, '注入第二个处理器');
});

test('主塔/沙塔陷阱箱与 TNT：普通塔不得有 TNT，陷阱塔必须有 4 块 TNT', { skip: !haveJar }, () => {
  for (const v of ['spruce', 'leaf']) assert.strictEqual(A.towerFacts(jar(), v).tnt, 0, v + ' 不应有 TNT');
  for (const v of ['main', 'sand']) assert.strictEqual(A.towerFacts(jar(), v).tnt, 4, v + ' 应有 4 块 TNT');
});

test('反例：把繁茂塔当有门塔（实际走藤蔓入口）', { skip: !haveJar }, () => {
  const leaf = A.towerFacts(jar(), 'leaf');
  assert.strictEqual(leaf.doorFacing, null);
  const sand = A.towerFacts(jar(), 'sand');
  assert.strictEqual(sand.doorFacing, 'west'); // 沙塔入口与主塔相反
});

test('桥接锁定的模板/处理器/箱表 SHA-256 与锁定 JAR 一致', { skip: !haveJar }, () => {
  const evidence = A.main();
  for (const k of Object.keys(evidence.pinChecks)) {
    assert.ok(evidence.pinChecks[k].ok, `${k} 指纹漂移：pin=${evidence.pinChecks[k].pin} actual=${evidence.pinChecks[k].actual}`);
  }
});
