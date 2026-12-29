'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const path=require('node:path');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=require('./economy.cjs').sources();
const full=assemble(), c='create:', v='minecraft:';
const json=(x,key)=>JSON.parse(x.files.get('kubejs/data/expedition/expedition_exchange/'+key+'.json').content);
const recipe=id=>src.read('data/create/recipes/'+id+'.json');
const small=c+'cogwheel', large=c+'large_cogwheel', alloy=c+'andesite_alloy', shaft=c+'shaft';
const mech=c+'precision_mechanism';
const plank={tag:v+'planks'};
const order=json(full,'wheels').orders[0];

test('optional supply preserves previous books, prices, reward payloads, existing recipes and disable path',()=>{
  const old=release(35);
  const previous=require('../../outputs/联动试用版-v0.35.0/文件清单.json').files;
  assert.deepEqual(release(36,{precision_supply:false}).files,old.files);
  for(const row of previous){
    if(!row.path.endsWith('.js'))assert.equal(createHash('sha256').update(full.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  }
  assert.deepEqual([...full.files.keys()].filter(k=>!old.files.has(k)),['kubejs/data/expedition/expedition_exchange/wheels.json']);
  assert.deepEqual([...full.jeiInfo.keys()].filter(k=>!old.jeiInfo.has(k)),[small]);
  assert.deepEqual(old.book,full.book);
  assert.throws(()=>release(36,{career_orders:false,master_books:false,master_outfits:false}),/precision_supply requires enabled module career_orders/);
  assert(!release(36,{jei_information:false}).jeiInfo.has(small));
  assert.deepEqual(json(full,'wheels'),{schema:1,orders:[{"job":"machinist","level":3,"emeralds":3,"input":{"item":"create:andesite_alloy","count":3},"result":{"item":"create:cogwheel","count":10},"uses":2,"xp":5}]});
});

test('the pinned line consumes fifteen parts, then draws a single weighted result',()=>{
  const r=recipe('sequenced_assembly/precision_mechanism');
  const middle={item:c+'incomplete_precision_mechanism'};
  assert.equal(r.type,c+'sequenced_assembly');
  assert.equal(r.loops,5);
  assert.deepEqual(r.ingredient,{tag:'forge:plates/gold'});
  assert.deepEqual(r.transitionalItem,middle);
  assert.deepEqual(r.sequence,[{item:small},{item:large},{tag:'forge:nuggets/iron'}]
    .map(tool=>({type:c+'deploying',ingredients:[middle,tool],results:[middle]})));
  assert.deepEqual(src.tags['forge:plates/gold'],[c+'golden_sheet','immersiveengineering:plate_gold']);
  assert.deepEqual(src.tags['forge:nuggets/iron'],[v+'iron_nugget']);
  assert.deepEqual(r.results.map(s=>[s.item,s.count??1,s.chance??1]),[
    [mech,1,120],[c+'golden_sheet',1,8],[alloy,1,8],[small,1,5],[v+'gold_nugget',1,3],
    [shaft,1,2],[c+'crushed_raw_gold',1,2],[v+'iron_ingot',1,1],[v+'clock',1,1]
  ]);
  assert.equal(r.results.reduce((a,s)=>a+(s.chance??1),0),150);
  assert.equal(json(full,'careers').orders.filter(o=>o.result.item===mech).length,0);
});

test('the installed Create code rolls once against total weight and exposes inputs without consuming them',()=>{
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith('create-')));
  const data=require('node:child_process').execFileSync(exe,['-p','-c','-classpath',jar,
    'com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe',
    'com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe'],{encoding:'utf8',windowsHide:true});
  const method=name=>data.split(/\r?\n  (?=(?:public|private|protected) )/).find(m=>m.split('\n')[0].includes(' '+name+'('));
  const roll=method('rollResult');
  assert.equal(roll.match(/Random.nextFloat/g).length,1);
  assert.match(roll,/getChance[^]*?fadd[^]*?Random.nextFloat[^]*?fmul[^]*?getChance[^]*?fsub[^]*?getStack/);
  assert.match(method('getTransitionalItem'),/getStack/);
  assert.match(method('shouldKeepHeldItem'),/keepHeldItem/);
  assert.match(method('getRequiredHeldItem'),/iconst_1/);
  assert.match(method('getProcessedItem'),/iconst_0/);
});

