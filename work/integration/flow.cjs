'use strict';
const assert=require('node:assert/strict');
const {sources,contract,batch,trace}=require('./economy.cjs');
const {prices,offers}=require('./circular.cjs');
const {assemble}=require('./build.cjs');
const v='minecraft:',c='create:',ie='immersiveengineering:',dd='dimdoors:';
const native=(src,key)=>src.read('data/'+key.replace(':','/recipes/')+'.json');
const units=(n,id)=>Array(n).fill(id);
function bill(recipe,inputs,item,count=1) {
  const {components,result}=batch(recipe);
  assert.deepEqual(components.sort(),[...inputs].sort(),item+' inputs');
  assert.deepEqual({count:1,...result},{item,count},item+' yield');
}

// Compare the paid solid and fluid bill, without assigning a price to power, heat or labour.
function parity(src,built) {
  const r=built.recipes, metals={iron:v+'iron_nugget',brass:c+'brass_nugget',copper:ie+'nugget_copper'};
  for(const [metal,key] of Object.entries({iron:v+'iron_nugget',brass:c+'crafting/materials/brass_nugget_from_decompacting',
    copper:ie+'crafting/copper_ingot_to_nugget_copper'})){
    bill(native(src,key),[metal==='brass'?'#forge:ingots/brass':v+metal+'_ingot'],metals[metal],9);
    bill(native(src,c+'pressing/'+metal+'_ingot'),['#forge:ingots/'+metal],c+metal+'_sheet');
    if(metal==='brass')continue;
    const press=r['press_scrap_'+metal];
    assert.deepEqual([press.type,press.mold,press.energy],[ie+'metal_press',ie+'mold_plate',2400]);
    bill(press,units(9,metal==='iron'?metals.iron:'#forge:nuggets/copper'),ie+'plate_'+metal);
  }
  assert.deepEqual([...src.tags['forge:nuggets/copper']].sort(),[c+'copper_nugget',metals.copper]);
  for(const [id,original,n] of [['bill_whisk','kinetics/whisk',1],['bill_brass_hand','kinetics/brass_hand',1],
    ['bill_electron_tubes','materials/electron_tube',3]]){
    const {components,result}=batch(native(src,c+'crafting/'+original));
    assert.equal(result.count??1,1);
    const items=components.flatMap(input=>input.startsWith('#forge:plates/')?units(9,metals[input.split('/')[1]]):[input]);
    assert.deepEqual([r[id].type,r[id].category],[ie+'blueprint','components']);
    bill(r[id],Array(n).fill(items).flat(),result.item,n);
  }
  const fabric=native(src,dd+'tesselating/stable_fabric');
  bill(fabric,units(4,dd+'world_thread'),dd+'stable_fabric');
  bill(r.press_stable_fabric,batch(fabric).components,dd+'stable_fabric');
  assert.equal(r.press_stable_fabric.type,c+'compacting');
  const fiber=batch(r.astral_fiber_mixing);
  assert.equal(fiber.components.filter(i=>i===dd+'stable_fabric').length,2);
  bill(r.direct_astral_fiber,fiber.components.flatMap(i=>i===dd+'stable_fabric'?batch(fabric).components:[i]),
    fiber.result.item,fiber.result.count);
  const base=native(src,'apotheosis:sigil_of_withdrawal'), withdraw=r.basin_withdrawal;
  for(const mix of [r.direct_astral_fiber,withdraw])assert.deepEqual([mix.type,mix.heatRequirement],[c+'mixing','heated']);
  assert.deepEqual(withdraw.conditions,base.conditions);
  const {components,result}=batch(base);
  assert.equal(components.filter(i=>i===v+'lava_bucket').length,1);
  assert.deepEqual(withdraw.ingredients.filter(i=>i.fluid),[{amount:1000,fluid:v+'lava',nbt:{}}]);
  bill({...withdraw,ingredients:withdraw.ingredients.filter(i=>!i.fluid)},components.filter(i=>i!==v+'lava_bucket'),result.item,result.count);
}

function shop(src,built){
  const orders=['careers','refit'].flatMap(k=>contract(built,k).orders);
  const demand=contract(built,'demand').demand;
  // The common buyback has a single bill regardless of which of five residents offers it.
  if(built.modules.some(m=>m.id==='field_barter'))
    demand.push({...contract(built,'barter'),job:'all',level:1});
  const {lots}=prices(src,offers(src));
  return {orders,demand,lots,seeds:[...orders.map(o=>o.result.item),...lots.keys()]};
}

