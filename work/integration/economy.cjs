'use strict';
// Scoped economic checks for the pinned integration. No prices are inferred for arbitrary tags or modded trades.
const assert=require('node:assert/strict');
const {originals}=require('./materials.cjs');
const {assemble}=require('./build.cjs');
const c='create:', ie='immersiveengineering:', v='minecraft:', ap='apotheosis:';
const cash=v+'emerald';
const metals={iron:v+'iron_nugget',steel:ie+'nugget_steel',brass:c+'brass_nugget'};
const contract=(built,name)=>JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/'+name+'.json').content);
const byModule=(built,id)=>Object.fromEntries(Object.keys(built.modules.find(m=>m.id===id).recipes).map(k=>[k,built.recipes[k]]));
function batch(r) {
  const required=r.pattern?[...r.pattern.join('')].filter(ch=>ch!==' ').map(ch=>r.key[ch])
      : r.inputs || r.ingredients || [r.input];
  const components=required.flatMap(entry=>{
    const n=entry.count??1, input=entry.base_ingredient??entry;
    assert(Number.isSafeInteger(n)&&n>0&&n<=64);
    assert(input.item?!input.tag:!!input.tag);
    return Array(n).fill(input.item||'#'+input.tag);
  });
  const result=r.result??r.results?.[0];
  assert(result?.item && (!r.results || r.results.length===1) && result.chance===undefined);
  return {components,result};
}
function listSales(built) {
  const orders=contract(built,'careers').orders;
  const demand=contract(built,'demand').demand;
  const jobs=['engineer','machinist','electrician','outfitter','gunsmith'];
  assert.deepEqual([orders.length,demand.length],[15,10]);
  const offered=new Set([cash,v+'emerald_block',...orders.map(o=>o.result.item)]);
  const all=[];
  for(const job of jobs) {
    const sales=orders.filter(o=>o.job===job), requests=demand.filter(o=>o.job===job);
    assert.deepEqual([...sales,...requests].map(o=>o.level).sort(),[1,2,3,4,5]);
    const maximum=requests.reduce((n,row)=>n+row.emeralds*row.uses,0);
    const cost=sales.reduce((n,row)=>n+row.emeralds*row.uses,0);
    const floor=sales.reduce((n,row)=>n+row.uses,0);
    for(const row of requests) {
      assert(row.support.item!==row.goods.item && !offered.has(row.support.item) && !offered.has(row.goods.item));
      assert(row.emeralds<=(row.level===2?1:3)&&row.uses<=(row.level===2?4:2));
      for(const n of [row.emeralds,row.uses,row.support.count,row.goods.count])assert(Number.isInteger(n)&&n>=1&&n<=64);
    }
    for(const row of sales)assert(!offered.has(row.input.item));
    all.push({job,maximum,baseSpend:cost,discountFloor:floor});
  }
  return {all,orders,demand};
}

