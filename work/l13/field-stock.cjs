'use strict';
// Compile aggregate receipts from the locked templates. No template bytes are redistributed.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('./audit-lib.cjs');
const graves = require('./farm-grave-review/farm-grave-review.json').graves.perGrave;
const base = path.join(__dirname, 'bridge/src/main/resources');
const settlement = require('./bridge/src/main/resources/b4/settlement-v1.json');
const tiers = require('./bridge/src/main/resources/b4/tiers-v1.json');
const output = path.join(base, 'b4/field-stock-v1.tsv');
// Local estimates only for items missing from both B4 lists. Units are 1/36 point.
// Never give an unknown addition a default price.
const estimates = new Map();
function band(namespace, price, ids, group = 'bulk') {
  for (const name of ids.split(' ')) {
    const id = namespace + ':' + name;
    assert.ok(!estimates.has(id), id);
    estimates.set(id, {cost:price, group});
  }
}
const mc = 'minecraft', bic = 'born_in_chaos_v1';
band(mc, 3, 'red_sand crimson_roots poppy cracked_stone_bricks pink_petals light_gray_stained_glass_pane orange_tulip sunflower stick snowball flowering_azalea_leaves lily_pad mud glass_bottle');
band(mc, 9, 'flint spruce_sapling black_wool feather arrow moss_block red_nether_bricks glow_berries dark_oak_log carved_pumpkin');
band(mc, 18, 'honey_bottle torchflower nether_wart writable_book hay_block frogspawn');
band(mc, 36, 'rabbit_foot wither_rose');
band(mc, 108, 'potion');
band(mc, 176, 'chain');
band(mc, 432, 'water_bucket bucket');
band(mc, 288, 'sniffer_egg skeleton_skull');
band(bic, 9, 'corpse_maggot monster_flesh cobweb_cover smoldering_scorched_wood');
band(bic, 18, 'gnawed_bones pieceofdarkmetal gummy_vampire_teeth chocolate_heart caramel_pepper mint_candy coffee_candy');
band(bic, 36, 'seedof_chaos fire_dust fused_bone mesh_door spider_mandible holiday_candy spiny_shell');
band(bic, 72, 'nightmare_claw ethereal_spirit lifestealer_bone shattered_skull chaos_component dark_charge bloody_gadfly_eye bone_heart permafrost_shard');
band(bic, 108, 'dark_rod sea_terror_eye dark_atrium stimulating_decoction bottle_of_magical_energy intoxicating_decoction');
band(bic, 162, 'pileof_dark_metal lifestealer_skull nightmare_stalker_skull elixir_of_vampirism');
band(bic, 432, 'damned_demomans_hat_helmet creepy_nutcracker dark_ritual_dagger frostbitten_blade nightmare_scythe', 'gear');
band(bic, 576, 'death_totem dark_upgrade', 'artifact');

function compile() {
  const dir = process.env.MOZU_MODS;
  const files = fs.readdirSync(dir).filter(f => f.startsWith('born_in_chaos_') && f.endsWith('.jar'));
  assert.equal(files.length, 1);
  const mod = archive(path.join(dir, files[0]));
  const used = new Set();
  const rows = graves.map(g => {
    const raw = mod.read(g.nbtFile);
    assert.equal(require('node:crypto').createHash('sha256').update(raw).digest('hex'), g.sha256);
    const t = readNbt(raw), items = {};
    for (const b of t.blocks) for (const {id,Count} of b.nbt?.Items ?? []) {
      assert.ok(Count > 0);
      items[id] = (items[id] || 0) + Count;
    }
    assert.deepEqual(items, g.fixedItems);
    const soil = t.blocks.filter(b => t.palette[b.state].Name === bic + ':rotten_soil').length;
    assert.equal(soil, g.special.rotten_soil || 0);
    assert.equal(g.special.tombstone_block, 1);
    // Reserve one point per whole memorial plus a quarter per soil block, once, even if never dug.
    const terrain = 36 + 9 * soil;
    const u = [terrain,0,0,0,0,0,0,0,0];
    for (const [id,count] of Object.entries(items)) {
      const row = settlement.items[id] || tiers.items[id] || estimates.get(id);
      assert.ok(row && row.cost > 0, id);
      if (row === estimates.get(id)) used.add(id);
      const cost = count * row.cost;
      u[0] += cost;
      const index = ['growth','apex','artifact','gear'].indexOf(row.group);
      if (index >= 0) u[index+1] += count;
      if (row.group === 'secondary') u[8] += cost;
      if (id === 'minecraft:diamond') u[5] += count;
      u[6] += (row.salvage || 0) * count;
    }
    u[6] += u[5];
    return [g.set.split(':')[1],terrain,...u].join('\t');
  });
  assert.deepEqual(used,new Set(estimates.keys()));
  return rows.sort().join('\n') + '\n';
}
module.exports = {compile, output};
if (require.main === module) fs.writeFileSync(output, compile());
