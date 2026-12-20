'use strict';
// Immutable expansion. Keep original settlement prices, rates and target bindings intact.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {inputs,report}=require('../stages.cjs');
const {policy,measure,odds}=require('../budget.cjs');
const {category}=require('../large/allocate.cjs');
const {pricing}=require('../large/pricing.cjs');
const {encode,sizeOf}=require('../analyze.cjs');
const {target:old}=require('../settlement/derive.cjs');
const base=require(old),file=path.join(path.dirname(old),'tiers-v1.json');
const tech=['create:zinc_ingot','immersiveengineering:coal_coke','create:cogwheel','immersiveengineering:wire_copper',
  'create:iron_sheet','immersiveengineering:ingot_aluminum','create:brass_ingot','immersiveengineering:component_iron',
  'create:brass_sheet','immersiveengineering:plate_steel','create:electron_tube','immersiveengineering:component_steel',
  'create:sturdy_sheet','immersiveengineering:plate_electrum'];
const known=['dungeons_arise:bandit_towers','dungeons_arise:shiraz_palace'];
const idList=x=>[...new Set(x)].sort();

function derive() {
  const maps=inputs(),evidence=report(...maps);
  assert.deepEqual(evidence,require('../results.json').stageEvidence,'Refresh and review WDA evidence first');
  const prices=pricing(),sources=maps.map(t=>measure(t,prices.economic));
  const skipped=[],targets={},tables={},items={},found=new Set();
  for(const {target,positiveTiers,roots} of evidence.groups) {
    assert.deepEqual(positiveTiers,[1,2,3,4,5]);
    if(!roots.length){skipped.push(target);continue;}
    if(known.includes(target)){
      assert.deepEqual([...roots].sort(),Object.keys(base.tables).filter(r=>r.split('/')[1]===target.split(':')[1]).sort());
      continue;
    }
    const name=target.split(':')[1];
    const spec=require('../../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons/'+name+'.json');
    assert.equal(spec.target,target);
    const size=spec.encounter_size!==undefined || policy.sizeFallback[target]!==undefined?sizeOf(target):null;
    targets[target]={size,roots};
    for(const root of roots) {
      assert(root.startsWith('dungeons_arise:chests/') && !base.tables[root] && !tables[root],root);
      const versions=sources.map(get=>get(root));
      for(const v of versions)for(const id of v.items.keys())found.add(id);
      const priority=/(?:_treasure(?:_big)?|_elite)$/.test(root);
      const hit=Object.fromEntries(odds.map(k=>[k,Math.max(...versions.map(v=>v.hit[k]))]));
      assert(Object.values(hit).every(p=>p>=0 && p<=1));
      tables[root]={priority,hit};
    }
  }
  for(const {from,to} of evidence.repairs) {
    assert(!tables[from] && !base.tables[from]);
    const target='dungeons_arise:'+to.split('/')[1];
    assert(known.includes(target)?base.tables[to]:targets[target]?.roots.includes(to),to);
  }
  assert.deepEqual(skipped,['dungeons_arise:coliseum','dungeons_arise:wishing_well']);
  const economic=name=>prices.economic('minecraft:'+name);
  const fe=economic('iron_ingot'),au=economic('gold_ingot');
  const extra={
    stone_pickaxe:['bulk',1],iron_hoe:['bulk',2*fe+2*economic('stick')],
    fishing_rod:['other',3*economic('stick')+2*economic('string')],
    netherite_hoe:['apex',economic('netherite_ingot')+economic('diamond_hoe')],
    wither_skeleton_skull:['apex',24],iron_ore:['bulk',fe],gold_ore:['bulk',au],
    raw_iron_block:['bulk',9*fe],cauldron:['bulk',7*fe],redstone_block:['workshop',9*economic('redstone')],
    sentry_armor_trim_smithing_template:['secondary',8],wild_armor_trim_smithing_template:['secondary',8]
  };
  for(const [key,[group,value]] of Object.entries(extra)) {
    const id='minecraft:'+key;
    assert(found.has(id) && prices.economic(id)===undefined && value>0,id);
    if(key.endsWith('_hoe')) {
      const recovered=prices.recovered.get(id).materials;
      assert.equal(Object.entries(recovered).reduce((n,[k,c])=>n+prices.economic(k)*c,0),value,id);
    }
    if(category(id,prices)!=='other')assert.equal(category(id,prices),group,id);
  }
  for(const id of idList(found)) {
    if(base.items[id])continue;
    const patch=id.startsWith('minecraft:')?extra[id.slice(10)]:null;
    const group=patch?.[0]??category(id,prices);
    if(group==='other' && !patch && !id.startsWith('minecraft:chainmail_'))continue;
    const cost=(patch?.[1]??prices.economic(id))*36,wear=(patch?.[1]??prices.replacement(id))*36;
    const salvage=prices.recovered.get(id)?.materials['minecraft:diamond']??0;
    assert([cost,wear,salvage].every(Number.isSafeInteger) && cost>=wear && wear>0 && salvage>=0,id);
    items[id]={group,cost,wear,salvage};
  }
  const bonuses=Object.fromEntries(tech.map(id=>[id,prices.economic(id)]));
  assert(Object.values(bonuses).every(n=>Number.isInteger(n) && n>0));
  const restricted=idList([...policy.growth,...policy.apex,...Object.keys(policy.convertibleSources)
    .filter(k=>policy.growth.includes(policy.convertibleSources[k]))]);
  // Keep unobserved apex identities on the same budget if a later modifier appends one.
  // This does not create any new draw, and is not evidence these items occur naturally.
  const injectionOnly=[];
  for(const id of restricted) {
    if(!found.has(id))injectionOnly.push(id);
    if(!items[id] && !base.items[id]) {
      assert(!found.has(id) && policy.apex.includes(id),id);
      const mats=prices.recovered.get(id)?.materials;
      const value=mats?Object.entries(mats).reduce((sum,[item,n])=>sum+n*prices.economic(item),0):
        id==='minecraft:netherite_block'?9*economic('netherite_ingot'):
        id==='minecraft:totem_of_undying'?40:prices.economic(id);
      assert(value>0 && Number.isSafeInteger(value*36),id);
      items[id]={group:'apex',cost:value*36,wear:value*36,salvage:mats?.['minecraft:diamond']??0};
    }
    assert(['growth','apex'].includes((items[id]??base.items[id])?.group),id);
  }
  const capacities=Object.fromEntries(Object.entries(policy.sizeUnits).map(([k,x])=>[k,policy.mainChestUpper.map(n=>n*x*36)]));
  return {version:1,scale:36,targets,skipped,capacities,tables,items,restricted,injectionOnly,bonuses};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const data=derive();
  if(args.length)fs.writeFileSync(file,encode(data));
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(file)));
  for(const k of ['targets','tables','items','restricted','bonuses'])console.log(k,Object.keys(data[k]).length);
}
module.exports={derive,file,known};
