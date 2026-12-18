'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const fs=require('node:fs'),path=require('node:path');
const {calculate,encode,enumerateItems,route,bestByInput,TARGETS}=require('./audit.cjs');
const {resolver,inputsOf,conversion,buildProcessGraph,reach,gate}=require('./processing.cjs');
const file=path.join(__dirname,'results.json'),before=fs.readFileSync(file,'utf8').replaceAll('\r','');
const result=calculate();
const {scope,recipes,routes,candidates,buildings,external}=result;
const recipe=id=>{assert(recipes[id],id);return recipes[id];};
const rows=(item,output)=>routes.filter(r=>r.item===item && r.output===output);
const via=(item,output,id)=>{
  const found=rows(item,output).find(r=>r.via.includes(id));
  assert(found,id);return found;
};
const mc=k=>'minecraft:'+k,ie=k=>'immersiveengineering:'+k,sg=k=>'silentgear:'+k;
const diamond=mc('diamond'),steel=ie('ingot_steel'),debris=mc('ancient_debris'),scrap=mc('netherite_scrap');
const qty=(r,id)=>r.inputs.find(i=>i.ids.includes(id))?.count;

test('全部建筑、修复对照和外部样本均完整解析，缺表或不支持的表不能静默通过',()=>{
  assert.equal(scope.structures.length,6);
  assert.equal(scope.buildingTables.length,29);
  assert.equal(scope.externalTables.length,13);
  assert.equal(buildings.filter(b=>!b.repair).reduce((s,b)=>s+b.layouts,0),43);
  assert.equal(buildings.filter(b=>b.repair).reduce((s,b)=>s+b.layouts,0),10);
  assert.throws(()=>enumerateItems(new Map(),['absent']),/Missing root/);
  assert.throws(()=>enumerateItems(new Map([['root',{pools:[{rolls:1,entries:[{type:'broken',name:'x'}]}]}]]),['root']));
});

test('必需与可选标签保留不同母数，未知价格不可当零',()=>{
  assert.deepEqual([scope.distinctLootItems,scope.withOptional],[246,251]);
  assert.equal(scope.optionalOnly.length,5);
  assert(scope.optionalOnly.every(id=>id.startsWith('apotheosis:') && id.endsWith('_arrow')));
  assert.deepEqual(result.unpriced,[sg('arrow')]);
  assert.deepEqual(result.unpricedInputs,[]);
  assert.deepEqual(result.optionalBuildings.map(b=>b.name),['dungeons_arise:plague_asylum']);
  const fake=route([{input:'unknown',output:diamond,rate:1,status:'available',kind:null,id:'a'}],
    {economic:()=>undefined,value:()=>10});
  assert.equal(fake.delta,null);
});

test('循环、空标签、默认命名空间、可选成员、Forge 条件与备选材料',()=>{
  const tags=new Map([['a:loop',[{values:['#a:loop']}]],['minecraft:fishes',[{values:['cod',{id:'x:fish',required:false}]}]]]);
  const expand=resolver(tags,false);
  assert.throws(()=>expand('a:loop'),/Cyclic tag/);
  assert.deepEqual(expand('x:empty'),[]);
  assert.deepEqual(expand('minecraft:fishes'),[mc('cod')]);
  assert.deepEqual(resolver(tags,true)('minecraft:fishes'),[mc('cod'),'x:fish']);
  const options={values:[{tag:'minecraft:fishes'},{item:'x:food'}],count:3};
  assert.deepEqual(inputsOf([options],expand),[{ids:[mc('cod'),'x:food'],tags:['minecraft:fishes'],count:3}]);
  assert.equal(gate({type:'forge:not',value:{type:'forge:tag_empty',tag:'x:empty'}},expand,new Set()),false);
  assert.equal(gate({type:'unknown'},expand,new Set()),null);
  const raw={loaded:new Set(),tags,recipes:new Map([['x:empty',{type:'minecraft:smelting',ingredient:{tag:'x:none'},result:diamond}]])};
  const check=buildProcessGraph(raw,false,TARGETS);
  assert(check.ignored.has('x:empty'));
  assert.equal(check.graph.size,0);
});

test('工作台与复合加工均可制作深红钢，条件合金熔炼关闭',()=>{
  const ingot=sg('crimson_steel_ingot'),iron=sg('crimson_iron_ingot');
  const craft=recipe(ingot);
  assert.equal(qty(craft,iron),4);
  assert.equal(qty(craft,mc('blaze_rod')),2);
  assert.equal(qty(craft,mc('magma_cream')),1);
  const compound=recipe(sg('compounding/metal/crimson_steel_ingot'));
  assert.equal(qty(compound,sg('crimson_iron_block')),1);
  assert.equal(qty(compound,mc('blaze_rod')),2);
  assert.equal(compound.outputs[0].count,3);
  assert.equal(via(mc('magma_cream'),ingot,ingot).status,'available');
  assert.equal(via(mc('magma_cream'),ingot,ingot).delta,null);
  const alloy=recipe(sg('alloy_smelting/crimson_steel'));
  assert.equal(alloy.status,'disabled');
  assert.equal(qty(alloy,iron),3);
  assert.equal(alloy.inputs.length,3);
  assert.equal(alloy.inputs[0].ids.length,2);
  assert.equal(alloy.conditions[0].modid,'silents_mechanisms');
  assert.equal(via(mc('magma_cream'),sg('crimson_steel_dust'),sg('alloy_smelting/crimson_steel')).status,'disabled');
});

