'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const { createHash } = require('node:crypto');
const { archive, readNbt } = require('./audit-lib.cjs');
const graves = require('./farm-grave-review/farm-grave-review.json').graves.perGrave;
const { compile,output } = require('./field-stock.cjs');

test('all fixed stock and soil costs recompile from pinned originals without guessed fallback',()=>{
  const raw=compile();
  assert.equal(raw,fs.readFileSync(output,'utf8').replaceAll('\r\n','\n'));
  assert.equal(raw.trim().split('\n').length,19);
});

const mods = process.env.MOZU_MODS;
assert.ok(mods, 'Set MOZU_MODS to the read-only directory of locked mods');
function jar(prefix) {
  const matches = fs.readdirSync(mods).filter(f => f.startsWith(prefix) && f.endsWith('.jar'));
  assert.equal(matches.length, 1, prefix);
  return archive(path.join(mods, matches[0]));
}
const ie = jar('ImmersiveEngineering-'), bic = jar('born_in_chaos_');
const rows = fs.readFileSync(path.join(__dirname, 'bridge/src/main/resources/field-v1.tsv'), 'utf8')
  .trim().split(/\r?\n/).map(row => row.split('\t'));

function read(row, source, namespace) {
  const [id, name, w, h, d, buried, hash] = row;
  const raw = source.read('data/' + namespace + '/structures/' + name + '.nbt');
  assert.equal(createHash('sha256').update(raw).digest('hex'), hash, id);
  const template = readNbt(raw);
  assert.deepEqual(template.size, [+w, +h, +d], id);
  assert.ok(+buried >= 0 && +buried < +h);
  return template;
}

test('25 occupational templates keep the correct station, bed and both crates', () => {
  assert.equal(rows.length, 44);
  assert.equal(new Set(rows.map(r => r[0])).size, 44);
  const stations = { engineer: 'turntable', machinist: 'craftingtable', electrician: 'circuit_table',
    outfitter: 'shader_banner', gunsmith: 'workbench' };
  for (const theme of ['desert', 'plains', 'savanna', 'snowy', 'taiga']) {
    for (const [job, station] of Object.entries(stations)) {
      const id = theme + '_' + job;
      const row = rows.find(r => r[0] === id);
      assert.equal(row[1], 'village/houses/' + id);
      const t = read(row, ie, 'immersiveengineering');
      const blocks = t.blocks.map(b => t.palette[b.state].Name);
      assert.ok(blocks.includes('immersiveengineering:' + station), id);
      assert.equal(blocks.filter(n => n.endsWith('_bed')).length, 2, id);
      assert.equal(t.blocks.filter(b => b.nbt?.id === 'immersiveengineering:woodencrate').length, 2, id);
      for (const {nbt} of t.blocks.filter(b => b.nbt?.id === 'immersiveengineering:woodencrate')) {
        assert.equal(nbt.LootTable, 'immersiveengineering:chests/engineers_house', id);
        assert.ok(!nbt.Items?.length, id);
      }
      assert.equal(t.blocks.find(b => b.nbt?.id === 'minecraft:jigsaw').pos[1], +row[5], id);
      assert.equal(t.entities.length, 0, id);
    }
  }
});

test('career crate pool and fixed grave slots do not directly contain restricted growth items', () => {
  const growth = require('./loot-budget/policy.json').growth;
  const table = JSON.parse(ie.read('data/immersiveengineering/loot_tables/chests/engineers_house.json'));
  assert.equal(table.pools.length, 1);
  const [pool] = table.pools;
  assert.equal(pool.rolls, 4);
  assert.equal(pool.entries.length, 17);
  assert.equal(pool.entries.reduce((sum, e) => sum + e.weight, 0), 144);
  for (const entry of pool.entries) {
    assert.equal(entry.type, 'minecraft:item');
    assert.ok(!growth.includes(entry.name));
    const base='./bridge/src/main/resources/b4/';
    assert.ok(require(base+'engineer-v1.json').unit36[entry.name]>0 ||
      require(base+'settlement-v1.json').items[entry.name]?.cost>0 ||
      require(base+'tiers-v1.json').items[entry.name]?.cost>0,entry.name);
  }
  for (const grave of graves) {
    const t = readNbt(bic.read(grave.nbtFile));
    for (const block of t.blocks) {
      for (const {id} of block.nbt?.Items ?? []) assert.ok(!growth.includes(id), grave.set + ' ' + id);
    }
  }
});

test('all 19 actual overworld start keys resolve to complete graves with original stock and fauna', () => {
  const ns = 'born_in_chaos_v1';
  const load = key => JSON.parse(bic.read('data/' + ns + '/worldgen/' + key + '.json'));
  assert.equal(graves.length, 19);
  let chests = 0, stands = 0, animals = 0, slots = 0;
  for (const grave of graves) {
    const id = grave.set.split(':')[1];
    const row = rows.find(r => r[0] === id);
    const t = read(row, bic, ns);
    assert.deepEqual(load('structure_set/' + id).structures.map(s => s.structure), [grave.set]);
    const pool = load('structure/' + id).start_pool.split(':')[1];
    assert.deepEqual(load('template_pool/' + pool).elements.map(e => e.element.location), [ns + ':' + row[1]]);
    assert.equal(row[6], grave.sha256);
    const stock = t.blocks.filter(b => b.nbt?.Items?.length);
    for (const {nbt} of stock) {
      assert.ok(!nbt.LootTable && nbt.Items.every(i => i.id && i.Count > 0));
      assert.equal(new Set(nbt.Items.map(i => i.Slot)).size, nbt.Items.length);
      slots += nbt.Items.length;
    }
    const ch = stock.filter(b => b.nbt.id === 'minecraft:chest');
    if(id==='grave_tem_187')assert.deepEqual(ch.flatMap(b=>b.nbt.Items)
      .filter(i=>i.id==='minecraft:netherite_scrap').map(i=>i.Count),[1,1]);
    if(id==='grave_mike_and_rory'||id==='grave_the_gentleman_frog'){
      assert.deepEqual(t.entities.map(e=>e.nbt.id).sort(),id==='grave_mike_and_rory'?
        ['minecraft:axolotl','minecraft:bee']:['minecraft:frog']);
      assert.ok(t.entities.every(e=>!e.nbt.Passengers?.length));
    }
    assert.equal(ch.length, grave.stockedBlocks['minecraft:chest'], id);
    assert.equal(Math.min(...ch.map(b => b.pos[1])) + 1, +row[5], id);
    chests += ch.length;
    stands += stock.filter(b => b.nbt.id === 'minecraft:brewing_stand').length;
    animals += t.entities.length;
    if (t.entities.length) assert.equal(+row[7], 1);
  }
  assert.deepEqual([chests, stands, animals, slots], [37, 1, 4, 738]);
});
