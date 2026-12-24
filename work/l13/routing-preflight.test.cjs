'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('./audit-lib.cjs');
const {pinned,origins,inspectCandidate,overlays,natural}=require('./routing-preflight.cjs');
const pins=require('../mod-audit/manifest.json');
const settings='data/expedition_bridge/expedition_dungeons/settings.json';
const dim='data/dimdoors/dimension/dungeon_pockets.json',type='data/expedition_bridge/dimension_type/tall_exploration.json';
const tiers='data/expedition_bridge/expedition_tech/tiers.json';
const defaults=require('./bridge/src/main/resources/'+settings);
const planned={
  [settings]:{...defaults,enabled:true,external_site_batch:'external_sites_v11',field_edition:'grass_v1'},
  [dim]:require('./test-packs/tall-exploration/'+dim),[type]:require('./test-packs/tall-exploration/'+type),
  [tiers]:require('./loot-budget/tiers/pilot-pack/'+tiers)
};
function pack(data){return {names:Object.keys(data),read:k=>Buffer.from(JSON.stringify(data[k]))};}
test('full pinned set rejects missing, changed, extra and duplicate archives',()=>{
  assert.equal(pinned(pins).pinned,25);
  assert.equal(pinned(pins).jei,false);
  assert.throws(()=>pinned(pins.slice(1)),/missing_mod/);
  assert.throws(()=>pinned([...pins.slice(1),{...pins[0],sha256:'0'}]),/changed_mod/);
  assert.throws(()=>pinned([...pins,{...pins[0],file:'addon.jar'}]),/unreviewed_mod/);
  assert.throws(()=>pinned([...pins,{...pins[0],file:pins[0].file.toUpperCase()}]),/duplicate_mod/);
});
test('real structure sets cover 72 origins with a retained farm, 19 graves and 25 houses',()=>{
  const names=pins.filter(p=>/^(Apotheosis-|born_in_chaos_|DungeonsArise-|ImmersiveEngineering-)/.test(p.file));
  const jars=names.map(p=>{
    const z=archive(path.join(process.env.MOZU_MODS||'bridge/libs',p.file));
    assert.equal(z.sha256,p.sha256.toLowerCase());return z;
  });
  assert.deepEqual(origins(jars),{wda:37,bic:31,apotheosis:4,graves:19,careerHouses:25,farmRetained:true});
  const {wda,bic,apo}=require('./routing-preflight.cjs').sourceIndex(jars);
  assert.deepEqual([...wda,...bic,...apo].sort(),require('./routing-sources.json'));
  assert.throws(()=>origins([...jars,jars[0]]),/duplicate_original_resource/);
  assert.throws(()=>origins(jars.slice(1)),/source_count/);
});
test('candidate contains the reviewed hooks, no bundled activation or test overlays',()=>{
  const jar=archive('bridge/build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar');
  const base=inspectCandidate(jar);
  assert.deepEqual(base.defaults,defaults);assert.equal(base.baseMaps,31);
  const names=jar.names.filter(k=>!k.endsWith('/PumpkinFollowersMixin.class'));
  assert.throws(()=>inspectCandidate({...jar,names}),/mixin_class_missing/);
  assert.throws(()=>inspectCandidate({...jar,names:[...jar.names,tiers]}),/test_data_bundled/);
  assert.throws(()=>inspectCandidate({...jar,read:k=>k===settings?pack(planned).read(k):jar.read(k)}),/catalog_drift/);
});
test('the effective config section must contain one explicit boolean',()=>{
  assert.equal(natural('[other]\nenabled = true\n[natural_entrances]\nenabled = false # closed'),false);
  assert.equal(natural('[natural_entrances]\nenabled=true'),true);
  assert.throws(()=>natural('[other]\nenabled=true'),/missing_natural_config/);
  assert.throws(()=>natural('[natural_entrances]\nenabled=false\nenabled=true'),/ambiguous_natural_config/);
});
test('dry overlay uses the baseline plus only grass, v11 and enabled',()=>{
  assert.deepEqual(overlays([pack(planned)],defaults).risks,[]);
  assert.deepEqual(overlays([],defaults).risks.sort(),['catalog_closed','height_unverified','missing_grass','missing_v11','tiers_unverified']);
  const check=(key,value)=>overlays([pack({...planned,[key]:value})],defaults).risks;
  assert.ok(check(settings,{...planned[settings],external_site_batch:'external_sites_v10'}).includes('missing_v11'));
  assert.ok(check(settings,{...planned[settings],respawn_roster:{}}).includes('catalog_override'));
  assert.ok(check(type,{...planned[type],logical_height:256}).includes('height_unverified'));
  assert.ok(check(dim,{...planned[dim],generator:{}}).includes('height_unverified'));
  assert.ok(check(tiers,{schema:1,share_percent:16}).includes('tiers_unverified'));
  assert.throws(()=>check(settings,null),/invalid_settings/);
});
test('pack order, hidden resources, replacement village pools and bridge overrides fail closed',()=>{
  for(const [key,expected] of [[settings,'duplicate_overlay'],['data/minecraft/worldgen/template_pool/village/plains/houses.json','unreviewed_worldgen'],
    ['data/born_in_chaos_v1/structures/infernal_pumpkin.nbt','unreviewed_worldgen'],
    ['data/expedition_bridge/expedition_tech/other.json','bridge_overlay'],
    ['data/minecraft/tags/functions/load.json','automatic_functions'],['pack.mcmeta','pack_filter_or_overlay']]){
    const altered=pack({[key]:{filter:{block:[]}}});
    for(const layers of [[pack(planned),altered],[altered,pack(planned)]])
      assert.ok(overlays(layers,defaults).risks.includes(expected),key);
  }
});
