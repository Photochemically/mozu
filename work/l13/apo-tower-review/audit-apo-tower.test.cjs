'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {readNbt} = require('../audit-lib.cjs');
const {main, inputs, towerFacts, gemFacts, rarityFacts, resourceFacts, checkBytecode, PINS} =
  require('./audit-apo-tower.cjs');

// Missing or mismatched original binaries must fail this dedicated audit, not produce green skips.
const original = inputs();
const {jar, apo, placebo} = original;
const evidence = main(original);
function editTemplate(variant, edit) {
  const template = readNbt(jar.read(evidence.towers[variant].nbtFile));
  edit(template);
  return () => towerFacts(jar, variant, template);
}

function editJson(file, edit) {
  const target = 'data/apotheosis/' + file + '.json';
  assert.ok(jar.names.includes(target));
  return {names:jar.names, read(name) {
    const raw = jar.read(name);
    if (name !== target) return raw;
    const obj = JSON.parse(raw);
    edit(obj);
    return Buffer.from(JSON.stringify(obj));
  }};
}

function omit(api, method, marker) {
  return {code(cls, name) {
    const lines = api.code(cls, name);
    return name === method ? lines.filter(line => !line.includes(marker)) : lines;
  }};
}

test('锁定双原件重算与已提交证据逐项相等', () => {
  assert.deepEqual(evidence, JSON.parse(fs.readFileSync(path.join(__dirname, 'apo-tower-review.json'), 'utf8')));
  assert.equal(evidence.bytecode.checked.length, 13);
  assert.equal(evidence.bytecode.defaultGemDimensionRanges.length, 4);
});

test('核对桥接实际锁定的处理器、箱表和各塔的模板、结构、模板池', () => {
  const pins = fs.readFileSync(path.join(__dirname,
    '../bridge/src/main/java/dev/expedition/bridge/content/wda/ApoTowerResources.java'), 'utf8');
  assert.ok(pins.includes('PROCESSOR_SHA="' + PINS.processor + '"'));
  assert.ok(pins.includes('LOOT_SHA="' + PINS.loot + '"'));
  for (const [variant, tower] of Object.entries(evidence.towers)) {
    const row = pins.split('case ' + variant.toUpperCase() + ' -> new ApoTowerResources(')[1].split(');')[0];
    const worldgen = ['structure','template_pool'].map(folder => require('node:crypto').createHash('sha256')
      .update(jar.read('data/apotheosis/worldgen/' + folder + '/tower_' + variant + '.json')).digest('hex'));
    assert.deepEqual(row.match(/[0-9a-f]{64}/g), [tower.templateSha, ...worldgen]);
    assert.equal(tower.frames.length, 4);
  }
});

test('缺框、多框、重复锚点均由真实模板检查拒绝', () => {
  assert.throws(editTemplate('spruce', t => t.entities.pop()), /数量/);
  assert.throws(editTemplate('spruce', t => t.entities.push(t.entities[0])), /数量/);
  assert.throws(editTemplate('spruce', t => {t.entities[1] = t.entities[0];}), /锚点重复/);
});

test('预置 Item、固定、隐形、乘客和垂直朝向被拒绝', () => {
  for (const [key,value] of Object.entries({Item:{}, Fixed:1, Invisible:1, Passengers:[], Facing:0})) {
    assert.throws(editTemplate('leaf', t => {t.entities[0].nbt[key] = value;}), /预置|Fixed|乘客|朝向/);
  }
});

test('检查锚点阻塞与沙塔楼梯背衬丢失', () => {
  assert.throws(editTemplate('main', t => {
    const anchor = t.entities[0].blockPos.join();
    t.blocks.find(b => b.pos.join() === anchor).state = t.palette.findIndex(p => p.Name === 'minecraft:tnt');
  }), /锚点阻塞/);
  assert.throws(editTemplate('sand', t => {
    for (const p of t.palette) if (p.Name === 'minecraft:smooth_sandstone_stairs') p.Name = 'minecraft:air';
  }), /背衬为空气/);
});

