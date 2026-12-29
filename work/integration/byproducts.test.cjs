'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const {sources}=require('./economy.cjs'),{offers}=require('./circular.cjs');
const {audit,lumber,chain,furnace,distill,buyers,scrap,refeed}=require('./byproducts.cjs');
const src=sources(),built=assemble(),stock=offers(src),supply=chain(src);
const drift=(tail,change)=>({...src,read:key=>{
  const r=structuredClone(src.read(key));
  if(key.endsWith('/'+tail+'.json'))change(r);
  return r;
}});

test('three same-ID sawmill edits only, with a reversible switch and no new item or station',()=>{
  const built=require('./asset-history.cjs').release(33),off=require('./asset-history.cjs').release(33,{industrial_returns:false});
  const old=require('../../outputs/联动试用版-v0.13.0/文件清单.json').files;
  assert.equal(off.files.size,old.length+27);
  assert.equal(built.files.size,old.length+30);
  assert.deepEqual(off.items,built.items);
  const mod=built.modules.find(m=>m.id==='industrial_returns');
  for(const key of Object.keys(mod.resources))assert(!off.files.has(key));
  for(const key of Object.keys(mod.jeiInfo))assert(!off.jeiInfo.has(key));
  for(const f of old){
    assert(off.files.has(f.path));
    if(f.path.includes('/data/')||f.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(built.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
  }
});

test('scan all saw recipes including stripped alternatives and distinguish losses from true reversals',()=>{
  assert.deepEqual(lumber(src,built),{saws:72,directCycles:3,patched:3,bladeReferences:1});
  for(const mutate of [r=>r.energy++,r=>r.result.count++,r=>r.secondaries.push({output:{item:'minecraft:stick'}})]){
    const bad=assemble(),path=Object.keys(require('./modules/industrial_returns.json').resources)[0];
    const row=bad.files.get(path),r=JSON.parse(row.content);
    mutate(r); row.content=JSON.stringify(r);
    assert.throws(()=>lumber(src,bad));
  }
  assert.throws(()=>lumber(drift('crafting/stairs_treated_wood_horizontal',r=>r.result.count=6),built));
  assert.throws(()=>lumber(drift('crafting/treated_wood_vertical_from_slab',r=>r.result.count=2),built));
});

test('nine coal have distinct block and loose yields, 125 mB spout cannot also fill an 8-board craft',()=>{
  const loose=distill(supply,9,0,40,true),block=distill(supply,9,1,40,true);
  assert.equal(loose.ticks,16200);
  assert.deepEqual([loose.oil,loose.boards,block.ticks,block.oil,block.boards],[4500,36,16200,5000,40]);
  const hand=distill(supply,9,0,40,false);
  assert.deepEqual([hand.boards,hand.oilLeft,hand.planksLeft],[32,500,8]);
  for(let n=0;n<=64;n++)for(let b=0;b<=Math.floor(n/9);b++)for(const spout of [true,false]){
    for(const planks of [0,1,7,8,21,64,512]){
      const r=distill(supply,n,b,planks,spout);
      assert.equal(r.loose+r.blocks*9,n);
      assert.equal(r.ticks,n*1800);
      assert.equal(r.boards+r.planksLeft,planks);
      assert.equal(r.oilLeft+r.boards*125,n*500+b*500);
      assert(r.oilLeft>=0&&r.planksLeft>=0);
      if(!spout)assert.equal(r.boards%8,0);
    }
  }
  assert.throws(()=>distill(supply,8,1,8,false));
});

test('unused heat decays when idle, no phantom refuelling after the input queue empties',()=>{
  const burn=supply.coke_block.burn,time=supply.steelTime;
  assert.deepEqual(furnace(burn,time,[[9,0],[1,0]]),{loaded:1,steel:10,slag:10,waste:0,heat:0});
  assert.deepEqual(furnace(burn,time,[[9,0],[1,12000]]),{loaded:2,steel:10,slag:10,waste:1200,heat:10800});
  assert.equal(furnace(burn,time,[[9,0],[1,1]]).loaded,2);
  assert.equal(furnace(supply.charcoal.burn,time,[[1,0]]).loaded,4);
  assert.equal(furnace(supply.coke.burn,time,[[9,0]]).loaded,9);
  for(let n=1;n<=64;n++)assert.equal(furnace(burn,time,Array.from({length:n},()=>[1,0])).loaded,Math.ceil(n/10));
});

test('secondary, smelting, pressing, creosote and fuel drift require a review',()=>{
  for(const [recipe,mutate] of [
    ['crusher/gravel',r=>r.secondaries[0].chance=1],['crusher/slag',r=>r.result.count=2],
    ['crusher/coke_block',r=>r.result.count++],['blastfurnace/fuel_coke',r=>r.time++],
    ['blastfurnace/steel_block',r=>r.slag.count++],['cokeoven/charcoal',r=>r.creosote=500],
    ['crafting/treated_wood_horizontal',r=>r.key.b.amount=500],
    ['filling/compat/immersiveengineering/treated_wood_in_spout',r=>r.ingredients[1].amount--],
    ['crushing/compat/immersiveengineering/coke_block',r=>r.results.push(r.results[0])]
  ])assert.throws(()=>chain(drift(recipe,mutate)),recipe);
});

test('joint sales require external wood, distinct delivery lots and separate buyer stock',()=>{
  const price=buyers(stock);
  assert.deepEqual(price,{treatedWood:[4,2],coalCoke:[8,4]});
  const lot=distill(supply,9,1,40,true);
  const boards=lot.boards,coal=lot.blocks*9+lot.loose;
  const sale=(wood,coke)=>Math.min(16,Math.floor(boards/wood))+Math.min(16,Math.floor(coal/coke));
  assert.equal(sale(1,1),25);
  assert.equal(sale(price.treatedWood[1],price.coalCoke[1]),18);
  assert.equal(sale(price.treatedWood[0],price.coalCoke[0]),11);
  assert.equal(distill(supply,9,1,0,true).boards,0);
  const wrong=structuredClone(stock);
  wrong.find(x=>x.key==='coalCoke').xp++;
  assert.throws(()=>buyers(wrong));
});

test('scrap trade ceiling holds with retained loose grains across 1–64 purchases and mixed returns',()=>{
  const rows=scrap(src,built,stock);
  assert.equal(rows.length,10);
  assert.equal(Math.max(...rows.map(r=>r.units)),48);
  assert.deepEqual(rows.find(r=>r.item.endsWith('wirecoil_steel')).bill,{steel:2,aluminum:2});
  assert(rows.every(r=>r.peak<1));
  const raised=assemble(); raised.recipes.press_wire_copper.result.count=3;
  assert.throws(()=>scrap(src,raised,stock));
  const bonus=assemble(); bonus.recipes.recover_wirecoil_steel.results[1].count++;
  assert.throws(()=>scrap(src,bonus,stock));
});

test('feeding back an entire stack terminates despite pooling leftovers in every round',()=>{
  assert.deepEqual(refeed(8,2400),{left:8,passes:0,batches:0,pressFE:0,arcFE:0,wearPerElectrode:0});
  for(let n=9;n<=256;n++){
    const r=refeed(n,2400);
    assert.equal(r.left,8);
    assert.equal(r.batches,n-8);
    assert.equal(r.arcFE,(n-8)*102400);
    assert.equal(r.wearPerElectrode,(n-8)*200);
  }
  assert.throws(()=>refeed(9,2400,5),/non-decreasing/);
  assert.equal(audit(src,built,stock).reprocessed.batches,56);
});

const ie='immersiveengineering:';
const probe=require('./supply-probe.cjs');
// Simulate the exposed API from locked source JSON and the actual three replacements.
// No machine is started. Any attempt to roll a secondary fails the positive fixture.
function login(mutate=()=>{}){
  const classes={},lines=[];
  const stack=(id,n=1)=>({id,getCount:()=>n,isEmpty:()=>false});
  const lazy=x=>({get:()=>stack(x.item||src.tags[x.tag||x.base_ingredient.tag][0],x.count)});
  const list=entries=>({size:()=>entries.length,get:i=>entries[i]});
  const tables={sawmill:'SawmillRecipe',coke_oven:'CokeOvenRecipe',crusher:'CrusherRecipe',blast_furnace_fuel:'BlastFurnaceFuel'};
  for(const [kind,name] of Object.entries(tables)){
    const table=[];
    for(const [key,text] of src.data)if(key.startsWith('data/immersiveengineering/recipes/')){
      const r=JSON.parse(built.files.get('kubejs/'+key)?.content??text);
      if(r.type!==ie+kind)continue;
      const id=key.slice(5,-5).replace('/recipes/',':');
      table.push({id,r});
    }
    const find=(level,input)=>{
      const selected=table.find(({r})=>[r.input].flat().some(x=>x.item===input.id||src.tags[x.tag]?.includes(input.id)));
      if(!selected)return null;
      const {id,r}=selected;
      const second=r.secondaries||[];
      const item={getId:()=>id,output:lazy(r.result),time:r.time,creosoteOutput:r.creosote,
        getTotalProcessEnergy:()=>r.energy,secondaryStripping:list(second.filter(v=>v.stripping).map(x=>lazy(x.output))),
        secondaryOutputs:list(second.filter(v=>!v.stripping).map(x=>kind==='crusher'?
          {stack:()=>lazy(x.output),chance:()=>Math.fround(x.chance)}:lazy(x.output)))};
      mutate(input.id,item);
      return item;
    };
    classes[name]={findRecipe:find,getBlastFuelTime:(l,i)=>find(l,i).time};
  }
  classes.NonNullList={withSize:()=>[]};
  classes.ArcFurnaceRecipe={findRecipe:()=>null};
  require('node:vm').runInNewContext(probe.script(),{
    Java:{loadClass:k=>classes[k.split('.').pop()]},PlayerEvents:{loggedIn:fn=>fn({server:{overworld:()=>({})}})},
    console:{info:s=>lines.push(s)},Item:{of:stack}
  });
  return lines.join('\n');
}

test('isolated supply probe reads actual source-backed fixtures with all 21 responses and no production script',()=>{
  assert.deepEqual(probe.result(login()),{checked:21,changes:[]});
  for(const [path,row] of built.files)if(path.endsWith('.js'))assert(!row.content.includes('MOZU_SUPPLY_'));
});
test('supply reader flags changed secondary outputs, lookup errors and rejected stale sessions',()=>{
  const log=login((id,r)=>{
    if(id===ie+'treated_wood_horizontal')r.secondaryOutputs={size:()=>1,get:()=>({get:()=>({id:ie+'dust_wood',getCount:()=>1})})};
    if(id===ie+'slag')throw Error('fixture');
  });
  const bad=probe.result(log);
  assert.equal(bad.changes.length,2);
  assert(bad.changes.some(x=>x.observed[0]==='lookup_failed'));
  const [a,b]=log.split('\n');
  assert.throws(()=>probe.result(log+'\n'+a));
  assert.throws(()=>probe.result(a+'\n'+b.replace('"stamp":"','"stamp":"wrong')));
  assert.throws(()=>probe.result(log.replace('"saw"','"oven"')));
  assert.throws(()=>probe.result(log.replace('"rows":[','"rows":[[], ')));
});
