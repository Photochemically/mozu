'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const {audit,counts}=require('./farm-audit.cjs');
function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const current=release(67),previous=release(66);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const {bill}=require('./base-audit.cjs');
const mc='minecraft:',ie='immersiveengineering:',cr='create:';
const vanilla=name=>read('minecraft',name);
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('farm_'));
const recipe=id=>current.recipes['farm_'+id];
const tags=new Map();
function tag(id){
  if(tags.has(id))return tags.get(id);
  const members=new Set();
  const file='data/'+id.replace(':','/tags/items/')+'.json';
  for(const source of [...Object.values(jars),forge]){
    if(!source.names.includes(file))continue;
    const r=JSON.parse(source.read(file));
    assert(!r.replace,file);
    for(const value of r.values){
      assert.equal(typeof value,'string',file);
      if(value.startsWith('#'))for(const child of tag(value.slice(1)))members.add(child);
      else members.add(value);
    }
  }
  assert(members.size,id);
  tags.set(id,members);
  return members;
}

const plain=x=>x.item||'#'+x.tag;
const sum=(r,id)=>r.ingredients.filter(x=>x.item===id).length;
const orders=current.modules.find(m=>m.id==='farm_orders').resources['kubejs/data/expedition/expedition_exchange/farm.json'];

test('resolve real input and product models, tag families, shelf items and stock',()=>{
  const {seen,items}=audit(current,read);
  assert.equal(seen.size,22);
  assert.equal(current.jeiInfo.size-previous.jeiInfo.size,23);
  assert.deepEqual(current.items,previous.items);
  assert.deepEqual(current.book,previous.book);
  assert.deepEqual(current.materials,previous.materials);
  for(const [key,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[key],r,key);
  for(const [,r] of selected){
    for(const x of [r.input,r.result,r.stripped,...(r.ingredients||[]),...(r.results||[]),...(r.secondaries||[]).map(s=>s.output)].filter(Boolean)){
      if(x.tag)for(const member of tag(x.tag))items.add(member);
      else if(x.item)items.add(x.item);
      else assert(x.fluidTag||x.fluid);
    }
  }
  for(const m of current.modules.filter(m=>Object.hasOwn(counts,m.id))){
    for(const id of Object.keys({...m.jeiInfo,...m.tooltips}))items.add(id);
  }
  for(const o of [...orders.orders,...orders.demand])
    for(const b of [o.input,o.result,o.support,o.goods].filter(Boolean))items.add(b.item);
  for(const key of items){
    const [mod,name]=key.split(':');
    assert(jars[mod]?.names.includes('assets/'+mod+'/models/item/'+name+'.json'),key);
  }
});

test('kitchen feeds preserve the milk, honey and dough equivalents and do not issue containers',()=>{
  const source=read('create','crafting/curiosities/cake');
  assert.deepEqual(bill(source).sort(),['minecraft:milk_bucket','#forge:eggs','#forge:dough',mc+'sugar',mc+'sugar'].sort());
  assert.equal(vanilla('sugar_from_honey_bottle').result.count,3);
  assert.equal(read('create','emptying/honey_bottle').results.find(r=>r.fluid).amount,250);
  assert.deepEqual(bill(vanilla('pumpkin_pie')).sort(),['minecraft:pumpkin','minecraft:sugar','minecraft:egg'].sort());
  for(const [path,key,fluid] of [['forge/honey','honey_pies','create:honey'],['forge/milk','cake','minecraft:milk'],
    ['forge/plantoil','fertilizer',ie+'plantoil']]){
    const [mod,tagName]=path.split('/');
    const file='data/'+mod+'/tags/fluids/'+tagName+'.json';
    const values=[...Object.values(jars),forge].filter(j=>j.names.includes(file)).flatMap(j=>JSON.parse(j.read(file)).values);
    assert(values.some(x=>(x.id||x)===fluid),path);
    assert.equal(recipe(key).ingredients.at(-1).fluidTag,mod+':'+tagName);
    assert.equal(recipe(key).heatRequirement,'heated');
  }
  for(const [id,r] of selected){
    assert(!/bucket|honey_bottle|glass_bottle/.test(JSON.stringify(r)),id);
    if(r.type==='create:mixing')assert.equal(r.ingredients.filter(x=>x.fluid||x.fluidTag).length,
      ['farm_campfire','farm_lead','farm_smoker','farm_cookie'].includes(id)?0:1,id);
  }
});

test('native costs for apiary, tool, fire, paper and utensils survive machine conversion',()=>{
  for(const [id,old] of Object.entries({hive:'beehive',pumpkin_light:'jack_o_lantern',brush:'brush',bowls:'bowl',
    composter:'composter',lead:'lead',campfire:'campfire',smoker:'smoker',candle:'candle'})){
    const expected=vanilla(old),r=recipe(id);
    assert.deepEqual(r.ingredients.filter(x=>x.item||x.tag).map(plain).sort(),bill(expected).sort(),id);
    assert.deepEqual(r.results,[{item:expected.result.item,count:expected.result.count||1}]);
  }
  assert.deepEqual([...tag('forge:dusts/wood')],[ie+'dust_wood']);
  assert.equal(read('create','pressing/sugar_cane').results[0].item,mc+'paper');
});

test('stews spend exactly one bowl and real vegetables and accept only their own raw variants',()=>{
  const beet=recipe('beet');
  assert.equal(sum(beet,mc+'carrot')+sum(beet,mc+'beetroot'),bill(vanilla('beetroot_soup')).length-1);
  for(const colour of ['red','brown']){
    const rabbit=recipe('rabbit_'+colour);
    const hand=bill(vanilla('rabbit_stew_from_'+colour+'_mushroom')).map(k=>k.replace('cooked_','').replace('baked_',''));
    assert.deepEqual(rabbit.ingredients.slice(0,-1).map(plain).sort(),hand.sort());
    assert.equal(sum(recipe('stew_'+colour),mc+colour+'_mushroom'),2);
  }
  const soups=selected.filter(([,r])=>r.ingredients?.some(x=>x.item===mc+'bowl'));
  assert.equal(soups.length,5);
  for(const [,r] of soups){
    assert.equal(sum(r,mc+'bowl'),1);
    assert.equal(r.heatRequirement,'heated');
    assert.equal(r.results.length,1);
    assert.equal(r.results[0].count,1);
    assert.equal(r.ingredients.at(-1).amount,250);
  }
});

test('plant oil and sawmill output use one-way bills without a second seed roll',()=>{
  const saw=recipe('carve');
  assert.deepEqual(saw.result,saw.stripped);
  assert.equal(saw.secondaries.length,1);
  assert.equal(saw.secondaries[0].stripping,true);
  assert.deepEqual(saw.secondaries[0].output,vanilla('pumpkin_seeds').result);
  const seeds=saw.secondaries[0].output.count;
  const oil=read('immersiveengineering','squeezer/pumpkin_seeds');
  assert(seeds*oil.fluid.amount<recipe('fertilizer').ingredients.at(-1).amount);
  assert.equal(read('immersiveengineering','squeezer/hemp_seeds').fluid.amount,120);
  assert.equal(read('immersiveengineering','cloche/wheat').results[1].item,mc+'wheat_seeds');
  assert.deepEqual(recipe('flour').secondaries,[]);
  assert.equal(recipe('dough').fluid.amount,1000);
});

test('fixed second slots and two-use commissions keep finished stock out of the buyback lists',()=>{
  const results=orders.orders.map(o=>o.result.item);
  for(const d of orders.demand){
    assert.equal(d.level,2);
    assert.equal(d.uses,2);
    assert.equal(d.emeralds,1);
    assert(!results.includes(d.support.item)&&!results.includes(d.goods.item));
    assert(d.goods.count>=16);
  }
  assert.equal(orders.demand[2].goods.count,4*vanilla('cookie').result.count);
  assert.equal(orders.demand[2].goods.count,4*recipe('cookie').results[0].count);
  assert.deepEqual(bill(vanilla('cookie')).sort(),[mc+'wheat',mc+'cocoa_beans',mc+'wheat'].sort());
  assert.equal(vanilla('dried_kelp').result.count,9);
  for(const [key,name] of [['baked_potato','potato'],['dried_kelp','kelp']]){
    const r=vanilla(key+'_from_smoking');
    assert.equal(r.ingredient.item,mc+name);
    assert.equal(r.result,mc+key);
    assert.equal(r.cookingtime,100);
  }
  for(const [key,result] of [['ruin','honeyed_apple'],['dive','chocolate_glazed_berries']]){
    const prior=current.recipes['field_bottle_'+key];
    assert.equal(prior.results[0].item,cr+result);
    assert.equal(prior.fluid.amount,250);
    assert.equal(read('create','filling/'+result).ingredients[1].amount,250);
  }
});

test('no competing raw machine slot, straight reuse of a basin bill or square packing inside a press batch',()=>{
  const native=[];
  for(const j of Object.values(jars))for(const file of j.names.filter(k=>/^data\/[^/]+\/recipes\/.*\.json$/.test(k)))
    native.push(JSON.parse(j.read(file)));
  const existing=[...native,...Object.values(previous.recipes)];
  for(const [key,r] of selected){
    for(const old of existing.filter(x=>x.type===r.type)){
      if(r.input){
        if(r.fluid && r.fluid.tag!==old.fluid?.tag)continue;
        assert.notDeepEqual(old.input,r.input,key);
      }else if(Array.isArray(old.ingredients)){
        const signature=x=>x.map(y=>JSON.stringify(y)).sort();
        assert.notDeepEqual(signature(old.ingredients),signature(r.ingredients),key);
      }
    }
    if(r.type!=='create:compacting')continue;
    const units=new Map();
    for(const x of r.ingredients.filter(x=>x.tag||x.item))for(const member of x.tag?tag(x.tag):[x.item])
      units.set(member,(units.get(member)||0)+1);
    for(const old of native.filter(x=>x.type==='minecraft:crafting_shaped')){
      const layout=old.pattern.join('');
      if(![4,9].includes(layout.length)||new Set(layout).size!==1)continue;
      const cell=old.key[layout[0]];
      if(cell?.item)assert((units.get(cell.item)||0)<layout.length,key+' '+cell.item);
    }
  }
});
test('independent modules and JEI switches never overwrite historical resources or leave stray entries',()=>{
  const off=Object.fromEntries(Object.keys(counts).map(id=>[id,false]));
  const legacy=release(67,off);
  assert.deepEqual(legacy.files,previous.files);
  assert.deepEqual(legacy.modules,previous.modules);
  const {createHash}=require('node:crypto');
  const old=require('./build.cjs').assemble({version:'0.66.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.66.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const file of saved)
    assert.equal(createHash('sha256').update(old.files.get(file.path).content).digest('hex'),file.sha256,file.path);
  for(const [id,n] of Object.entries(counts)){
    const single=release(67,{...off,[id]:true});
    assert.equal(audit(single,read).seen.size,n);
    assert.equal(Object.keys(single.recipes).length,Object.keys(previous.recipes).length+n);
    for(const file of single.files.values())for(const owner of file.modules)assert(!Object.hasOwn(counts,owner)||owner===id);
  }
  const noCareers={career_orders:false,master_outfits:false,master_books:false,precision_supply:false};
  assert.throws(()=>release(67,noCareers),/farm_orders requires enabled module career_orders/);
  const solo=release(67,{...noCareers,farm_orders:false});
  assert(!solo.files.has('kubejs/data/expedition/expedition_exchange/farm.json'));
  assert(!solo.jeiInfo.has(mc+'wheat_seeds'));
  assert.deepEqual(solo.recipes.farm_cookie,current.recipes.farm_cookie);
  const noJei=release(67,{jei_information:false});
  assert.equal(noJei.jeiInfo.size,0);
  assert.deepEqual(noJei.recipes,current.recipes);
});

test('reject reduced inputs, excess byproducts, missing heat, unsafe containers or shifted offer prices',()=>{
  for(const [name,change] of [
    ['flour',r=>r.energy=0],['carve',r=>delete r.stripped],['carve',r=>r.secondaries[0].stripping=false],
    ['dough',r=>r.fluid.amount=1],['fertilizer',r=>r.ingredients.pop()],['cake',r=>delete r.heatRequirement],
    ['honey_pies',r=>r.results[0].count++],['stew_red',r=>r.results.push({item:'minecraft:bowl'})],
    ['candle',r=>r.ingredients.reverse()],['brush',r=>r.conditions.pop()],['campfire',r=>r.ingredients.pop()]
  ]){
    const pack=structuredClone(current);
    const id='farm_'+name,r=pack.recipes[id];
    change(r);
    pack.files.get('kubejs/data/expedition/recipes/'+id+'.json').content=JSON.stringify(r);
    assert.throws(()=>audit(pack,read),assert.AssertionError,name);
  }
  const spoof=structuredClone(current);
  const path='kubejs/data/expedition/expedition_exchange/farm.json';
  const price=spoof.modules.find(m=>m.id==='farm_orders').resources[path];
  price.demand[0].goods.count=1;
  spoof.files.get(path).content=JSON.stringify(price);
  assert.throws(()=>audit(spoof,read),assert.AssertionError);
});