test('箱子重复和四块 TNT 总数不变但移位均被拒绝', () => {
  assert.throws(editTemplate('leaf', t => {
    const box = t.blocks.find(b => b.nbt?.LootTable);
    t.blocks.push({state:box.state, pos:[0,0,0]});
  }), /箱子数量/);
  for (const v of ['main','sand']) {
    assert.throws(editTemplate(v, t => {
      t.blocks.find(b => t.palette[b.state].Name === 'minecraft:tnt').pos = [0,0,0];
    }), /TNT 坐标/);
  }
});

test('繁茂塔无门，其余三座保留对应朝向', () => {
  assert.deepEqual(Object.fromEntries(Object.entries(evidence.towers).map(([k,t]) => [k,t.doorFacing])),
    {spruce:'east', leaf:null, main:'east', sand:'west'});
  assert.throws(editTemplate('sand', t => {
    for (const p of t.palette) if (p.Name === 'minecraft:spruce_door') p.Properties.facing = 'east';
  }), /门朝向/);
});

test('维度限定资源不得混入口袋，核心候选权重不能漂移', () => {
  assert.equal(evidence.gems.pocketCandidates, 13);
  assert.equal(evidence.gems.conditionalResources.length, 3);
  assert.throws(() => gemFacts(editJson('gems/overworld/earth',
    g => g.dimensions.push('dimdoors:dungeon_pockets'))), /口袋维度候选/);
  assert.throws(() => gemFacts(editJson('gems/core/ballast', g => {g.weight = 11;})), /核心宝石权重/);
});

test('基础稀有度分布只指抽取前权重，不能将远古当作非零权重', () => {
  assert.equal(evidence.rarity.totalWeight, 1000);
  assert.equal(evidence.rarity.distributionLuck0.mythic, 0.04);
  assert.throws(() => rarityFacts(editJson('rarities/ancient', r => {r.weight = 1;})), /稀有度权重/);
});

test('处理器重复、替换或丢失原类均被拒绝', () => {
  const key = 'worldgen/processor_list/item_frame_gems';
  assert.throws(() => resourceFacts(editJson(key, p => p.processors.push(p.processors[0]))), /列表长度/);
  assert.throws(() => resourceFacts(editJson(key, p => {p.processors[0].processor_type = 'other';})), /处理器类型/);
  assert.throws(() => resourceFacts({names:[]}), /处理器类/);
});

test('箱表指定宝石名单或改变词缀上限时失败', () => {
  const file = 'loot_tables/chests/tome_tower';
  for (const [type,change] of [['random_gem',{gems:['dummy']}],['random_affix_item',{max_rarity:'mythic'}]]) {
    assert.throws(() => resourceFacts(editJson(file, table => {
      Object.assign(table.pools[0].entries.find(e => e.type === 'apotheosis:' + type), change);
    })), /条目已变化/);
  }
});

test('删除展示框零运气、维度谓词、空栈回退或写入坐标的实际指令均失败', () => {
  for (const [method, marker] of [['writeEntityNBT','fconst_0'],['writeEntityNBT','IDimensional.matches'],
    ['createRandomGemStack','ItemStack.f_41583_'],['writeEntityNBT','String TileX']]) {
    assert.throws(() => checkBytecode(omit(apo, method, marker), placebo), /out-of-order/);
  }
});

test('无谓词重载的权重缓存不能证明带谓词的抽取路径', () => {
  for (const marker of ['Stream.filter','WeightedRandom.m_216822_']) {
    assert.throws(() => checkBytecode(apo, omit(placebo, 'getRandomItem', marker)), /out-of-order/);
  }
  assert.throws(() => checkBytecode(apo, omit(placebo, 'wrap', 'getQuality')), /out-of-order/);
});

test('默认范围、箱表玩家查找和阶段条件均须在原方法中找到', () => {
  assert.throws(() => checkBytecode(omit(apo,'load','the_end|rare|mythic'), placebo), /defaults changed/);
  assert.throws(() => checkBytecode(omit(apo,'findPlayer','aconst_null'), placebo), /out-of-order/);
  for (const key of ['IStaged.matches', 'findPlayer']) {
    assert.throws(() => checkBytecode(omit(apo, 'm_6948_', key), placebo), /out-of-order/);
  }
});