test('粉与锭只变形，合并两步时不能抹去额外材料、批量或原有条件',()=>{
  const dust=sg('crimson_steel_dust'),ingot=sg('crimson_steel_ingot');
  assert.equal(rows(dust,ingot).length,2);
  assert(rows(dust,ingot).every(r=>r.delta===0 && r.mode==='conversion'));
  assert.equal(rows(ingot,dust)[0].mode,'conversion');
  assert.equal(via(sg('crimson_iron_ingot'),ingot,sg('compounding/metal/crimson_steel_ingot')).rate,.33333333);
  const pressed=rows(mc('blaze_powder'),ingot).filter(r=>r.via[0]===ie('metalpress/blaze_rod'));
  assert.deepEqual(pressed.filter(r=>r.status==='available').map(r=>r.rate).sort(),[.1,.3]);
  assert.equal(pressed.find(r=>r.status==='disabled').rate,.2);
  assert.equal(conversion(mc('iron_nugget'),mc('iron_ingot'),9,1),'storage');
  assert.equal(conversion(mc('golden_sword'),mc('gold_nugget'),1,1),null);
  assert.equal(conversion(mc('iron_ingot'),mc('iron_block'),1,1),null);
  assert(!routes.some(r=>r.item===r.output));
});

test('电弧炉增产与普通熔炼互斥，堡垒同表原料不重复计分',()=>{
  const arc=recipe(ie('arcfurnace/netherite_scrap'));
  assert.equal(arc.time,100);assert.equal(arc.energy,512000);
  assert.deepEqual(rows(debris,scrap).map(r=>r.rate).sort(),[1,1,2]);
  assert.equal(result.best[debris].delta,10);
  const bastion=external.find(e=>e.id==='nether_bastion_treasure');
  assert.equal(bastion.stock[debris],.54);
  assert(Math.abs(bastion.pressure-bastion.steel*6-5.4)<1e-6);
  const netherite=recipe(mc('netherite_ingot'));
  assert.equal(qty(netherite,scrap),4);assert.equal(qty(netherite,mc('gold_ingot')),4);
  assert(rows(debris,mc('netherite_ingot')).every(r=>r.mode==='additional' && r.delta===null));
});

test('钻石马铠的单件概率、回收上界、神化区间分别记录',()=>{
  const armor=mc('diamond_horse_armor');
  const crush=via(armor,diamond,'create:crushing/diamond_horse_armor');
  assert.equal(crush.rate,1.3);assert(crush.probabilistic);
  const salvage=via(armor,diamond,sg('salvaging/diamond_horse_armor'));
  assert.equal(salvage.rate,6);assert(salvage.upper);assert.equal(salvage.delta,0);
  const apo=recipe('apotheosis:salvaging/diamond_horse_armor');
  assert.equal(apo.status,'conditional');
  assert.deepEqual(apo.outputs.find(o=>o.item===diamond),{item:diamond,min:2,max:4});
  assert.equal(candidates[armor].large,'gear');
  assert.equal(candidates[mc('netherite_boots')].large,'apex');
  assert.equal(rows(mc('netherite_boots'),mc('netherite_ingot'))[0].delta,0);
});

test('多条路径可到同一中间产物，两步均保留，回到起点的路径剔除',()=>{
  const graph=new Map([['a',[{output:'b',id:1},{output:'b',id:2}]],['b',[{output:'a'},{output:'c'}]]]);
  assert.deepEqual(reach(graph,'a',new Set(['a','c'])).map(t=>t[0].id),[1,2]);
  assert.equal(rows(debris,mc('netherite_ingot')).length,3);
  assert.equal(rows(debris,mc('netherite_ingot')).find(r=>r.via[0].startsWith('immersiveengineering')).rate,.5);
  assert.equal(bestByInput([{item:'a',delta:8},{item:'a',delta:5},{item:'a',delta:null}]).get('a').delta,8);
});

test('第一步条件、概率和第二步批量都进入最终折算，伴随的流体投入不能遗漏',()=>{
  const raw={loaded:new Set(),tags:new Map(),recipes:new Map([
    ['x:press',{type:'create:pressing',ingredients:[{item:'x:ore'}],results:[{item:'x:dust',count:3,chance:.5}],
      conditions:[{type:'forge:mod_loaded',modid:'absent'}]}],
    ['x:alloy',{type:'create:mixing',ingredients:[{item:'x:dust',count:2},{fluidTag:'forge:honey',amount:1000}],
      results:[{item:diamond,chance:.5}]}]
  ])};
  const {graph}=buildProcessGraph(raw,false,TARGETS);
  const [trail]=reach(graph,'x:ore',TARGETS);
  const line=route(trail,{economic:()=>1,value:()=>10});
  assert.equal(line.rate,.375);
  assert.equal(line.status,'disabled');
  assert.equal(line.mode,'additional');
  assert.equal(line.delta,null);
});

