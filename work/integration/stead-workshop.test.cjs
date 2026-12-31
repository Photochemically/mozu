'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');

function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  silentgear:mod('silent-gear-1.20.1-3.6.7','0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const {audit,counts}=require('./stead-audit.cjs');
const current=release(68),previous=release(67);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const {bill}=require('./base-audit.cjs');
const mc='minecraft:',ie='immersiveengineering:',cr='create:';
const vanilla=name=>read('minecraft',name);
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('stead_'));
const recipe=id=>current.recipes['stead_'+id];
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

const sg='silentgear:';
const colourList=Array.from(tag('minecraft:wool')).filter(s=>s.startsWith(mc)).map(s=>s.slice(mc.length,-5));
function patched(name){
  const file='data/minecraft/recipes/'+name+'.json';
  return forge.names.includes(file)?JSON.parse(forge.read(file)):vanilla(name);
}
function input(r){
  return r.ingredients.map(x=>x.tag?'#'+x.tag:x.item);
}
function same(name,original,transform=i=>[i]){
  const r=recipe(name);
  assert.deepEqual(input(r).sort(),bill(original).flatMap(transform).sort(),name);
  assert.deepEqual(r.results,[{item:original.result.item,count:original.result.count??1}],name);
}

test('all seven modules match locked original bills, local item models and actual tag members',()=>{
  const {items,seen}=audit(current,read);
  assert.equal(seen.size,117);
  assert.equal(current.jeiInfo.size-previous.jeiInfo.size,29);
  for(const m of current.modules.filter(m=>counts[m.id]))
    for(const id of [...Object.keys(m.jeiInfo),...Object.keys(m.tooltips)])items.add(id);
  for(const id of items){
    const [ns,path]=id.split(':');
    assert(jars[ns].names.includes('assets/'+ns+'/models/item/'+path+'.json'),id);
  }
  for(const [,r] of selected)for(const i of r.ingredients||[])if(i.tag)assert(tag(i.tag).size,i.tag);
  assert.deepEqual(tag('forge:leather'),new Set([mc+'leather',ie+'ersatz_leather']));
  assert.deepEqual(tag('forge:string'),new Set([mc+'string',sg+'flax_string',sg+'sinew_fiber']));
});
test('the eight flax ages and three native drops match the crop renderer, seed oil and dye cost',()=>{
  const sgJson=name=>JSON.parse(jars.silentgear.read(name));
  const state=sgJson('assets/silentgear/blockstates/flax_plant.json');
  assert.deepEqual(Object.keys(state.variants).sort(),Array.from({length:8},(_,i)=>'age='+i));
  const loot=sgJson('data/silentgear/loot_tables/blocks/flax_plant.json');
  assert.deepEqual(loot.pools.map(p=>p.entries[0].name),recipe('flax').results.map(x=>x.item));
  assert.deepEqual(bill(read('silentgear','blue_dye_from_flax_flowers')),Array(4).fill(sg+'flax_flowers'));
  assert.equal(read('silentgear','blue_dye_from_flax_flowers').result.item,mc+'blue_dye');
  assert.equal(recipe('flax_oil').energy,6400);
  assert(recipe('flax_oil').fluid.amount<read('immersiveengineering','squeezer/hemp_seeds').fluid.amount);
});
test('one room shares five wool of the same colour and follows Forge candle and rod substitutions',()=>{
  assert.equal(colourList.length,16);
  for(const colour of colourList){
    same('bed_'+colour,patched(colour+'_bed'));
    same('rug_'+colour,patched(colour+'_carpet'));
    same('banner_'+colour,patched(colour+'_banner'),k=>[k==='#forge:rods/wooden'?mc+'stick':k]);
    const mats=[...bill(patched(colour+'_bed')),...bill(patched(colour+'_carpet'))];
    assert.equal(mats.filter(k=>k===mc+colour+'_wool').length,5);
    assert.deepEqual(patched(colour+'_bed').pattern,['###','XXX']);
    assert.deepEqual(patched(colour+'_carpet').pattern,['##']);
    same('candle_'+colour,patched(colour+'_candle'),k=>[k===mc+'candle'?k:'#forge:dyes/'+colour]);
    assert(tag('forge:dyes/'+colour).has(mc+colour+'_dye'));
  }
  assert.deepEqual(bill(patched('candle')),['#forge:string',mc+'honeycomb']);
  assert.deepEqual(bill(patched('item_frame')),Array(9).fill('#forge:rods/wooden').with(4,mc+'leather'));
  same('painting',vanilla('painting'));
  same('frame',vanilla('item_frame'),k=>[k===mc+'leather'?'#forge:leather':k]);
  assert(tag('forge:rods/wooden').has(mc+'stick'));
  assert(tag('minecraft:planks').has(mc+'oak_planks'));
});
test('flax and sinew may each replace string without returning more fibre than charged',()=>{
  same('loom',patched('loom'));
  assert.deepEqual(bill(read('silentgear','flax_string')),[sg+'flax_fiber',sg+'flax_fiber']);
  const dry=read('silentgear','dried_sinew');
  assert.equal(dry.type,mc+'smelting');
  assert.deepEqual(dry.ingredient,{item:sg+'sinew'});
  const mill=recipe('comb_sinew');
  assert.equal(mill.processingTime,100);
  assert.deepEqual(mill.ingredients,[{item:dry.result}]);
  same('comb_sinew',read('silentgear','sinew_fiber'));
  assert.equal(mill.results[0].count,3);
  for(const [,r] of Object.entries(previous.recipes))
    if(['create:milling','create:crushing'].includes(r.type))
      assert(!input(r).includes(dry.result));
  for(const source of [...Object.values(jars),forge]){
    for(const f of source.names.filter(k=>/^data\/[^/]+\/recipes\/.*\.json$/.test(k))){
      const r=JSON.parse(source.read(f));
      if(['create:milling','create:crushing'].includes(r.type))
        assert(!input(r).includes(dry.result),f);
    }
  }
  const crushed=read('create','crushing/wool');
  assert.deepEqual(crushed.results,[{item:mc+'string',count:2},{chance:0.5,item:mc+'string'}]);
  assert.deepEqual(read('create','milling/wool').results,[{item:mc+'string'}]);
  for(const id of ['flax_string','sinew_fiber']){
    const sub=k=>[k==='#forge:string'||k===mc+'string'?sg+id:k];
    same('wick_'+id,patched('candle'),sub);
    assert.equal(recipe('wick_'+id).ingredients[1].item,sg+id);
    same('lead_'+id,patched('lead'),sub);
    same('weave_'+id,patched('white_wool_from_string'),sub);
    assert.equal(input(recipe('weave_'+id)).length,read('immersiveengineering','crusher/wool').result.count);
  }
});
test('leather scraps round up for every mixed batch and the reversible armour never accepts ersatz leather',()=>{
  same('horse',patched('leather_horse_armor'));
  assert.equal(bill(patched('leather')).length,4);
  for(let h=1;h<4;h++){
    const r=recipe('piece_'+h);
    assert.equal(input(r).filter(x=>x===mc+'rabbit_hide').length,h);
    const s=input(r).filter(x=>x===sg+'leather_scrap').length;
    assert.equal(s,Math.ceil(9*(1-h/4)));
  }
  const substitute=read('immersiveengineering','bottling/ersatz_leather');
  assert.deepEqual(substitute.fluid,{tag:'forge:plantoil',amount:125});
  assert.deepEqual(substitute.results[1],substitute.inputs[0]);
  assert.deepEqual(selected.filter(([,r])=>inputOrEmpty(r).includes('#forge:leather')).map(([k])=>k).sort(),
    ['stead_conveyor','stead_frame']);
  function inputOrEmpty(r){return r.ingredients?input(r):[];}
});
test('honey conversion keeps the glass and cannot multiply sugar, ethanol, chocolate or tea',()=>{
  for(const tag of ['tea','honey']){
    const entries=JSON.parse(jars.create.read('data/forge/tags/fluids/'+tag+'.json'));
    assert(entries.values.includes(cr+tag));
    const r=recipe('bottle_'+tag);
    assert.equal(r.input.item,mc+'glass_bottle');
    assert.equal(r.fluid.amount,250);
  }
  const brew=read('immersiveengineering','fermenter/honey');
  assert.deepEqual(brew.input,recipe('bottle_honey').results[0]);
  assert.deepEqual(brew.result,recipe('bottle_honey').input);
  assert.deepEqual(brew.fluid,{amount:250,fluid:ie+'ethanol'});
  assert.equal(recipe('chocolate').results[0].amount,patched('sugar_from_honey_bottle').result.count*250);
  assert.equal(read('create','mixing/tea').results[0].amount,recipe('bottle_tea').fluid.amount*2);
  assert.equal(recipe('rolls').ingredients.find(x=>x.fluidTag==='forge:milk').amount,250*recipe('rolls').results[0].count);
});
test('mail and storage start with raw materials, never charged as a filled container',()=>{
  for(const colour of colourList){
    same('postbox_'+colour,read('create','crafting/logistics/'+colour+'_postbox'),
      k=>k===mc+'barrel'?bill(patched('barrel')):[k]);
    assert.equal(recipe('postbox_'+colour).ingredients.length,10);
  }
  same('bookcase',patched('bookshelf'));
  same('shelf',patched('chiseled_bookshelf'));
  for(const [,r] of selected)for(const i of r.ingredients||[])
    assert(!/(barrel|postbox|chest|crate|bucket)$/.test(i.item||''));
});
test('independent modules and JEI switches never overwrite historical resources or leave stray entries',()=>{
  const off=Object.fromEntries(Object.keys(counts).map(id=>[id,false]));
  const legacy=release(68,off);
  assert.deepEqual(legacy.files,previous.files);
  assert.deepEqual(legacy.modules,previous.modules);
  const {createHash}=require('node:crypto');
  const old=require('./build.cjs').assemble({version:'0.67.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.67.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const file of saved)
    assert.equal(createHash('sha256').update(old.files.get(file.path).content).digest('hex'),file.sha256,file.path);
  for(const [id,n] of Object.entries(counts)){
    const single=release(68,{...off,[id]:true});
    assert.equal(audit(single,read).seen.size,n);
    assert.equal(Object.keys(single.recipes).length,Object.keys(previous.recipes).length+n);
    for(const file of single.files.values())for(const owner of file.modules)assert(!counts[owner]||owner===id);
  }
  const noJei=release(68,{jei_information:false});
  assert.equal(noJei.jeiInfo.size,0);
  assert.deepEqual(noJei.recipes,current.recipes);
});

test('locked Create accepts ten solid charges and two fluid inputs, and IE has space for the three harvests',()=>{
  const {execFileSync}=require('node:child_process');
  const files=['create-1.20.1-6.0.8','ImmersiveEngineering-1.20.1-10.2.0-183','silent-gear-1.20.1-3.6.7'];
  const code=execFileSync('javap',['-constants','-c','-p','-classpath',
    files.map(f=>path.join(process.env.MOZU_MODS_DIR,f+'.jar')).join(path.delimiter),
    'com.simibubi.create.content.processing.basin.BasinRecipe',
    'blusunrize.immersiveengineering.common.blocks.metal.ClocheBlockEntity',
    'blusunrize.immersiveengineering.client.utils.ClocheRenderFunctions$RenderFunctionCrop',
    'net.silentchaos512.gear.block.ModCropBlock'],{encoding:'utf8'}).replaceAll('\r','');
  assert.match(code,/getMaxInputCount\(\);\s+Code:\s+0: bipush\s+64/);
  assert.match(code,/getMaxFluidInputCount\(\);\s+Code:\s+0: iconst_2/);
  assert.match(code,/NUM_SLOTS = 7;/);
  assert.match(code,/ModCropBlock extends net.minecraft.world.level.block.CropBlock/);
  assert.match(code,/RenderFunctionCrop[\s\S]*instanceof\s+.*CropBlock/);
  for(const [,r] of selected.filter(([,r])=>r.type.startsWith(cr))){
    const fluids=r.ingredients.filter(i=>i.fluidTag||i.fluid);
    assert(fluids.length<=2 && fluids.every(f=>f.amount>0 && f.amount<=1000));
    assert(new Set(r.ingredients.filter(x=>x.tag||x.item).map(x=>x.item||x.tag)).size<=9);
    assert(r.ingredients.length-fluids.length<=64);
  }
});

// A competing recipe can consume a proper subset before the last charge arrives.
// Limit this check to the locked grids and processing recipes, not dynamic third-party matchers.
test('no smaller mixer, press or automatic square intercepts a homogeneous charge in the locked recipes',()=>{
  const rules=[],sources=new Map();
  for(const jar of [...Object.values(jars),forge])for(const file of jar.names)
    if(/^data\/[^/]+\/recipes\/.*\.json$/.test(file))sources.set(file,jar);
  const mix='create:mixing',press='create:compacting';
  for(const [file,jar] of sources){
    const r=JSON.parse(jar.read(file));
    if(r.type==='minecraft:crafting_shaped'){
      const shape=r.pattern.join('');
      if([4,9].includes(shape.length)&&new Set(shape).size===1)
        rules.push([file,press,Array(shape.length).fill(r.key[shape[0]])]);
    }
    if(r.type==='minecraft:crafting_shapeless'&&r.ingredients.length>=2)rules.push([file,mix,r.ingredients]);
    if([mix,press].includes(r.type))rules.push([file,r.type,r.ingredients]);
  }
  for(const [key,r] of Object.entries(current.recipes))if([mix,press].includes(r.type))rules.push([key,r.type,r.ingredients]);
  const content=new Map();
  function members(key){
    if(content.has(key))return content.get(key);
    const result=new Set();
    content.set(key,result);
    const name='data/'+key.replace(':','/tags/items/')+'.json';
    for(const src of [...Object.values(jars),forge]){
      if(!src.names.includes(name))continue;
      for(let v of JSON.parse(src.read(name)).values){
        if(typeof v!=='string')v=v.id;
        if(v.startsWith('#'))for(const x of members(v.slice(1)))result.add(x);
        else result.add(v);
      }
    }
    return result;
  }
  function fits(need,payment){
    if(Array.isArray(need))return need.some(v=>fits(v,payment));
    if(payment.amount)return payment.amount>=need.amount && payment.fluidTag===need.fluidTag && payment.fluid===need.fluid;
    const applicable=payment.item?[payment.item]:members(payment.tag);
    for(const k of applicable)if(k===need.item || (need.tag && members(need.tag).has(k)))return true;
    return false;
  }
  function intercept(bill,charge){
    const matches=bill.map(req=>charge.flatMap((i,j)=>fits(req,i)?[j]:[]));
    if(matches.some(set=>!set.length))return false;
    const used=new Map();
    function take(i,seen){
      for(const j of matches[i]){
        if(seen.has(j))continue;
        seen.add(j);
        if(!used.has(j)||take(used.get(j),seen)){used.set(j,i);return true;}
      }
      return false;
    }
    return matches.every((_,i)=>take(i,new Set()));
  }
  // Tablecloth is an example of why sail and nozzle use a different machine.
  assert(intercept([{tag:'minecraft:wool'},{item:cr+'andesite_alloy'}],recipe('sail').ingredients));
  for(const [key,row] of selected)if([mix,press].includes(row.type)){
    for(const [other,type,inputs] of rules){
      if(key===other||type!==row.type||inputs.length>row.ingredients.length)continue;
      assert(!intercept(inputs,row.ingredients),key+' vs '+other);
    }
  }
});
test('reject undercharging, crossed colour, substituted materials, forced secondary results and missing heat',()=>{
  const cases=[
    ['flax',r=>r.results[0].count=4],['flax_oil',r=>r.energy=0],
    ['comb_sinew',r=>r.results[0].count++],['yard_light',r=>r.ingredients.at(-1).amount=250],['wick_sinew_fiber',r=>r.keepHeldItem=true],
    ['lead_flax_string',r=>r.ingredients.pop()],['banner_blue',r=>r.ingredients[0].item='minecraft:red_wool'],
    ['bed_cyan',r=>r.ingredients.pop()],['rug_pink',r=>r.results[0].count=4],
    ['horse',r=>r.ingredients[0]={tag:'forge:leather'}],['piece_1',r=>r.ingredients.splice(2,1)],
    ['bottle_tea',r=>r.results.push({item:mc+'glass_bottle'})],['rolls',r=>delete r.heatRequirement],
    ['chocolate',r=>r.results[0].amount=1000],['postbox_white',r=>r.ingredients[0]={item:mc+'barrel'}]
  ];
  for(const [id,change] of cases){
    const pack=release(68);
    change(pack.recipes['stead_'+id]);
    assert.throws(()=>audit(pack,read),assert.AssertionError,id);
  }
});