// One unit denotes one nugget of the principal metal. Value extra ingredients and FE at zero.
// This deliberately compares against the least costly known source, including full-batch commissions.
function recovery(src,built,orders) {
  const read=path=>src.read('data/'+path.replace(':','/recipes/')+'.json');
  const output=new Map();
  const add=(id,route,metal,units,n)=>{
    assert([units,n].every(x=>Number.isSafeInteger(x)&&x>0));
    if(!output.has(id))output.set(id,[]);
    output.get(id).push({route,metal,units,n});
  };
  for(const metal of ['brass','steel']){
    const decomposition=read(metal==='brass'?c+'crafting/materials/brass_nugget_from_decompacting':ie+'crafting/ingot_steel_to_nugget_steel');
    assert.deepEqual(decomposition.result,{item:metals[metal],count:9});
    const composition=batch(read(metal==='brass'?c+'crafting/materials/brass_ingot_from_compacting':ie+'crafting/nugget_steel_to_ingot_steel'));
    assert.equal(composition.components.length,9);
    assert(composition.components.every(x=>x===metals[metal]||x==='#forge:nuggets/'+metal));
    assert(src.tags['forge:ingots/'+metal].includes(composition.result.item));
    assert.equal(composition.result.count??1,1);
  }
  for(const metal of ['iron','steel','brass']){
    const recipe=read(metal==='steel'?ie+'metalpress/plate_steel':c+'pressing/'+metal+'_ingot');
    assert.deepEqual(recipe.input??recipe.ingredients[0],{tag:'forge:ingots/'+metal});
    const plate=recipe.result??recipe.results[0];
    assert.deepEqual(plate,metal==='steel'?{tag:'forge:plates/steel'}:{item:c+metal+'_sheet'});
  }
  for(const source of ['log','wood']){
    const {components,result}=batch(read(c+'item_application/brass_casing_from_'+source));
    assert.equal(components.filter(x=>x==='#forge:ingots/brass').length,1);
    assert.deepEqual(result,{item:c+'brass_casing'});
  }
  const producers=new Map();
  function price(recipe,route,metal) {
    const {components,result}=batch(recipe);
    const n=components.filter(x=>x==='#forge:plates/'+metal||x==='#forge:ingots/'+metal
      || (metal==='brass' && x===c+'brass_casing')).length;
    const nuggets=components.filter(x=>x===metals[metal]).length;
    add(result.item,route,metal,n*9+nuggets,result.count??1);
    producers.set(route,result.item);
  }
  for(const m of ['iron','steel']){
    for(const prefix of ['blueprint','crafting']){
      const route=ie+prefix+'/component_'+m;
      price(read(route),route,m);
    }
    price(built.recipes['mechanical_'+m],'expedition:mechanical_'+m,m);
  }
  for(const name of ['kinetics/whisk','kinetics/brass_hand','kinetics/mechanical_crafter','logistics/brass_funnel']){
    const key=c+'crafting/'+name;
    price(read(key),key,name.endsWith('whisk')?'iron':'brass');
  }
  if(built.modules.some(m=>m.id==='depot_lines')){
    const recipe=built.recipes.depot_brass_funnel;
    assert.deepEqual(batch(recipe).result,{item:c+'brass_funnel',count:2});
    price(recipe,'expedition:depot_brass_funnel','brass');
  }
  if(built.modules.some(m=>m.id==='scrap_components')){
    price(built.recipes.bill_whisk,'expedition:bill_whisk','iron');
    price(built.recipes.bill_brass_hand,'expedition:bill_brass_hand','brass');
  }
  if(built.modules.some(m=>m.id==='scrap_parts')){
    for(const metal of ['iron','steel']){
      const id='bill_component_'+metal;
      price(built.recipes[id],'expedition:'+id,metal);
    }
  }
  // A dismantled part has already cost at least the cheapest batch of that part.
  // Count only embedded units, never credit surrounding casing or charge the hammer twice.
  if(built.modules.some(m=>m.id==='machine_workshop')){
    const machines=require('./exchange/src/main/resources/machine-costs.json');
    for(const row of machines.filter(e=>[ie+'component_iron',ie+'component_steel'].includes(e.part))){
      const key='strip_machine_'+row.id.split(':')[1],r=built.recipes[key];
      assert.equal(r.type,v+'crafting_shapeless');
      assert.deepEqual(r.ingredients,[{type:'forge:nbt',item:row.id},{item:ie+'hammer'}]);
      assert.deepEqual(r.result,{item:row.part,count:1});
      const origin=batch(read(row.recipe));
      assert.equal(origin.result.item,row.id);
      const original=origin.components.filter(id=>id===row.part).length;
      const returned=(origin.result.count??1)*r.result.count;
      assert(original>=returned && returned>0);
      // A stripped conveyor pays the same component even when assembled in the logistics line.
      const alternate=built.recipes['depot_'+row.id.split(':')[1]];
      if(alternate){
        const paid=batch(alternate);
        assert.equal(paid.result.item,row.id);
        assert.equal(paid.result.count??1,origin.result.count??1);
        assert.equal(paid.components.filter(id=>id===row.part).length,original);
      }
      const sources=output.get(row.part).filter(s=>!s.route.startsWith('expedition:strip_machine_'));
      const floor=Math.min(...sources.map(s=>s.units/s.n));
      assert.equal(floor,18);
      const route='expedition:'+key;
      add(row.part,route,sources[0].metal,original*floor,returned);
      producers.set(route,row.part);
    }
  }
  const conversions=[];
  for(const order of orders.filter(row=>output.has(row.result.item))){
    assert([c+'brass_casing',c+'brass_ingot'].includes(order.input.item));
    add(order.result.item,'order:'+order.job,'brass',order.input.count*9,order.result.count);
    conversions.push(order.result.item);
  }
  assert.deepEqual(conversions.sort(),[c+'brass_funnel',c+'mechanical_crafter']);
  const routes=[], covered=new Set();
  for(const [id,r] of Object.entries(byModule(built,'workshop_recovery'))){
    assert.equal(r.type,c+'crushing');
    assert(Number.isInteger(r.processingTime)&&r.processingTime>=100);
    const input=r.ingredients[0].item;
    assert.deepEqual(r.ingredients,[{item:input}]);
    assert(output.has(input)&&!covered.has(input),'unexpected or duplicate recovery '+id);
    covered.add(input);
    const sources=output.get(input),metal=sources[0].metal;
    const count=r.results[0].count;
    assert.deepEqual(r.results,[{item:metals[metal],count}]);
    assert(Number.isInteger(count)&&count>=1);
    for(const source of sources){
      assert.equal(metal,source.metal);
      assert(count*source.n*2<=source.units,'recovers more than half from '+source.route);
    }
    // One steel component may cost just one emerald. Even at one ingot per resale, require a net loss.
    if(metal==='steel')assert(count<9,'steel resale loop');
    const sale=orders.find(o=>o.result.item===input);
    routes.push({input,metal,count,sources,returnedPerSale:sale?count*sale.result.count:null});
  }
  assert.equal(covered.size,6);
  const native=scan(src,built,orders,covered,producers);
  return {routes,native};
}

