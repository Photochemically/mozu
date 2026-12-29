'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto'),{execFileSync}=require('node:child_process'),path=require('node:path');
const {assemble}=require('./build.cjs'),{sources}=require('./economy.cjs');
const {shop}=require('./flow.cjs'),{audit,stockTable,lots}=require('./trade-batches.cjs');
const src=sources(),built=assemble(),{rows,clock}=audit(src,built);
const line=(name,times=1,discount=false)=>rows.find(r=>r.name===name&&r.times===times&&r.discount===discount);
const ie='immersiveengineering:',c='create:',v='minecraft:';

test('0.9 data and approved icon revisions retain pinned fingerprints including prices, offers and player choices',()=>{
  const prior=require('../../outputs/联动试用版-v0.9.0/文件清单.json').files;
  const built=require('./asset-history.cjs').release(33),old=require('./asset-history.cjs').release(33,{industrial_returns:false});
  assert.equal(old.files.size,prior.length+27);
  assert.deepEqual([...built.files.keys()].filter(f=>!old.files.has(f)).sort(),
    Object.keys(require('./modules/industrial_returns.json').resources).sort());
  for(const f of prior){
    assert(built.files.has(f.path),f.path);
    if(f.path.includes('/data/')||f.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(built.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
  }
  const links=built.book.pages.flatMap(p=>JSON.parse(p).extra||[]).filter(l=>l.text.startsWith('\n› '));
  assert.equal(links.length,31);
});

test('all 15 routes enumerate one to full buyer stock, including the best possible first-slot price',()=>{
  assert.equal(rows.length,80);
  assert.equal(new Set(rows.map(r=>r.name)).size,15);
  assert.equal(new Set(rows.map(r=>[r.name,r.times,r.discount].join('/'))).size,80);
  for(const r of rows)assert.equal(r.net,r.payout-r.fees);
  assert.deepEqual(lots(0,3),{times:0,spare:0});
  assert.throws(()=>lots(2,0));
});
test('spare shafts and copper coils carry between sales without paying twice',()=>{
  assert.deepEqual(line('cogs').spare,{[c+'shaft']:2});
  assert.deepEqual(line('cogs').spent,{[v+'oak_planks']:8,'#minecraft:planks':12,[c+'andesite_alloy']:2});
  assert.deepEqual(line('cogs',4).spare,{});
  const one=line('copper'),all=line('copper',4);
  assert.deepEqual([one.fees,one.net,one.fe,one.spare[ie+'wirecoil_copper']],[12,-11,12000,3]);
  assert.deepEqual([all.fees,all.fe,all.spare],[45,48000,{}]);
  assert.equal(line('iron').fe,9600);
});
test('components compare all routes without ignoring copper and glass',()=>{
  for(const [key,n,cost] of [['blueprint',36,2],['mechanical',54,3],['crafting',72,4],['scrap',36,0]]){
    const r=line('components_'+key);
    assert.deepEqual(r.spent,{[v+'glass']:6,[v+'iron_nugget']:n,'#forge:ingots/copper':2});
    assert.equal(r.fees,cost);
  }
  assert.equal(line('components_scrap').net,2);
});
test('three tubes use two orders of each input and the second sale consumes both leftovers',()=>{
  const a=line('tubes'),b=line('tubes',2);
  assert.deepEqual([a.fees,a.net,a.spare],[6,-4,{[c+'iron_sheet']:1,[c+'polished_rose_quartz']:1}]);
  assert.deepEqual([b.fees,b.net,b.spare],[9,-5,{}]);
  assert.equal(line('tubes',2,true).net,-2);
  assert.deepEqual(line('tubes_scrap').spent,{[v+'glass']:6,[v+'iron_nugget']:27,[c+'polished_rose_quartz']:3});
  assert.equal(line('funnel').visits[c+'brass_funnel'],3);
  assert.equal(line('funnel').spare[c+'brass_funnel'],2);
});
test('at maximum discounts the one paid route gaining currency consumes externally supplied resources',()=>{
  assert.deepEqual(rows.filter(r=>r.fees&&r.net>0).map(r=>[r.name,r.times,r.net]),[['hand',1,1],['hand',2,2]]);
  assert.deepEqual(line('hand',2,true).spent,{[c+'brass_nugget']:72,[c+'andesite_alloy']:2,[v+'redstone']:2});
  assert.deepEqual(line('hemp').spent,{[ie+'hemp_fiber']:30});
  assert.deepEqual(line('hemp',1,true).spent,{[ie+'hemp_fiber']:21});
  const stock=shop(src,built);
  stock.demand.find(d=>d.goods.item===ie+'component_iron').emeralds=3;
  assert.throws(()=>stockTable(src,built,stock),/unexpected margin/);
});
test('weighted clock output charges each attempt and all five loops, without treating other rolls as redstone',()=>{
  assert.equal(clock.weight,150);
  assert.deepEqual(clock.meanForOne,{'#forge:plates/gold':150,[c+'cogwheel']:750,[c+'large_cogwheel']:750,'#forge:nuggets/iron':750});
  assert.equal(clock.otherOutputs.reduce((sum,row)=>sum+row.weight,0),149);
});
test('player-facing one-lot advice agrees with independently expanded bills',()=>{
  const tip=id=>built.jeiInfo.get(id).lines.at(-1);
  for(const [id,k,key] of [[ie+'hemp_fiber','hemp',ie+'hemp_fiber'],[c+'large_cogwheel','cogs','#minecraft:planks'],
      [ie+'plate_iron','iron',v+'iron_nugget'],[ie+'component_iron','components_blueprint','#forge:ingots/copper']]){
    assert(tip(id).includes(' '+line(k).spent[key]+' '),tip(id));
  }
  assert(tip(c+'electron_tube').includes('费用超过回款'));
  assert(tip(ie+'plate_copper').includes(' '+line('copper').fe/2400*9+' '));
});

function inspect(prefix,...types){
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith(prefix)));
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  return execFileSync(exe,['-p','-c','-classpath',jar,...types],{encoding:'utf8',maxBuffer:6000000});
}
test('wheel checks crushing before milling, rolls units, then returns a container once',()=>{
  const root='com.simibubi.create.content.';
  const code=inspect('create-1.20.1-',root+'kinetics.crusher.CrushingWheelControllerBlockEntity',
    root+'processing.recipe.ProcessingOutput',root+'processing.sequenced.SequencedAssemblyRecipe');
  assert.match(code,/findRecipe\(\);[^]*?AllRecipeTypes\.CRUSHING[^]*?AllRecipeTypes\.find:[^]*?AllRecipeTypes\.MILLING[^]*?AllRecipeTypes\.find:/);
  assert.match(code,/applyRecipe\(\);[^]*?ProcessingRecipe\.rollResults:[^]*?hasCraftingRemainingItem:[^]*?getCraftingRemainingItem:/);
  assert.match(code,/rollOutput\(\);[^]*?m_41613_:[^]*?nextFloat:[^]*?chance:F[^]*?iinc/);
  assert.match(code,/advance\([^]*?loops:I[^]*?rollResult:[^]*?getChance:[^]*?nextFloat:/);
});
test('arc selection precedes the native damage calculation with fractional ingots rounded to nuggets',()=>{
  const root='blusunrize.immersiveengineering.common.';
  const code=inspect('ImmersiveEngineering-',root+'blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic',
      root+'blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess',root+'crafting.ArcRecyclingRecipe');
  assert.match(code,/ArcFurnaceRecipe\.findRecipe:[^]*?ArcFurnaceRecipe\.generateActualOutput:/);
  assert.match(code,/m_41763_:[^]*?m_41776_:[^]*?m_41773_:[^]*?fdiv[^]*?dmul[^]*?addOutputToList:[^]*?9\.0d[^]*?dmul[^]*?d2i/);
});
test('native gem capacity is event-aware and rarity is resolved by the installed API',()=>{
  const root='dev.shadowsoffire.apotheosis.adventure.';
  const code=inspect('Apotheosis-',root+'socket.SocketHelper',root+'affix.AffixHelper',root+'loot.LootRarity');
  assert.match(code,/getSockets\([^]*?GetItemSocketsEvent\.getSockets:/);
  assert.match(code,/getRarity\([^]*?byLegacyId:[^]*?toComponent\(\)/);
});
