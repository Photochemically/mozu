'use strict';
// Only the checked originals and existing project sources are inputs. Never read a world.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const src=require('../../external-loot-review/sources.cjs');
const {build}=require('../../loot-valuation/build-injections.cjs');
const {analyzeTable}=require('../../loot-valuation/loot-table.cjs');
const prices=require('../../loot-price-review/prices.json').items;
const tiers=require('../../bridge/src/main/resources/b4/tiers-v1.json');
const prior=require('../../external-loot-review/results.json');
const resource=path.resolve(__dirname,'../../bridge/src/main/resources/b4/exterior-v1.json');
const results=path.join(__dirname,'results.json');
const wrap='expedition:city_wrappers/';
const v='minecraft:chests/';
const round=n=>Math.round(1e6*n)/1e6;
const rates=[
  [0.25,'poisonous_potato fern large_fern grass tall_grass snowball snow_block crimson_roots oak_planks'],
  [0.5,'moss_block pumpkin acacia_sapling spruce_sapling sweet_berries yellow_dye egg crimson_fungus soul_torch candle smooth_stone stone_bricks wooden_axe wooden_pickaxe'],
  [1,'acacia_log birch_log dark_oak_log jungle_log mangrove_log oak_log spruce_log black_wool brown_wool gray_wool light_gray_wool amethyst_shard crimson_nylium fire_charge flower_pot furnace packed_ice prismarine_crystals sculk soul_sand spruce_sign stone_axe stone_pickaxe tripwire_hook'],
  [2,'bone_block cooked_porkchop fishing_rod glowstone'],
  [4,'blue_ice disc_fragment_5 goat_horn sculk_sensor'],
  [5,'chain'],
  [6,'piglin_banner_pattern sculk_catalyst'],
  [8,'echo_shard sentry_armor_trim_smithing_template ward_armor_trim_smithing_template wild_armor_trim_smithing_template shears'],
  [12,'bell light_weighted_pressure_plate golden_hoe'],
  [16,'heart_of_the_sea silence_armor_trim_smithing_template'],
  [40,'lodestone']
];
const extra=new Map();
for(const [points,line] of rates)for(const name of line.split(' ')) {
  const id='minecraft:'+name;
  assert(!src.valueOf(id)&&!prices[id]&&!extra.has(id),id);
  extra.set(id,points);
}
function policy(id) {
  const suffix=id.slice(v.length);
  if(id.startsWith(wrap)||id.startsWith('lostcities:chests/'))
    return [id.endsWith('/raildungeonchest')?'rail':'city','overworld'];
  if(!id.startsWith(v)||['spawn_bonus_chest','jungle_temple_dispenser'].includes(suffix))return null;
  if(suffix.startsWith('village/')||suffix==='igloo_chest')return ['village','overworld'];
  if(suffix==='end_city_treasure')return ['end','the_end'];
  if(suffix.startsWith('bastion_'))return [suffix==='bastion_treasure'?'vault':'bastion','the_nether'];
  if(suffix==='nether_bridge')return ['fortress','the_nether'];
  if(suffix==='ruined_portal')return ['ruin','overworld','the_nether'];
  if(suffix.startsWith('ancient_city')||suffix==='woodland_mansion')return ['deep','overworld'];
  if(['shipwreck_treasure','buried_treasure'].includes(suffix))return ['cache','overworld'];
  if(/^(stronghold_|jungle_temple|pillager_outpost|desert_pyramid)/.test(suffix))return ['guarded','overworld'];
  return ['field','overworld'];
}
const limits={village:44,field:84,guarded:100,ruin:94,city:100,rail:130,cache:140,deep:155,
  fortress:125,bastion:170,vault:320,end:190};
