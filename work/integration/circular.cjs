'use strict';
// Scoped upper bounds for the locked IE trade lots -> material -> IE purchase routes.
// Each paid lot costs at least one emerald even under max discount. Ignore energy and rounding.
const assert=require('node:assert/strict');
const path=require('node:path');
const {execFileSync}=require('node:child_process');
const {batch,contract,sources}=require('./economy.cjs');
const {assemble}=require('./build.cjs');
const ie='immersiveengineering:', v='minecraft:', ee='enigmaticlegacy:', dd='dimdoors:';
const recipe=(src,ns,name)=>src.read('data/'+ns.slice(0,-1)+'/recipes/'+name+'.json');
const native=(src,name)=>recipe(src,ie,name);
const metals=['steel','aluminum','copper','electrum'];
function offers(src) {
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith('ImmersiveEngineering-')));
  const javap=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const code=execFileSync(javap,['-p','-c','-classpath',jar,'blusunrize.immersiveengineering.common.world.Villages$Events',
    'blusunrize.immersiveengineering.common.world.Villages$TradeListing'],{encoding:'utf8'});
  const listing=code.split('class blusunrize.immersiveengineering.common.world.Villages$TradeListing ').at(-1);
  assert.match(listing,/float 0\.05f\s+\d+: putfield[^\n]+priceMultiplier/);
  return code.split('Villages.').filter(b=>/^(ITEMS_FOR_ONE_EMERALD|ONE_ITEM_FOR_EMERALDS|EMERALD_FOR_ITEM):/.test(b)).map(b=>{
    const block=b.split('InterfaceMethod java/util/List.add')[0];
    const counts=[...block.matchAll(/\b(?:iconst_|bipush\s+)(\d+)/g)].map(m=>Number(m[1]));
    return {mode:b.split(':')[0],key:[...block.matchAll(/Field [\w/$]+\.(\w+):/g)].map(m=>m[1]).join('.'),
      range:counts.slice(0,2),uses:counts[2],xp:counts[3],
      multiplier:block.includes('TradeListing.setMultiplier')?Number(block.match(/float (\d+\.\d+)f/)?.[1]):0.05};
  });
}

function prices(src,stock){
  const limits=(key,mode='ITEMS_FOR_ONE_EMERALD')=>{
    const rows=stock.filter(r=>r.key===key&&r.mode===mode);
    assert.equal(rows.length,1,key);
    const [lo,hi]=rows[0].range;
    assert(Number.isInteger(lo)&&lo>0&&Number.isInteger(hi)&&hi>=lo,key);
    return [lo,hi];
  };
  const buys=['STEEL.ingot','aluminumWire','copperWire','electrumWire','HEMP_FABRIC']
    .map(k=>limits(k,'EMERALD_FOR_ITEM'));
  assert.deepEqual(buys,[[3,6],[4,8],[8,16],[6,12],[8,12]]);
  const lots=new Map(), value=new Map();
  for(const metal of metals){
    const wire=ie+'wire_'+metal,tag='forge:wires/'+metal;
    const press=native(src,'metalpress/wire_'+metal);
    assert.deepEqual(press.input,{tag:'forge:ingots/'+metal});
    assert.deepEqual(press.result,{base_ingredient:{tag},count:2});
    assert.deepEqual(src.tags[tag],[wire]);
    const saw=recipe(src,'create:','cutting/compat/immersiveengineering/wire_'+metal);
    assert.deepEqual(batch(saw),{components:['#forge:plates/'+metal],result:{item:wire,count:2}});
    // One steel ingot or one wire of each other metal buys at most one emerald.
    const n=metal==='steel'?1:2;
    value.set(ie+'nugget_'+metal,n);
    for(const id of src.tags['forge:ingots/'+metal])value.set(id,n*9);
    if(metal!=='steel')value.set(wire,9);
  }
  for(const [name,metal] of [['steel','steel'],['alu','aluminum']]){
    const base=name+'_scaffolding_',lot=limits(base.slice(0,-1).toUpperCase()+'.STANDARD')[1];
    const frame=batch(native(src,'crafting/'+base+'standard'));
    assert.deepEqual(frame.result,{item:ie+base+'standard',count:6});
    assert.deepEqual(frame.components.sort(),['ingots','rods'].flatMap(t=>Array(3).fill('#forge:'+t+'/'+metal)));
    const types=['standard','grate_top','wooden_top'];
    for(const [index,type] of types.entries()){
      const prev=types[(index+2)%3],item=ie+base+type;
      assert.deepEqual(batch(native(src,'crafting/'+base+type+'_from_'+prev)),
        {components:[ie+base+prev],result:{item}});
      lots.set(item,lot);
    }
  }
  for(const metal of ['copper','electrum','steel']){
    const coil=batch(native(src,'crafting/wirecoil_'+metal));
    const wires=Array(4).fill('#forge:wires/'+metal);
    if(metal==='steel')wires.fill('#forge:wires/aluminum',0,2);
    assert.deepEqual(coil.components.sort(),[...wires,'#forge:rods/wooden'].sort());
    assert.deepEqual(coil.result,{item:ie+'wirecoil_'+metal,count:4});
    lots.set(coil.result.item,limits('WIRE_COILS.'+metal.toUpperCase())[1]);
  }
  assert.deepEqual(limits('COMPONENT_STEEL','ONE_ITEM_FOR_EMERALDS'),[1,3]);
  lots.set(ie+'component_steel',1);
  return {lots,value};
}