// Resolve literal item inputs and only tags whose full flat list is available to this reader.
// Dynamic recycling, predicates on gear and NBT, and runtime additions are not treated as a negative result.
function scan(src,built,orders,covered,producers) {
  const target=new Set([...orders.map(o=>o.result.item),...covered]);
  const hits=[],unknownTags=new Set();
  let checked=0;
  const inputTypes=new Set([v+'smelting',v+'blasting',ie+'crusher',ie+'arc_furnace',ie+'hammer_crushing',
    c+'crushing',c+'milling','silentgear:salvaging',ap+'salvaging']);
  function check(node,key){
    if(!node || typeof node!=='object')return;
    if(target.has(node.item))hits.push([key,node.item]);
    if(node.tag && typeof node.tag==='string'){
      if(!src.tags[node.tag])unknownTags.add(node.tag);
      else for(const item of src.tags[node.tag])if(target.has(item))hits.push([key,item]);
    }
    for(const value of Object.values(node))check(value,key);
  }
  for(const [path,text] of src.data){
    if(!path.includes('/recipes/'))continue;
    const key=path.slice(5,-5).replace('/recipes/',':');
    const doc=JSON.parse(text);
    for(const out of Array.isArray(doc.results)?doc.results:[doc.result]) {
      const item=typeof out==='string'?out:out?.item;
      if(covered.has(item))assert.equal(producers.get(key),item,'unpriced source '+key);
    }
    if(!inputTypes.has(doc.type))continue;
    checked++;
    check([doc.input,doc.ingredient,doc.inputs,doc.ingredients],key);
  }
  for(const [key,recipe] of Object.entries(built.recipes)){
    for(const out of recipe.results??[recipe.result])if(covered.has(out?.item))
      assert.equal(producers.get('expedition:'+key),out.item,'unpriced integration source '+key);
  }
  assert.deepEqual(hits,[],'additional recovery route needs review');
  return {targets:target.size,checked,unknownTags:unknownTags.size};
}


