'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {openMc,openJar,modsDir}=require('../../loot-valuation/sources.cjs');
const fs=require('node:fs'),path=require('node:path'),{execFileSync}=require('node:child_process');
const {audit,portions,brass}=require('./basin.cjs');
const create=openJar('create-1.');
const recipe=n=>JSON.parse(create.read('data/create/recipes/'+n+'.json'));
const {tables}=require('../../bridge/src/main/resources/b4/side-rewards-v1.json');
test('原件粉碎轮先查粉碎再查研磨，黏土和小麦的随机产物范围与验收脚本一致',()=>{
  assert.deepEqual(recipe('milling/clay').results,[{count:3,item:'minecraft:clay_ball'},{chance:0.5,item:'minecraft:clay_ball'}]);
  assert.deepEqual(recipe('milling/wheat').results,[{item:'create:wheat_flour'},{chance:0.25,count:2,item:'create:wheat_flour'},
    {chance:0.25,item:'minecraft:wheat_seeds'}]);
  for(const id of ['wheat','clay'])assert.deepEqual(recipe('milling/'+id).ingredients,[{item:'minecraft:'+id}]);
  const jars=fs.readdirSync(modsDir()).filter(f=>f.startsWith('create-1.'));
  assert.equal(jars.length,1);
  const dump=cls=>execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-p','-c','-classpath',path.join(modsDir(),jars[0]),'com.simibubi.create.content.'+cls],{encoding:'utf8'});
  const wheel=dump('kinetics.crusher.CrushingWheelControllerBlockEntity');
  assert.match(wheel,/findRecipe\(\);[\s\S]*?AllRecipeTypes\.CRUSHING:[\s\S]*?AllRecipeTypes\.MILLING:/);
  assert.match(dump('processing.basin.BasinRecipe'),/private static boolean apply\([^\n]*boolean\);[\s\S]*?extractItem:[\s\S]*?rollResults:[\s\S]*?acceptOutputs:/);
});
test('单次普通考古抽取预测，不以掉落指令代替原始凭据',()=>{
  const root='minecraft:archaeology/trail_ruins_common';
  const pool=JSON.parse(openMc().read('data/minecraft/loot_tables/archaeology/trail_ruins_common.json')).pools[0];
  const choices=pool.entries.flatMap(e=>Array(e.weight||1).fill(e.name));
  assert.equal(choices.length,45);assert.equal(pool.rolls,1);
  for(const [item,seeds] of [['minecraft:wheat',[92n,93n,95n]],['minecraft:clay',[16n,17n]]]){
    assert.equal(tables[root].entries[item].unit36,36);
    for(const seed of seeds){
      const next=((seed^25214903917n)*25214903917n+11n)&((1n<<48n)-1n);
      assert.equal(choices[Number(next>>17n)%choices.length],item);
    }
  }
});
test('加热黄铜实配方按铜与锌承接8点，不按成品重估为14点',()=>{
  assert.deepEqual(brass(),{mode:'offline-example',source36:288,nominal36:504,ingots:[[54,90],[54,90]]});
});
function example(){
  const row={slot:0,origin:'brush',item:'minecraft:wheat',before:3,after:2,consumed:1,exempt:false,direct:false,basis36:13};
  const out={slot:0,item:'minecraft:bread',before:0,after:3,produced:3};
  return {committed:true,inputs:[row,{...row,slot:1,origin:'guide',exempt:true,basis36:7}],
    outputs:[out,{...out,slot:1,item:'minecraft:wheat_seeds',after:4,produced:4}]};
}
test('多来源分摊分开保留豁免属性和余数，分批接收总额守恒',()=>{
  for(let n=0;n<257;n++){
    const x=example();x.inputs[0].basis36=n;
    const lot=audit(x),taken=lot.products.flatMap(p=>[...portions(p,0,1),...portions(p,1,p.units-1)]);
    assert.equal(taken.filter(r=>r.exempt).reduce((s,r)=>s+r.value,0),7);
    assert.equal(taken.filter(r=>!r.exempt).reduce((s,r)=>s+r.value,0),n);
    assert.equal(lot.total36,n+7);
    assert.equal(lot.products[0].shares.reduce((s,r)=>s+r.value,0),Math.floor((n+7)*3/7));
    for(const p of lot.products)assert.equal(portions(p,0,1).reduce((s,r)=>s+r.value,0),
      Math.floor(p.shares.reduce((s,r)=>s+r.value,0)/p.units));
  }
});
test('混料审查拒绝模拟、冲突槽、缺价、缺证、流体、原有库存和溢出',()=>{
  for(const mutate of [x=>x.committed=false,x=>x.inputs[1].slot=0,x=>x.outputs[1].slot=0,
    x=>x.inputs[0].after=3,x=>delete x.inputs[0].basis36,x=>x.inputs[0].direct=true,
    x=>x.outputs[0].before=1,x=>x.outputs[1].after=3,x=>x.inputs[0].fluid='minecraft:water',
    x=>{x.inputs[0].direct=true;delete x.inputs[0].basis36;x.inputs[0].item='fixture:unknown'}]){
    const data=example();mutate(data);assert.throws(()=>audit(data));
  }
});

test('蓝白染料来自两组考古种子，原版无序配方每组产两件淡蓝染料',()=>{
  const mc=openMc(),root='minecraft:archaeology/trail_ruins_common';
  const pool=JSON.parse(mc.read('data/minecraft/loot_tables/archaeology/trail_ruins_common.json')).pools[0];
  const choices=pool.entries.flatMap(e=>Array(e.weight||1).fill(e.name));
  const recipe=JSON.parse(mc.read('data/minecraft/recipes/light_blue_dye_from_blue_white_dye.json'));
  assert.equal(recipe.type,'minecraft:crafting_shapeless');
  assert.deepEqual(recipe.ingredients.map(x=>x.item).sort(),['minecraft:blue_dye','minecraft:white_dye']);
  assert.deepEqual(recipe.result,{item:'minecraft:light_blue_dye',count:2});
  for(const [id,seeds] of [['minecraft:blue_dye',[2n,28n]],['minecraft:white_dye',[4n,5n]]]){
    assert.equal(tables[root].entries[id].unit36,18);
    for(const seed of seeds){
      const next=((seed^25214903917n)*25214903917n+11n)&((1n<<48n)-1n);
      assert.equal(choices[Number(next>>17n)%choices.length],id);
    }
  }
});