// Deliberately optimistic: ignore quantities, chances, conditions and intermediate sequenced steps.
// This scans known item edges, not scripted trades, NBT, machine fuel or the entire game economy.
function scan(src,built,{seeds,demand},extra=[],closed=true,followSequence=false) {
  const {rules,reachable,via}=trace(src,built,[...seeds,...extra],true,followSequence);
  const goods=[],pairs=[];
  for(const id of [v+'emerald',v+'emerald_block'])assert(!reachable.has(id),'direct currency route via '+via.get(id)?.recipe);
  for(const d of demand){
    if(!reachable.has(d.goods.item))continue;
    const key=d.job+d.level;
    goods.push(key);
    if(reachable.has(d.support.item))pairs.push(key);
  }
  if(closed)assert.deepEqual(pairs,[],'potential closed sale: '+pairs.join(', '));
  return {rules,items:reachable.size,goods,pairs};
}

function margins(src,built,{orders,demand,lots}){
  const r=built.recipes, wire=ie+'wirecoil_copper', iron=v+'iron_nugget', brass=c+'brass_nugget';
  bill(r.recover_wirecoil_copper,[wire],ie+'nugget_copper');
  bill(r.finish_plate_iron,[c+'iron_sheet'],ie+'plate_iron');
  bill(native(src,ie+'blueprint/component_iron'),['#forge:plates/iron','#forge:plates/iron','#forge:ingots/copper'],ie+'component_iron');
  bill(native(src,ie+'crafting/string'),units(3,'#forge:fiber_hemp'),v+'string');
  for(const [id,metal,n,paid] of [['whisk',iron,18,45],['brass_hand',brass,16,36],['component_iron',iron,8,18]]){
    bill(r['recycle_'+id],[(id==='component_iron'?ie:c)+id],metal,n);
    assert(n<paid);
  }
  bill(r.recycle_brass_funnel,[c+'brass_funnel'],brass,2);
  const sale=(item,n,support,q)=>{
    const matches=demand.filter(d=>d.goods.item===item);
    assert.equal(matches.length,1);
    const [d]=matches;
    assert.deepEqual([d.goods.count,d.support],[n,{item:v+support,count:q}]);
    return d.emeralds;
  };
  // Amortised floor pays just one emerald per order. Compare to a fresh job with no saved surplus.
  const lot=(item,needed,mult=1)=>{
    const rows=orders.filter(o=>o.result.item===item);
    assert.equal(rows.length,1);
    const size=rows[0].result.count*mult;
    return [needed/size,Math.ceil(needed/size)*rows[0].emeralds];
  };
  const sheet=n=>lot(c+'iron_sheet',n);
  const bounds={};
  function check(name,payout,...inputs){
    const floor=inputs.reduce((n,b)=>n+b[0],0),fresh=inputs.reduce((n,b)=>n+b[1],0);
    assert(floor>=payout,name+' fees undercut payout');
    bounds[name]={floor,fresh,payout};
  }
  const coil=lots.get(wire);
  check('copper',sale(ie+'plate_copper',5,'redstone',4),[45/coil,Math.ceil(45/coil)]);
  check('iron',sale(ie+'plate_iron',4,'coal',4),sheet(4));
  check('component',sale(ie+'component_iron',2,'glass',6),sheet(4));
  check('tubes',sale(c+'electron_tube',3,'glass',6),sheet(3),lot(c+'polished_rose_quartz',3));
  check('whisk',sale(c+'whisk',1,'coal',4),sheet(5));
  const hand=sale(c+'brass_hand',1,'redstone',6);
  check('funnelToHand',hand,lot(c+'brass_funnel',36,2));
  // Direct refits can earn one at maximum discount, but consume real brass, alloy and redstone.
  const refit=orders.find(o=>o.result.item===c+'brass_sheet');
  assert.deepEqual(refit.input,{item:brass,count:36});
  const [floor,fresh]=lot(c+'brass_sheet',4);
  assert(hand<=fresh && hand-floor<=1);
  bounds.handRefit={floor,fresh,payout:hand};
  assert.equal(sale(ie+'hemp_fiber',18,'string',4),1);
  assert.equal(sale(dd+'stable_fabric',2,'leather',2),3);
  return bounds;
}
function audit(src=sources(),built=assemble()){
  parity(src,built);
  const stock=shop(src,built);
  return {fees:margins(src,built,stock),store:scan(src,built,stock),
    workshop:scan(src,built,stock,[v+'iron_nugget',c+'brass_nugget',ie+'nugget_copper',dd+'world_thread',c+'andesite_alloy']),
    supplied:scan(src,built,stock,stock.orders.map(o=>o.input.item),false),
    assembled:scan(src,built,stock,stock.orders.map(o=>o.input.item),false,true)};
}
module.exports={audit,shop,scan,parity,margins};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
