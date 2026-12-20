'use strict';
// Offline evidence only. A recipe input is not itself a salvage output.
const assert = require('node:assert/strict');
const path = require('node:path');
const {createHash} = require('node:crypto');
const {archive} = require('../audit-lib.cjs');
const {inspect} = require('../pumpkin-review/audit-pumpkin-review.cjs');
const {openJar} = require('../loot-valuation/sources.cjs');
const {pricing} = require('../loot-budget/large/pricing.cjs');
const mc = s => 'minecraft:' + s;
const pins = {
  'level.block.Blocks': 'fd0e322eced67ae5440174b82b67662da9d567232cb7fe2bc541f1967ef20b65',
  'entity.decoration.ItemFrame': 'c4862b316f4d1910c4b1364fb261cbacaf4ce2307dc91b364157fc29e9e5a579',
  'entity.decoration.GlowItemFrame': '7533a96e6d1fe27e065018f5a7bb6f7de249739704f71b9339e390b1072c4329',
  'entity.decoration.ArmorStand': '1aaa86567031ebb146bdc9fece1d1d08cc85de99051c6c61acfd04cfc57aa308',
  'level.storage.loot.predicates.ExplosionCondition': 'ab27e534bc732d08c77a298efe53ee49529da03c441d57289cf7a7ff1f69052a',
};