// Units are ninths of an emerald. Never count an unknown metal as zero or assume
// a dynamic recipe absent merely because its JSON is missing.
function exposure({lots,value},{item,required,returned}){
  if(!lots.has(item)||!returned.length||returned.some(([id])=>!value.has(id)))
    return {item,state:'unpriced'};
  const units=lots.get(item)*returned.reduce((sum,[id,count])=>sum+value.get(id)*count,0);
  const paid=9*required;
  return {item,units,paid,state:units>=paid?'review':'below'};
}
function site(src,built,stock){
  const book=prices(src,stock),rows=[],seen=new Set();
  const recipes=[...Object.keys(built.modules.find(m=>m.id==='site_recovery').recipes),'recycle_component_steel'];
  for(const id of recipes){
    const r=built.recipes[id],item=r.ingredients[0].item;
    assert.equal(r.type,'create:crushing');
    assert.deepEqual(r.ingredients,[{item}]);
    assert(!seen.has(item));
    seen.add(item);
    const metal=item.includes('alu_scaffolding')?'aluminum':item.includes('wirecoil_')?item.split('_').pop():'steel';
    const expected=[[ie+'nugget_'+metal,item.includes('steel_scaffolding')?2:item.endsWith('component_steel')?4:1]];
    if(item.endsWith('wirecoil_steel'))expected.push([ie+'nugget_aluminum',1]);
    assert.deepEqual(r.results,expected.map(([item,count])=>({item,count})));
    const row=exposure(book,{item,required:1,returned:expected});
    assert.equal(row.state,'below',item+' reaches break-even or is unpriced');
    rows.push(row);
  }
  assert.deepEqual(seen,new Set(book.lots.keys()));
  return rows;
}

function fees(built){
  const orders=contract(built,'refit').orders,requests=contract(built,'demand').demand;
  const bills=[
    ['engineer',v+'iron_nugget',18,'create:iron_sheet',2],
    ['machinist',ie+'nugget_steel',18,ie+'component_steel',1],
    ['electrician',ie+'nugget_electrum',9,ie+'wire_electrum',2],
    ['outfitter',ie+'hemp_fiber',8,ie+'hemp_fabric',1],
    ['gunsmith','create:brass_nugget',36,'create:brass_sheet',4]
  ];
  assert.equal(orders.length,bills.length);
  for(const [job,input,n,output,count] of bills){
    const advanced=['machinist','gunsmith'].includes(job);
    const offer=orders.find(o=>o.job===job);
    assert.deepEqual(offer,{job,input:{item:input,count:n},result:{item:output,count},
      level:advanced?4:2,uses:advanced?2:4,xp:advanced?10:5,emeralds:advanced?2:1});
    assert(!requests.some(o=>o.support.item===output||o.goods.item===output));
  }
  return {full:orders.reduce((s,o)=>s+o.emeralds*o.uses,0),floor:orders.reduce((s,o)=>s+o.uses,0)};
}