// Union all static suppliers, including optional members. A replacement cannot be used to assume a risk away.
// Runtime conditions, tag removals and injected recipes still need the server probe.
function sources({lootTables}={}){
  const path=require('node:path');
  const {archive}=require('../l13/audit-lib.cjs');
  const src=originals(), groups=new Map();
  const root=path.join(__dirname,'../l13/gradle-cache/caches/forge_gradle');
  const platform=[
    [process.env.MOZU_MC_JAR||path.join(root,'minecraft_repo/versions/1.20.1/client.jar'),
      '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f'],
    [process.env.MOZU_FORGE_JAR||path.join(root,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10',src.files[0]),
      'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1']
  ];
  const mods=require('../mod-audit/manifest.json').map(pin=>[path.join(process.env.MOZU_MODS_DIR,pin.file),pin.sha256.toLowerCase()]);
  for(const [file,hash] of [...platform,...mods]){
    const jar=archive(file);
    assert.equal(jar.sha256,hash,path.basename(file));
    for(const key of jar.names){
      if(lootTables && /^data\/[^/]+\/loot_tables\/.*\.json$/.test(key))
        lootTables.set(path.basename(file)+'/'+key,jar.read(key).toString('utf8'));
      if(/^data\/[^/]+\/recipes\/.*\.json$/.test(key)){
        const text=jar.read(key).toString('utf8');
        if(!src.data.has(key))src.data.set(key,text);
        else if(src.data.get(key)!==text)src.data.set('variant/'+src.data.size+'/'+key,text);
      }
      const match=key.match(/^data\/([^/]+)\/tags\/items\/(.+)\.json$/);
      if(!match)continue;
      const name=match[1]+':'+match[2], values=JSON.parse(jar.read(key)).values;
      if(!groups.has(name))groups.set(name,new Set());
      for(const entry of values)groups.get(name).add(typeof entry==='string'?entry:entry.id);
    }
  }
  const missing=new Set(),tags=Object.create(null);
  function resolve(name,stack=[]){
    if(tags[name])return tags[name];
    if(!groups.has(name)){ missing.add(name);return []; }
    assert(!stack.includes(name),'recursive tag '+name);
    const set=new Set();
    for(const item of groups.get(name)){
      if(item.startsWith('#'))for(const ref of resolve(item.slice(1),[...stack,name]))set.add(ref);
      else set.add(item);
    }
    return tags[name]=[...set].sort();
  }
  for(const name of groups.keys())resolve(name);
  return {...src,tags,archives:platform.length+mods.length,missing:[...missing].sort()};
}

// Upper bound for the supported recipe subset. Ignore quantities, conditions and chance, so any reachable
// second-slot item requires review, even if producing a full batch at a profit would be impractical.
// Keep a permissive pass and a second pass that requires each real assembly step.
// Only the external inputs are charged; repeated incomplete workpieces are not free outputs.
function assemblyBill(recipe) {
  const {loops,sequence,transitionalItem:partial,ingredient}=recipe;
  assert(Number.isSafeInteger(loops)&&loops>0&&loops<=64 && Array.isArray(sequence)
      && sequence.length>0&&sequence.length<=32&&partial?.item&&ingredient,'unreadable sequence');
  const bill=[ingredient];
  for(let repeat=0;repeat<loops;repeat++) for(const step of sequence){
    assert(['create:deploying','create:filling','create:pressing'].includes(step.type),'new step needs review');
    const [work,...supplies]=step.ingredients;
    assert.deepEqual(work,partial);
    assert.deepEqual(step.results,[partial]);
    assert.equal(supplies.length,step.type==='create:pressing'?0:1);
    for(const x of supplies){
      if(x.fluid){
        assert(Number.isSafeInteger(x.amount)&&x.amount>0);
        bill.push({item:'@fluid/'+x.fluid,amount:x.amount});
      }else bill.push(x);
    }
  }
  return bill;
}
function trace(src,built,seeds,expandTags=false,followSequence=false){
  const reachable=new Set(seeds), via=new Map();
  const edges=[];
  function add(r,id){
    let ins;
    if(r.pattern && Array.isArray(r.pattern) && r.key)ins=Object.values(r.key);
    else ins=r.ingredients??r.inputs??(r.ingredient?[r.ingredient]:r.input?[r.input,...(r.additives||[])]:[]);
    if(followSequence && r.type==='create:sequenced_assembly') ins=assemblyBill(r);
    if(!Array.isArray(ins)||!ins.length)return;
    function choices(input){
      if(!input)return [];
      if(Array.isArray(input))return input.flatMap(choices);
      if(input.base_ingredient)return choices(input.base_ingredient);
      if(input.item)return [input.item];
      return src.tags[input.tag]||[];
    }
    const requirements=ins.map(choices);
    if(requirements.some(opts=>!opts.length))return;
    const outputs=[r.result,...(Array.isArray(r.results)?r.results:[]),...(Array.isArray(r.secondaries)?r.secondaries:[])]
      .map(out=>typeof out==='string'?out:out?.item??out?.output?.item).filter(Boolean);
    if(expandTags)for(const out of [r.result,...(Array.isArray(r.results)?r.results:[])])
      if(out?.tag||out?.base_ingredient)outputs.push(...choices(out));
    if(outputs.length)edges.push({id,requirements,outputs});
  }
  for(const [key,text] of src.data)if(key.includes('/recipes/'))add(JSON.parse(text),key);
  for(const [key,recipe] of Object.entries(built.recipes))add(recipe,'expedition:'+key);
  let bound=0;
  while(bound<reachable.size){
    bound=reachable.size;
    for(const edge of edges)if(edge.requirements.every(opts=>opts.some(x=>reachable.has(x))))
      for(const item of edge.outputs)if(!reachable.has(item)){
        via.set(item,{recipe:edge.id,inputs:edge.requirements.map(opts=>opts.find(x=>reachable.has(x)))});
        reachable.add(item);
      }
  }
  return {rules:edges.length,reachable,via};
}
function circulation(src,built,orders,demand){
  const seeds=orders.map(o=>o.result.item);
  const {reachable,rules}=trace(src,built,seeds);
  for(const id of [cash,v+'emerald_block',...demand.map(d=>d.goods.item)])
    assert(!reachable.has(id),'closed return from commissions to '+id);
  return {rules,derived:[...reachable].filter(id=>!seeds.includes(id)).sort()};
}

function audit(src=sources(),built=assemble()) {
  const {orders,demand,all}=listSales(built);
  const {routes,native}=recovery(src,built,orders);
  const paths=circulation(src,built,orders,demand);
  return {archives:src.archives,paths,shops:all,recovery:routes,native,orders:orders.length,requests:demand.length};
}
module.exports={audit,batch,contract,sources,circulation,trace,assemblyBill};
if(require.main===module) console.log(JSON.stringify(audit(),null,2));
