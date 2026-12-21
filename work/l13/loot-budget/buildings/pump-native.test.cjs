'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {execFileSync}=require('node:child_process');
const {modsDir,openJar}=require('../../loot-valuation/sources.cjs');
const jar=openJar('create-1.');
assert.equal(jar.sha256,require('./fluids.json').locked.create);
const names=fs.readdirSync(modsDir()).filter(x=>x.startsWith('create-1.')&&x.endsWith('.jar'));
assert.equal(names.length,1);
const classes=['content.fluids.FluidNetwork','content.processing.basin.BasinBlockEntity',
  'foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour',
  'foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour$TankSegment','content.processing.basin.BasinRecipe'];
const command=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap';
const dump=execFileSync(command,['-p','-c','-classpath',path.join(modsDir(),names[0]),
  ...classes.map(x=>'com.simibubi.create.'+x)],{encoding:'utf8',maxBuffer:2**22}).replaceAll('\r','');
const [pipe,basin,tanks,segment,recipe]=dump.split(/^Compiled from /m).slice(1);
function ordered(s,parts){
  let cursor=0;
  for(const p of parts){
    const found=s.indexOf(p,cursor);assert(found>=0,'未命中原件顺序 '+p);cursor=found+p.length;
  }
}
test('泵送的模拟、执行、两种抽取与唯一实际注入口',()=>{
  ordered(pipe,['FluidAction.SIMULATE','FluidAction.EXECUTE','IFluidHandler.drain:(Lnet/minecraftforge/fluids/FluidStack;',
    'IFluidHandler.drain:(I','FluidStack.setAmount','IFluidHandler.fill:']);
  assert.equal(pipe.split('IFluidHandler.fill:').length,2);
  assert.equal(pipe.split('IFluidHandler.drain:').length,3);
});
test('机械动力的四个罐位按输出在前、输入在后排列',()=>{
  ordered(basin,['SmartFluidTankBehaviour.INPUT:','iconst_2','1000','Field inputTank:',
    'SmartFluidTankBehaviour.OUTPUT:','iconst_2','1000','Field outputTank:']);
  ordered(basin.slice(basin.indexOf('lambda$addBehaviours$5(')),['Field inputTank:','astore_1','Field outputTank:',
    'astore_2','class com/simibubi/create/foundation/fluid/CombinedTankWrapper','iconst_0','aload_2','aastore','iconst_1','aload_1','aastore']);
});
test('原生流体读写与配方扣量路径保持可观测',()=>{
  assert(tanks.includes('String Input')&&tanks.includes('SmartFluidTankBehaviour$TankSegment.writeNBT'));
  ordered(segment,['writeNBT();','String TankContent','writeToNBT','readNBT(','String TankContent','readFromNBT']);
  ordered(recipe,['FluidIngredient.getRequiredAmount','IFluidHandler.getFluidInTank','FluidStack.shrink','rollResults','acceptOutputs']);
});
test('双液隔离配方复用石材配方原料和原生双液格式，不能落入正式包',()=>{
  const pack=require('./pump-pack/data/expedition_test/recipes/b4/trace_blend.json');
  const raw=k=>JSON.parse(jar.read('data/create/recipes/'+k+'.json'));
  const stone=raw('compacting/andesite_from_flint'),tea=raw('mixing/tea');
  assert.equal(pack.type,tea.type);assert.deepEqual(pack.results,stone.results);
  assert.deepEqual(pack.ingredients,[...stone.ingredients,tea.ingredients.find(x=>x.fluid==='minecraft:water')]);
  assert.equal(fs.existsSync(path.resolve(__dirname,'../../bridge/src/main/resources/data/expedition_test/recipes/b4/trace_blend.json')),false);
});