test('hand and deployer routes agree, and one master arm still consumes a mechanism',()=>{
  const bench=id=>recipe('crafting/kinetics/'+id);
  assert.deepEqual(bench('shaft').pattern,['A','A']);
  assert.deepEqual(bench('shaft').key,{A:{item:alloy}});
  assert.deepEqual(bench('shaft').result,{count:8,item:shaft});
  for(const [id,base,wood,out] of [['cogwheel',shaft,1,small],['large_cogwheel',shaft,2,large],['large_cogwheel_from_little',small,1,large]]){
    const r=bench(id);
    assert.equal(r.type,'minecraft:crafting_shapeless');
    assert.deepEqual(r.ingredients,[{item:base},...Array(wood).fill(plank)]);
    assert.deepEqual(r.result,{item:out});
    if(wood===1)assert.deepEqual(recipe('deploying/'+out.slice(c.length)),{type:'create:deploying',ingredients:r.ingredients,results:[r.result]});
  }
  const arm=bench('mechanical_arm');
  assert.deepEqual(arm.pattern,['LLA','L  ','IC ']);
  assert.deepEqual(arm.key,{A:{item:alloy},I:{item:mech},C:{item:c+'brass_casing'},L:{tag:'forge:plates/brass'}});
  assert.deepEqual(arm.result,{item:c+'mechanical_arm'});
  assert.deepEqual(json(full,'careers').orders.filter(x=>x.input.item===mech),[
    {job:'machinist',level:5,emeralds:5,input:{item:mech,count:1},result:{item:c+'mechanical_arm',count:1},uses:2,xp:15}]);
});

test('buying wheels and converting them for sale loses emeralds even across sellers and maximum discounts',()=>{
  const trades=json(full,'demand').demand;
  assert(!trades.some(r=>[small,large].includes(r.support.item)||r.goods.item===small));
  const buys=trades.filter(r=>r.goods.item===large);
  assert.equal(buys.length,1);
  const [buy]=buys;
  assert.deepEqual([buy.goods.count,buy.emeralds,buy.support],[6,1,{item:v+'oak_planks',count:8}]);
  assert.equal(order.result.count,10);
  assert.equal(order.input.count,3);
  for(let batches=1;batches<=1000;batches++){
    const pieces=order.result.count*batches;
    assert(Math.floor(pieces/buy.goods.count)*buy.emeralds<2*batches);
    // Merchant uses more alloy in sustained operation than making the equivalent shafts.
    assert(pieces*2<8*batches*order.input.count);
  }
  const conversions=[];
  for(const [k,text] of src.data){
    if(!k.includes('/recipes/') || !text.includes(small))continue;
    const r=JSON.parse(text);
    if(r.result?.item===large || r.results?.some(x=>x.item===large))conversions.push(k);
  }
  assert.deepEqual(conversions.sort(),['data/create/recipes/crafting/kinetics/large_cogwheel_from_little.json',
    'data/create/recipes/deploying/large_cogwheel.json']);
});

test('thirteen standard listings compare exact batches of the same product, across five careers',()=>{
  const expected={
    gearbox:[1,5],item_vault:[2,6],mechanical_crafter:[3,9],wrench:[1,5],mechanical_mixer:[1,3],mechanical_arm:[1,6],
    brass_funnel:[2,6],goggles:[1,4],belt_connector:[2,12],super_glue:[1,4],earmuffs:[1,5],copper_backtank:[1,7],cogwheel:[10,20]
  };
  const jobs=new Set(),seen=new Set();
  for(const row of [...json(full,'careers').orders,order]){
    const name=row.result.item.split(':')[1];
    if(!expected[name])continue;
    seen.add(name);
    jobs.add(row.job);
    const dir=name==='brass_funnel'?'logistics/':name==='copper_backtank'?'appliances/':'kinetics/';
    const r=name==='earmuffs'?src.read('data/immersiveengineering/recipes/crafting/earmuffs.json'):recipe('crafting/'+dir+name);
    assert.equal(r.type,'minecraft:crafting_'+(name==='cogwheel'?'shapeless':'shaped'));
    assert.equal(r.result.item,row.result.item);
    const repeats=row.result.count/(r.result.count??1);
    const grid=r.ingredients||[...r.pattern.join('')].filter(k=>k!==' ').map(k=>r.key[k]);
    assert.deepEqual([repeats,repeats*grid.length],expected[name],name);
    assert(grid.every(cell=>cell.item||cell.tag));
    assert(repeats*grid.length<=24);
  }
  assert.equal(jobs.size,5);
  assert.deepEqual([...seen].sort(),Object.keys(expected).sort());
});
