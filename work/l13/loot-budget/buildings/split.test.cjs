'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{execFileSync}=require('node:child_process');
const {openMc,openJar,modsDir}=require('../../loot-valuation/sources.cjs');
const folder=path.join(__dirname,'split-pack');
const recipe=require('./split-pack/data/expedition_test/recipes/b4/trace_clay.json');
test('隔离配方只添加一条机械锯测试配方，使用原件允许的输入输出数量',()=>{
  const create=openJar('create-1.');
  const base=JSON.parse(create.read('data/create/recipes/cutting/andesite_alloy.json'));
  const files=fs.readdirSync(folder,{recursive:true,withFileTypes:true}).filter(f=>f.isFile());
  assert.deepEqual(files.map(f=>f.name).sort(),['pack.mcmeta','trace_clay.json']);
  assert.equal(JSON.parse(fs.readFileSync(path.join(folder,'pack.mcmeta'),'utf8')).pack.pack_format,15);
  assert.deepEqual(Object.keys(recipe).sort(),Object.keys(base).sort());
  assert.equal(recipe.type,'create:cutting');assert.equal(recipe.type,base.type);
  assert.deepEqual(recipe.ingredients,[{item:'minecraft:clay'}]);
  assert.deepEqual(recipe.results,[{item:'minecraft:brick',count:4},{item:'minecraft:flint',count:3}]);
  assert(recipe.processingTime>0);
  const names=fs.readdirSync(modsDir()).filter(f=>f.startsWith('create-1.'));
  assert.equal(names.length,1);
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-p','-c','-classpath',path.join(modsDir(),names[0]),'com.simibubi.create.content.kinetics.saw.CuttingRecipe'],{encoding:'utf8'});
  assert.match(dump,/getMaxInputCount\(\);[^{}]*?0:\s+iconst_1/);
  assert.match(dump,/getMaxOutputCount\(\);[^{}]*?0:\s+iconst_4/);
});
test('古迹废墟普通表含黏土块，固定种子只用于原版单次抽取预测',()=>{
  const mc=openMc();
  const file='data/minecraft/loot_tables/archaeology/trail_ruins_common.json';
  const {pools}=JSON.parse(mc.read(file));assert.equal(pools.length,1);
  const pool=pools[0];assert.equal(pool.rolls,1);
  const choices=pool.entries.flatMap(row=>Array(row.weight||1).fill(row.name));
  assert.equal(choices.length,45);
  for(const seed of [16n,17n,22n,23n]){
    const next=((seed^25214903917n)*25214903917n+11n)&((1n<<48n)-1n);
    assert.equal(choices[Number(next>>17n)%choices.length],recipe.ingredients[0].item);
  }
  const {tables}=require('../../bridge/src/main/resources/b4/side-rewards-v1.json');
  assert.equal(tables['minecraft:archaeology/trail_ruins_common'].entries['minecraft:clay'].unit36,36);
});
