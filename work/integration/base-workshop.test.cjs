'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const {audit,bill,counts}=require('./base-audit.cjs');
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
const current=release(66),previous=release(65);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const {colours}=require('./base-workshop.cjs');
const mc='minecraft:',ie='immersiveengineering:',bic='born_in_chaos_v1:';
const vanilla=name=>read('minecraft',name),engineering=name=>read('immersiveengineering','crafting/'+name);
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('base_'));
const base=id=>current.recipes['base_'+id];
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
test('all workshop bills and JEI references resolve in the pinned source archives',()=>{
  const result=audit(current,read);
  assert.equal(selected.length,161);
  assert.deepEqual(result.seen,new Set(selected.map(([key])=>key)));
  const models=new Set();
  for(const [,r] of selected){
    for(const cell of [...(r.ingredients||[r.input]),...(r.results||[r.result])]){
      if(cell.tag)for(const item of tag(cell.tag))models.add(item);
      else if(cell.item)models.add(cell.item);
      else assert.equal(cell.fluid,'minecraft:water');
    }
  }
  for(const m of current.modules.filter(m=>counts[m.id])){
    for(const item of Object.keys({...m.jeiInfo,...m.tooltips}))models.add(item);
  }
  for(const item of models){
    const [mod,id]=item.split(':');
    assert(jars[mod]?.names.includes('assets/'+mod+'/models/item/'+id+'.json'),item);
  }
  assert.equal(current.jeiInfo.size-previous.jeiInfo.size,28);
  assert.deepEqual(current.book,previous.book);
  assert.deepEqual(current.items,previous.items);
  assert.deepEqual(current.materials,previous.materials);
  for(const [id,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[id],r,id);
});
test('industrial pigments match the guaranteed mill output and do not displace original crusher inputs',()=>{
  const used=new Set();
  for(const f of jars.immersiveengineering.names.filter(x=>/^data\/immersiveengineering\/recipes\/crusher\/.*\.json$/.test(x))){
    const r=JSON.parse(jars.immersiveengineering.read(f));
    if(r.input.item)used.add(r.input.item);
    if(r.input.tag && /^(forge:(?:gems\/lapis|glass|wool|gravel|sand|clay|slag)|minecraft:wool)$/.test(r.input.tag))
      for(const id of tag(r.input.tag))used.add(id);
  }
  for(const r of Object.values(previous.recipes))if(r.type===ie+'crusher')used.add(r.input.item);
  const tints=new Set();
  for(const [,r] of selected.filter(([,r])=>r.type===ie+'crusher')){
    assert(!used.has(r.input.item),r.input.item);
    used.add(r.input.item);
    tints.add(r.result.item);
    assert.equal(r.energy,800*r.result.count);
    assert.deepEqual(r.secondaries,[]);
    const original=read('create','milling/'+r.input.item.split(':')[1]);
    assert.deepEqual(r.result,original.results[0]);
  }
  assert.equal(tints.size,14);
  for(const c of ['gray','purple']){
    const blend=vanilla(c+'_dye');
    assert.equal(blend.result.count,2);
    assert(bill(blend).every(id=>tints.has(id)));
    tints.add(blend.result.item);
  }
  assert.deepEqual(tints,new Set(colours.map(c=>mc+c+'_dye')));
});
test('dye, washing and pane cutting conserve both form and quantity over all sixteen palettes',()=>{
  const blocks=tag('forge:glass/colorless'),panes=tag('forge:glass_panes/colorless');
  assert.equal(blocks.size,5);
  assert.deepEqual(panes,new Set([...blocks].map(x=>x+'_pane')));
  for(const id of [mc+'tinted_glass',ie+'insulating_glass',ie+'slag_glass',bic+'green_stained_glass'])
    assert(!blocks.has(id));
  for(const kind of ['glass','glass_pane']){
    const plural=kind==='glass_pane'?'s':'';
    const wash=read('create','splashing/stained_'+kind);
    assert.deepEqual(wash.ingredients,[{tag:'forge:stained_'+kind+plural}]);
    assert.deepEqual(wash.results,[{item:mc+kind}]);
    for(const c of colours){
      const dye=mc+c+'_dye',name=c+'_stained_'+kind;
      assert.deepEqual(tag('forge:dyes/'+c),new Set([dye]));
      const old=vanilla(name+(plural?'_from_glass_pane':''));
      const r=base('tint_'+c+'_'+kind);
      assert.deepEqual(r.results,[old.result]);
      assert.deepEqual(bill(old).sort(),r.ingredients.map(x=>x.tag.startsWith('forge:dyes/')?dye:mc+kind).sort());
      assert(tag(wash.ingredients[0].tag).has(old.result.item));
    }
  }
  for(const id of ['glass',...colours.map(c=>c+'_stained_glass')]){
    const old=vanilla(id+'_pane'),r=base('pane_minecraft_'+id);
    assert.deepEqual(bill(old),[...r.ingredients,...r.ingredients].map(x=>x.item));
    assert.equal(r.results[0].count*2,old.result.count);
    assert.equal(r.results[0].item,old.result.item);
  }
  // Three lots of dyed blocks pay three dyes for the same 64 panes as eight pane lots.
  assert.equal(base('tint_blue_glass').results[0].count*3/3*base('pane_minecraft_blue_stained_glass').results[0].count,64);
  assert.equal(base('tint_blue_glass_pane').results[0].count*8,64);
});
test('a full bucket covers exactly one native powder batch or one solid engineering batch',()=>{
  const wet=base('cast_concrete');
  assert.equal(wet.ingredients.at(-1).amount,1000);
  assert.equal(wet.results[0].count,8);
  assert(tag('forge:gravel').has(ie+'slag_gravel'));
  assert.deepEqual(tag('forge:clay'),new Set([mc+'clay_ball']));
  assert(tag('forge:sand').has(mc+'sand'));
  for(const colour of colours){
    const p=vanilla(colour+'_concrete_powder').result;
    const dose=base('set_'+colour+'_concrete');
    assert.equal(dose.ingredients[0].item,p.item);
    assert.equal(p.count*dose.ingredients[1].amount,1000);
    assert.deepEqual(dose.results,[{item:mc+colour+'_concrete',count:1}]);
  }
  assert.deepEqual(base('clad_concrete').ingredients,[{item:ie+'concrete'},{tag:'forge:plates/lead'}]);
});
test('same-colour furnishings use two workpieces and keep their supports, paint accepts only plain iron',()=>{
  assert(tag('forge:sheetmetals').has(ie+'sheetmetal_iron'));
  for(const c of colours){
    const coat=base('coat_'+c);
    assert.equal(coat.ingredients.filter(x=>x.item===ie+'sheetmetal_iron').length,8);
    assert.equal(coat.ingredients.at(-1).tag,'forge:dyes/'+c);
    assert.equal(coat.results[0].count,8);
    assert(!coat.ingredients.some(x=>x.item===coat.results[0].item));
    const furniture=base('furnish_'+c);
    assert.deepEqual(furniture.results,[{item:'create:'+c+'_seat',count:1},{item:'create:'+c+'_table_cloth',count:2}]);
    assert.deepEqual(furniture.ingredients.map(x=>x.item||x.tag).sort(),
      [ie+'hemp_fabric',ie+'hemp_fabric','forge:dyes/'+c,'minecraft:wooden_slabs','create:andesite_alloy'].sort());
  }
  assert.equal(base('press_fabric').ingredients.filter(x=>x.tag==='forge:fiber_hemp').length,8);
  assert(tag('minecraft:wooden_slabs').has(ie+'slab_treated_wood_horizontal'));
});
test('building and fixture inputs retain lead, silver, scaffolding and dark stone costs',()=>{
  const glass=base('shade_glass');
  assert.equal(glass.ingredients.filter(x=>x.item===ie+'wire_lead').length,4);
  assert.equal(glass.ingredients.filter(x=>x.item===mc+'amethyst_shard').length,4);
  assert.equal(glass.results[0].count,3);
  assert.equal(current.recipes.press_ie_floodlight.ingredients.filter(x=>x.tag==='forge:plates/silver').length,3);
  for(const name of ['steel','alu']){
    const frame=base('frame_'+name),strip=current.recipes['recover_'+name+'_scaffolding_standard'];
    assert.equal(strip.ingredients[0].item,frame.results[0].item);
    assert.deepEqual(strip.results,[name==='steel'?{item:ie+'nugget_steel',count:2}:{item:ie+'nugget_aluminum',count:1}]);
    assert(frame.results[0].count*strip.results[0].count<3*9);
    assert.equal(base('guard_'+name).ingredients[0].item,ie+'metal_ladder_none');
  }
  for(const style of ['dark','scarlet','orange','green','purple']){
    const inlay=base('inlay_'+style);
    assert.equal(inlay.ingredients.filter(x=>x.item===bic+'fired_black_argillite').length,2);
    assert.equal(inlay.results[0].count/3*base('pane_born_in_chaos_v1_'+style+'_stained_glass').results[0].count,24);
  }
  for(const [id,original] of [['mix_signal','redstone_lamp'],['mix_sea_light','sea_lantern']]){
    const native=vanilla(original);
    assert.deepEqual(base(id).ingredients.map(x=>x.item).sort(),bill(native).sort());
    assert.deepEqual(base(id).results,[{item:native.result.item,count:1}]);
  }
  assert.equal(base('mix_argillite_lamp').ingredients.filter(x=>x.item===bic+'fired_black_argillite').length,4);
  assert.deepEqual(base('press_balloon').ingredients.at(-1),{tag:'forge:treated_wood_slab'});
  assert.deepEqual(engineering('connector_hv_relay').key.c.map(x=>x.item),[ie+'insulating_glass',ie+'slag_glass']);
});

test('press recipes do not compete with an automatic square made from part of one batch',()=>{
  const squares=new Map();
  for(const j of Object.values(jars))for(const file of j.names.filter(k=>/^data\/[^/]+\/recipes\/.*\.json$/.test(k))){
    const recipe=JSON.parse(j.read(file));
    if(recipe.type!=='minecraft:crafting_shaped')continue;
    const shape=recipe.pattern.join('');
    if(![4,9].includes(shape.length) || new Set(shape).size!==1)continue;
    const id=recipe.key[shape[0]].item;
    if(id)squares.set(id,Math.min(squares.get(id)||9,shape.length));
  }
  function collision(r){
    const bill=new Map();
    for(const input of r.ingredients){
      const valid=input.item?[input.item]:tag(input.tag);
      for(const id of valid)bill.set(id,(bill.get(id)||0)+1);
    }
    return [...bill.keys()].find(id=>squares.has(id) && bill.get(id)>=squares.get(id));
  }
  for(const [id,r] of selected)if(r.type==='create:compacting')assert.equal(collision(r),undefined,id);
  for(const [id,hit] of [['shade_glass',mc+'amethyst_shard'],['mix_argillite_lamp',bic+'fired_black_argillite'],
      ['mix_sea_light',mc+'prismarine_shard']]){
    assert.equal(collision(base(id)),hit);
    assert.equal(base(id).type,'create:mixing');
  }
});
test('locked machine limits support the largest batch, mixed outputs and water, without starting Forge',()=>{
  const {execFileSync}=require('node:child_process');
  const file=path.join(process.env.MOZU_MODS_DIR,'create-1.20.1-6.0.8.jar');
  const classes=['processing.basin.BasinRecipe','kinetics.mixer.MixingRecipe','kinetics.mixer.CompactingRecipe',
     'kinetics.press.MechanicalPressBlockEntity','fluids.transfer.FillingRecipe','kinetics.deployer.DeployerApplicationRecipe'];
  const code=execFileSync('javap',['-c','-p','-classpath',file,...classes.map(c=>'com.simibubi.create.content.'+c)],
    {encoding:'utf8'}).replaceAll('\r','');
  assert.match(code,/MixingRecipe extends .*BasinRecipe/);
  assert.match(code,/CompactingRecipe extends .*BasinRecipe/);
  assert.match(code,/allowShapedSquareInPress[\s\S]*ItemHelper.matchAllIngredients/);
  const basin=code.slice(0,code.indexOf('Compiled from "MixingRecipe'));
  assert.match(basin,/getMaxInputCount\(\);\s+Code:\s+0: bipush\s+64/);
  assert.match(basin,/getMaxOutputCount\(\);\s+Code:\s+0: iconst_4/);
  assert.match(basin,/getMaxFluidInputCount\(\);\s+Code:\s+0: iconst_2/);
  assert.match(code,/FillingRecipe[\s\S]*getRequiredFluid/);
  assert.match(code,/DeployerApplicationRecipe extends .*ItemApplicationRecipe/);
  for(const [,r] of selected){
    if(!r.type.startsWith('create:'))continue;
    assert(r.results.length>0 && r.results.length<=4);
    assert(r.ingredients.length>0 && r.ingredients.length<=64);
    assert(r.ingredients.filter(x=>x.fluid).length<=2);
    if(r.type==='create:filling'||r.type==='create:deploying')assert.equal(r.ingredients.length,2);
  }
});
test('independent modules and JEI switches never overwrite historical resources or leave stray entries',()=>{
  const off=Object.fromEntries(Object.keys(counts).map(id=>[id,false]));
  const legacy=release(66,off);
  assert.deepEqual(legacy.files,previous.files);
  assert.deepEqual(legacy.modules,previous.modules);
  const {createHash}=require('node:crypto');
  const old=require('./build.cjs').assemble({version:'0.65.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.65.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const file of saved)
    assert.equal(createHash('sha256').update(old.files.get(file.path).content).digest('hex'),file.sha256,file.path);
  for(const [id,n] of Object.entries(counts)){
    const single=release(66,{...off,[id]:true});
    assert.equal(audit(single,read).seen.size,n);
    assert.equal(Object.keys(single.recipes).length,Object.keys(previous.recipes).length+n);
    for(const file of single.files.values())for(const owner of file.modules)assert(!counts[owner]||owner===id);
  }
  const noJei=release(66,{jei_information:false});
  assert.equal(noJei.jeiInfo.size,0);
  assert.deepEqual(noJei.recipes,current.recipes);
});
test('reject underpayment, crossed dyes, waterless casting, output inflation and silent ingredient widening',()=>{
  const corruptions=[
    ['crush_cactus',r=>r.secondaries.push({chance:1,output:r.result})],
    ['crush_lilac',r=>r.energy=0],
    ['pane_born_in_chaos_v1_green_stained_glass',r=>r.results[0].count++],
    ['tint_purple_glass',r=>r.ingredients.at(-1).tag='forge:dyes/red'],
    ['tint_green_glass_pane',r=>r.ingredients[0].tag='forge:glass_panes'],
    ['set_red_concrete',r=>r.ingredients[1].amount=1],
    ['coat_white',r=>r.ingredients[0]={tag:'forge:sheetmetals'}],
    ['cast_concrete',r=>r.ingredients.pop()],
    ['shade_glass',r=>r.type='create:compacting'],
    ['guard_alu',r=>r.ingredients.reverse()],
    ['clad_concrete',r=>r.keepHeldItem=true],
    ['furnish_black',r=>r.ingredients.pop()],
    ['furnish_blue',r=>r.results[1].count++],
    ['inlay_dark',r=>r.ingredients.pop()],
    ['mix_argillite_lamp',r=>r.conditions.pop()],
    ['press_balloon',r=>r.ingredients.at(-1).tag='minecraft:wooden_slabs']
  ];
  for(const [key,breakIt] of corruptions){
    const id='base_'+key,recipe=structuredClone(base(key)),files=new Map(current.files);
    breakIt(recipe);
    const path='kubejs/data/expedition/recipes/'+id+'.json';
    files.set(path,{...files.get(path),content:JSON.stringify(recipe)});
    const modules=current.modules.map(m=>m.recipes?.[id]?{...m,recipes:{...m.recipes,[id]:recipe}}:m);
    assert.throws(()=>audit({...current,modules,files,recipes:{...current.recipes,[id]:recipe}},read),
      assert.AssertionError,key);
  }
});