function resolved() {
  const tables=src.effectiveTables(build());
  // A translated name does not change count. Keep exploration_map and both resulting item ids.
  const map=tables.get(v+'shipwreck_map').pools[0].entries[0];
  assert.equal(map.name,'minecraft:map');
  assert.deepEqual(map.functions.map(f=>f.function),['minecraft:exploration_map','minecraft:set_name']);
  assert.deepEqual(map.functions[1],{function:'minecraft:set_name',name:{translate:'filled_map.buried_treasure'}});
  map.functions=map.functions.slice(0,1);
  return {tables,variants:[false,true].map(include=>src.shipScenario(tables,include))};
}
function generate() {
  const {tables,variants}=resolved();
  const roots={},unit36={},supplement=new Set(),rows=[];
  const sources=[...tables.keys()].filter(k=>policy(k)).sort();
  const resolve=id=>src.valueOf(id)?.value??prices[id]?.value??extra.get(id);
  for(const id of sources) {
    const [profile,...hosts]=policy(id);
    const rule={profile,hosts:hosts.map(x=>'minecraft:'+x)};
    const scenarios=(id===src.ship||id===wrap+'minecraft/chests/shipwreck_supply'?variants:[tables]).map(set=>{
      const stats=analyzeTable(set,id);
      assert(stats.complete,id+': '+[...stats.warnings].join(','));
      let total=0;
      const watch=[];
      for(const [item,s] of stats.items) {
        const price=resolve(item);
        assert(Number.isFinite(price)&&price>0&&Number.isInteger(price*36),id+' '+item+' '+price);
        if(extra.has(item))supplement.add(item);
        unit36[item]=price*36;
        total+=price*s.expected;
        if(tiers.restricted.includes(item))watch.push({id:item,expected:round(s.expected),chance:round(s.atLeastOnce)});
      }
      return {mean:round(total),distinct:stats.items.size,watch};
    });
    roots[id]=rule;
    if(id.startsWith(wrap)) {
      const pools=tables.get(id).pools;
      assert.equal(pools.length,2);
      assert.deepEqual(pools.map(p=>[p.rolls,p.entries.length,p.entries[0].name]),
        [[1,1,id.slice(wrap.length).replace('/',':')],[1,1,profile==='rail'?'expedition:rail_bonus':'expedition:city_bonus']]);
    }
    rows.push({id,profile,limit:limits[profile],scenarios});
  }
  assert.equal(supplement.size,extra.size);
  assert.equal(rows.length,78);
  unit36['minecraft:filled_map']=unit36['minecraft:map'];
  unit36['minecraft:enchanted_book']=unit36['minecraft:book'];
  // Modifier-only items do not appear in the static base-table draws.
  const field={
    'minecraft:shield':unit36['minecraft:iron_ingot']+6*unit36['minecraft:oak_planks'],
    'minecraft:turtle_helmet':10*36,
    'enigmaticlegacy:enigmatic_eye':2*36,
    'enigmaticlegacy:astral_fruit':24*36
  };
  for(const [id,cost] of Object.entries(field)) {
    assert(!Object.hasOwn(unit36,id)&&!src.valueOf(id)&&!prices[id]&&!Object.hasOwn(tiers.items,id),id);
    assert(Number.isSafeInteger(cost)&&cost>0,id);
    unit36[id]=cost;
  }
  // Plain OTHER equipment is deliberately passed through by the pocket budget.
  // Carry over only the corresponding known affix bases for the exterior pilot.
  for(const slot of ['boots','helmet','leggings']){
    const id='minecraft:chainmail_'+slot, row=tiers.items[id];
    assert(!Object.hasOwn(unit36,id) && row?.group==='other' && row.cost>0 && row.cost===row.wear,id);
    unit36[id]=row.cost;
  }
  const sorted=x=>Object.fromEntries(Object.entries(x).sort(([a],[b])=>a<b?-1:a>b?1:0));
  const baselines=prior.samples.filter(r=>r.role==='full').map(old=>{
    const value=rows.find(r=>r.id===old.table).scenarios[0].mean;
    const computed=old.pending.reduce((n,p)=>n+p.expected*resolve(p.item),old.knownValue);
    assert(Math.abs(value-computed)<0.0002,old.id);
    return {id:old.table,before:old.knownValue,completeBase:value,newItems:old.pending.length};
  });
  return {rules:{version:1,scale:36,limits,roots,unit36:sorted(unit36)},
    report:{schema:1,provisional:sorted(Object.fromEntries(extra)),baselines,rows}};
}
if(require.main===module) {
  const {rules,report}=generate();
  if(process.argv[2]==='--write')for(const [file,value] of [[resource,rules],[results,report]])
    fs.writeFileSync(file,JSON.stringify(value,null,2)+'\n');
  console.log(Object.keys(rules.roots).length,Object.keys(rules.unit36).length,Object.keys(report.provisional).length);
  console.table(report.baselines);
}
module.exports={generate,policy,results,resource,resolved};