function verifyDrops(blocks) {
  const file = process.env.MOZU_FORGE_SRG_JAR || path.resolve(__dirname,
    '../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const jar = archive(file);
  const types = Object.keys(pins).map(k => {
    const name = 'net.minecraft.world.' + k;
    assert.equal(createHash('sha256').update(jar.read(name.replaceAll('.', '/') + '.class')).digest('hex'), pins[k], k);
    return name;
  });
  const [registry,frame,glow,stand,explosion] = types;
  const api = inspect(file, types), init = api.code(registry, '<clinit>');
  const toolRequired = {};
  for (const id of blocks) {
    const i = init.findIndex(l => l.endsWith('// String ' + id.slice(10)));
    const end = init.findIndex((l,k) => k > i && l.includes('putstatic'));
    assert(i >= 0 && end > i, id);
    let body = init.slice(i, end);
    if (id.endsWith('piston')) {
      assert(body.some(l => l.includes('m_50798_:(Z)')));
      body = api.code(registry,'m_50798_');
    }
    assert(body.some(l => l.includes('BlockBehaviour$Properties.m_284310_')), id);
    toolRequired[id] = body.some(l => l.includes('BlockBehaviour$Properties.m_60999_'));
  }
  api.in(frame,'m_6469_','m_31802_');
  for (const marker of ['GameRules.f_46137_', 'Abilities.f_35937_', 'm_142590_', 'f_31754_'])
    api.in(frame,'m_31802_',marker);
  api.in(frame,'m_142590_','Items.f_42617_');
  api.in(glow,'m_142590_','Items.f_151063_');
  // Player break path includes the body. Another path only processes the equipment.
  api.in(stand,'m_6469_','m_31646_');
  api.in(stand,'m_6469_','m_31653_');
  api.in(stand,'m_31646_','Items.f_42650_');
  api.in(stand,'m_31646_','Block.m_49840_');
  assert.match(api.code(explosion,'test').join('\n'), /LootContextParams\.f_81464_.*fdiv.*RandomSource\.m_188501_/s);
  return {pins, toolRequired};
}

function ingredients(r) {
  const rows = new Map();
  const add = v => {
    assert(v && typeof v === 'object' && Object.keys(v).length === 1 && (v.item || v.tag), 'unsupported ingredient');
    const key = v.item || '#' + v.tag;
    rows.set(key, (rows.get(key) || 0) + 1);
  };
  if (r.type === mc('crafting_shaped')) {
    for (const ch of r.pattern.join('')) if (ch !== ' ') add(r.key[ch]);
  } else if (r.type === mc('crafting_shapeless')) r.ingredients.forEach(add);
  else if (r.type === mc('smelting')) add(r.ingredient);
  else throw Error('unsupported recipe ' + r.type);
  assert(rows.size);
  return Object.fromEntries(rows);
}

function unitCost(id, recipes, rates, trail = new Set()) {
  if (Object.hasOwn(rates, id)) return rates[id];
  if (!recipes.has(id)) return null;
  assert(!trail.has(id), 'cyclic reference ' + id);
  const next = new Set(trail).add(id);
  const r = recipes.get(id);
  const count = r.result.count ?? 1;
  assert(Number.isSafeInteger(count) && count > 0);
  let total = 0;
  for (const [key,n] of Object.entries(ingredients(r))) {
    const price = unitCost(key, recipes, rates, next);
    if (price === null) return null;
    total += price * n;
  }
  return total / count;
}

function recipeInputs(r) {
  // Do not treat the result of a recipe, advancement or tag-name substring as an input.
  const found = new Set();
  function walk(x) {
    if (!x || typeof x !== 'object') return;
    if (typeof x.item === 'string') found.add(x.item);
    for (const v of Object.values(x)) walk(v);
  }
  for (const k of ['ingredient','ingredients','key','input','inputs','mainhand','offhand','base','addition','template'])
    walk(r[k]);
  return found;
}

function reviewRecipes(client, ids) {
  const prices = pricing(), recipes = new Map();
  const read = key => JSON.parse(client.read('data/minecraft/recipes/' + key + '.json'));
  for (const id of [...ids, ...['chest','bow','redstone_torch','smooth_stone_slab','smooth_stone'].map(mc)]) {
    const recipe = read(id.slice(10));
    assert.equal(recipe.result.item ?? recipe.result, id);
    assert(!recipe.conditions);
    recipes.set(id, recipe);
  }
  const rates = {};
  for (const id of ['iron_ingot','redstone','quartz','slime_ball','stick','string','leather','stone','spruce_planks'].map(mc)) {
    rates[id] = prices.economic(id);
    assert(rates[id] > 0, id);
  }
  assert(JSON.parse(client.read('data/minecraft/tags/items/planks.json')).values.includes(mc('spruce_planks')));
  rates['#minecraft:planks'] = rates[mc('spruce_planks')];
  assert.equal(read('stone').ingredient.item, mc('cobblestone'));
  rates[mc('cobblestone')] = rates[mc('stone')];
  assert.equal(prices.economic(mc('glow_ink_sac')), undefined);
  const unpack = read('redstone');
  assert.deepEqual(ingredients(unpack), {[mc('redstone_block')]:1});
  assert.deepEqual(unpack.result, {item:mc('redstone'),count:9});
  const info = {};
  for (const id of ids) {
    assert(!prices.recovered.has(id), 'new Silent Gear recovery route ' + id);
    info[id] = {ingredients:ingredients(recipes.get(id)), recipePoints:unitCost(id,recipes,rates),
      economicPoints:prices.economic(id) ?? null, directInputsOf:[], otherRecipes:[]};
  }
  // Limit the negative claim to exact direct item inputs in the reviewed sources.
  const mods = ['create-', 'ImmersiveEngineering-', 'silent-gear-', 'Apotheosis-', 'EnigmaticLegacy-'];
  const sha256 = {};
  for (const key of ['vanilla', ...mods]) {
    const jar = key === 'vanilla' ? client : openJar(key);
    sha256[key] = jar.sha256;
    for (const name of jar.names.slice().sort()) {
      const match = /^data\/([^/]+)\/recipes\/(.+)\.json$/.exec(name);
      if (!match) continue;
      const data = jar.read(name).toString();
      if (!ids.some(id => data.includes('"' + id + '"'))) continue;
      const r = JSON.parse(data), ref = match[1] + ':' + match[2];
      for (const id of recipeInputs(r)) if (info[id]) {
        info[id].directInputsOf.push({recipe:ref,type:r.type,result:r.result?.item ?? r.result ?? null,
          conditions:r.conditions || []});
      }
      const out = r.result?.item ?? r.result;
      if (info[out] && ref !== out) info[out].otherRecipes.push(ref);
    }
  }
  return {info, rates, sha256, redstonePerBlock:unpack.result.count};
}

module.exports = {verifyDrops, ingredients, unitCost, recipeInputs, reviewRecipes};