test('工业配方按实际附加物、蓝图、模具和钢板标签判定',()=>{
  const plate=ie('plate_steel'),component=ie('component_steel');
  assert.equal(qty(recipe(ie('blueprint/component_steel')),plate),2);
  assert.equal(qty(recipe(ie('crafting/component_steel')),plate),4);
  assert.equal(qty(recipe(ie('arcfurnace/steel')),ie('dust_coke')),1);
  assert.equal(recipe(ie('metalpress/plate_steel')).mold,ie('mold_plate'));
  assert.equal(recipe('create:pressing/compat/immersiveengineering/plate_steel').status,'available');
  assert(rows(steel,plate).every(r=>r.delta===0));
  assert(rows(steel,component).every(r=>r.delta===null));
  assert.equal(via('create:zinc_ingot','create:brass_ingot',ie('alloysmelter/brass')).rate,2);
  assert.equal(via(mc('iron_ingot'),'create:electron_tube',ie('metalpress/plate_iron')).status,'conditional');
});

test('黑曜石压板需要熔岩，返回物概率不当作免费无限供给',()=>{
  const out=rows(mc('obsidian'),'create:sturdy_sheet');
  assert.equal(out.length,1);assert.equal(out[0].mode,'additional');
  assert.equal(out[0].delta,null);
  assert.equal(recipe(out[0].via[1]).lavaMb,500);
  assert.equal(recipe(out[0].via[0]).outputs.find(o=>o.item===mc('obsidian')).chance,.75);
  assert.equal(candidates[mc('obsidian')].base,'other');
  assert.equal(candidates[mc('obsidian')].large,'workshop');
});

test('按布局扣焦炭或木炭，保留原件损耗上界与小数批次边界',()=>{
  assert.equal(result.fuels.coke.charge,3);assert.equal(result.fuels.charcoal.charge,8);
  assert.equal(result.best[mc('iron_ingot')].delta,6);
  assert.equal(result.best[mc('iron_block')].delta,54);
  assert.equal(result.best[mc('compass')].delta,21);
  assert.equal(candidates[mc('compass')].large,'bulk');
  assert(!Object.keys(result.best).some(k=>candidates[k].large==='other'));
  for(const b of [...buildings,...result.optionalBuildings]){
    assert(b.coke[1]<b.pressure[1] && b.charcoal[1]<0);
    assert(b.steel[1]>=b.steel[0] && b.steel[0]>0);
  }
  const abbey=buildings.find(b=>b.name==='dungeons_arise:monastery');
  assert.equal(abbey.coke[0].toFixed(2),'3.85');
});

test('城市包装与基础表分开对照，额外池不被当成额外一个箱子',()=>{
  for(const name of ['lostcity','raildungeon']) {
    const get=role=>external.find(x=>x.id===name+'_'+role);
    assert(Math.abs(get('wrapper').pressure-get('base').pressure-get('bonus').pressure)<1e-6);
    assert(get('wrapper').stock[steel]>0);
    assert.equal(get('base').stock[steel],undefined);
  }
});

test('可追溯的配方与条件状态，不将存在配方等同于无条件生效',()=>{
  assert.equal(routes.length,160);
  assert.equal(Object.keys(recipes).length,78);
  for(const r of routes) {
    assert(TARGETS.has(r.output) && candidates[r.item].tables.length);
    assert(r.via.length>=1 && r.via.length<=2 && r.via.every(id=>recipes[id]));
    assert(['available','conditional','disabled'].includes(r.status));
    if(r.status!=='available' || r.mode==='additional')assert.equal(r.delta,null);
  }
  for(const id of ['create:electron_tube','create:sturdy_sheet',ie('component_steel'),ie('component_iron'),
    sg('crimson_steel_ingot'),scrap,diamond])assert(routes.some(r=>r.output===id));
});

test('同表候选、概率副产物和往返记录不重复付费',()=>{
  const {chances,sameRoot,roundTrips}=result.diagnostics;
  const gilded=chances['create:crushing/gilded_blackstone'];
  assert.equal(gilded.outputs.find(x=>x.item===mc('gold_nugget')).count,18);
  assert.equal(gilded.outputs.find(x=>x.item===mc('blackstone')).chance,.125);
  assert(sameRoot.some(x=>x.item===debris && x.product===scrap));
  assert.equal(Object.keys(result.best).filter(k=>k===debris).length,1);
  assert(roundTrips.some(x=>x.item===sg('crimson_steel_dust') && x.kind==='equal-units'));
  assert(roundTrips.some(x=>x.item===mc('blaze_powder') && x.rate===.8 && x.kind==='check-ratio'));
  assert(roundTrips.every(x=>x.rate<=1));
});

test('默认只读，提交的结果逐字段可复算',()=>{
  assert.equal(fs.readFileSync(file,'utf8').replaceAll('\r',''),before);
  assert.equal(encode(result),before);
  assert.deepEqual(JSON.parse(before),result);
  assert.equal(result.schema,2);
  assert.equal(result.baseline,'5400081');
});