function metallurgy(src,built){
  const r=built.recipes;
  const inputs=recipe=>batch(recipe.additives?{...recipe,inputs:[recipe.input,...recipe.additives]}:recipe);
  const expect=(row,list,out,n=1)=>{
    const {components,result}=inputs(row);
    assert.deepEqual(components.sort(),list.slice().sort());
    assert.deepEqual(result,n===1?{item:out}:{item:out,count:n});
  };
  const pearl=v+'ender_pearl',rift=dd+'rift_pearl',gold='#forge:ingots/gold',alloy='silentgear:azure_electrum_ingot';
  expect(recipe(src,dd,'tesselating/stable_fabric'),Array(4).fill(dd+'world_thread'),dd+'stable_fabric');
  expect(recipe(src,dd,'tesselating/rift_pearl'),[pearl,dd+'stable_fabric'],rift);
  assert.deepEqual(src.tags['forge:ender_pearls'],[pearl]);
  const base=[...Array(4).fill('#forge:ingots/azure_silver'),gold];
  for(const route of ['mixing','arc']){
    expect(r['azure_electrum_'+route],[...base,gold,'#forge:ender_pearls'],alloy);
    expect(r['rift_electrum_'+route],[...base,rift],alloy);
  }
  const rod=recipe(src,ee,'ender_rod');
  assert.deepEqual(batch(rod).components.sort(),batch(r.astral_rod_mixing).components.sort());
  assert.deepEqual(rod.result,batch(r.astral_rod_mixing).result);
  expect(r.rift_rod_weaving,batch(rod).components.map(id=>id===pearl?rift:id),ee+'ender_rod',3);
  assert.deepEqual([r.rift_rod_weaving.type,r.rift_rod_weaving.weavingtime],['dimdoors:shaped_tesselating',500]);
  const kit=r.assemble_azure_kit;
  assert.deepEqual(batch(r.astral_azure_kit).components.sort(),batch(kit).components.map(id=>id===v+'end_rod'?ee+'ender_rod':id).sort());
  assert.deepEqual(r.astral_azure_kit.result,kit.result);
  const ore=recipe(src,ee,'etherium_ingot');
  expect(r.etherium_arc,[ore.ingredient.item],ore.result);
  const evil=recipe(src,ee,'evil_ingot'),ench=recipe(src,ee,'enchanter_pearl');
  assert.deepEqual(inputs(r.evil_ingot_arc).components.sort(),batch(evil).components.sort());
  assert.deepEqual(r.evil_ingot_arc.conditions,evil.conditions);
  assert.deepEqual(inputs(r.evil_ingot_arc).result,evil.result);
  const dust=batch(ench).components.filter(id=>id!==v+'blaze_powder');
  assert.equal(dust.length,5);
  expect(r.infused_enchanter_pearl,[...dust,'apotheosis:gem_dust'],ench.result.item);
  assert.deepEqual(r.infused_enchanter_pearl.conditions,[...ench.conditions,{type:'apotheosis:module',module:'adventure'}]);
  for(const [name,fe,ticks] of [['rift_electrum_arc',64000,125],['etherium_arc',102400,200],['evil_ingot_arc',204800,400]]){
    const a=r[name];
    assert.deepEqual([a.type,a.energy,a.time,a.slag,a.secondaries],['immersiveengineering:arc_furnace',fe,ticks,undefined,undefined]);
  }
  for(const [name,heat] of [['rift_electrum_mixing','heated'],['astral_rod_mixing','heated'],['infused_enchanter_pearl','superheated']])
    assert.deepEqual([r[name].type,r[name].heatRequirement],['create:mixing',heat]);
}
module.exports={offers,prices,site,fees,metallurgy,exposure};
if(require.main===module){
  const src=sources(),built=assemble(),stock=offers(src);
  metallurgy(src,built);
  const report={fees:fees(built),recovery:site(src,built,stock)};
  if(process.argv.length>2){
    assert.equal(process.argv[2],'--read');
    const probe=require('./arc-probe.cjs');
    const {hits}=probe.result(require('node:fs').readFileSync(process.argv[3],'utf8'));
    const book=prices(src,stock);
    report.dynamic=hits.map(hit=>({...hit,...exposure(book,hit)}));
    if(report.dynamic.some(r=>r.state!=='below'))process.exitCode=2;
  }
  console.log(JSON.stringify(report,null,2));
}
