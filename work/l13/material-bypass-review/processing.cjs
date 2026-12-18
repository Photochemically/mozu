'use strict';
// Read each pinned archive once. Recipe paths name the device as well as the resource.
const assert=require('node:assert/strict');
const path=require('node:path');
const {archive}=require('../audit-lib.cjs');
const {modsDir,openMc}=require('../loot-valuation/sources.cjs');
const {forgeDefault}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const pins=require('../../mod-audit/manifest.json');
const unique=xs=>[...new Set(xs)].sort();
const byName=(a,b)=>a<b?-1:a>b?1:0;
const FORGE_SHA='bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1';

function originals() {
  const recipes=new Map(),tags=new Map(),loaded=new Set(['minecraft','forge']);
  function collect(jar,source) {
    for(const file of jar.names) {
      if(file==='META-INF/mods.toml') {
        const meta=jar.read(file).toString();
        for(const [,block] of meta.matchAll(/^\s*\[\[mods\]\]([^\[]*)/gm)){
          const mod=block.match(/^\s*modId\s*=\s*["']([\w.-]+)["']/m);
          if(mod)loaded.add(mod[1]);
        }
      }
      const match=file.match(/^data\/([\w.-]+)\/(recipes|tags\/items)\/(.+)\.json$/);
      if(!match)continue;
      const id=match[1]+':'+match[3],data=JSON.parse(jar.read(file));
      if(match[2]==='recipes') {
        // Forge's own replacements supersede the vanilla crafting recipes. No arbitrary mod order.
        if(recipes.has(id))assert((source==='forge' && id.startsWith('minecraft:')) ||
          (id==='minecraft:repair_item' && data.type==='silentgear:crafting_special_repairitem'),'Ambiguous recipe '+id);
        recipes.set(id,data);
      } else {
        const list=tags.get(id)??[];
        list.push(data);tags.set(id,list);
      }
    }
  }
  collect(openMc(),'minecraft');
  const forge=archive(process.env.MOZU_FORGE_UNIVERSAL_JAR||forgeDefault('universal'));
  assert.equal(forge.sha256,FORGE_SHA);
  collect(forge,'forge');
  for(const pin of pins) {
    const jar=archive(path.join(modsDir(),pin.file));
    assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file);
    collect(jar,pin.file);
  }
  assert(loaded.has('immersiveengineering') && loaded.has('create') && !loaded.has('silents_mechanisms'));
  return {recipes,tags,loaded};
}
function resolver(tags,optional) {
  const memo=new Map();
  function expand(name,stack=[]) {
    if(memo.has(name))return memo.get(name);
    assert(!stack.includes(name),'Cyclic tag '+[...stack,name].join(' -> '));
    const result=[];
    for(const raw of tags.get(name)??[]) {
      assert(!raw.replace && !raw.remove && !raw.conditions,'Review tag override '+name);
      for(const v of raw.values) {
        if(v.required===false && !optional)continue;
        const id=typeof v==='string'?v:v.id;
        assert(/^#?([\w.-]+:)?[\w./-]+$/.test(id),'Invalid member of '+name);
        const token=id.replace(/^#/,'');
        const member=token.includes(':')?token:'minecraft:'+token;
        if(id.startsWith('#'))result.push(...expand(member,[...stack,name]));
        else result.push(member);
      }
    }
    const flat=unique(result);
    memo.set(name,flat);
    return flat;
  }
  return expand;
}
function gate(c,expand,loaded) {
  if(c.type==='forge:mod_loaded')return loaded.has(c.modid);
  if(c.type==='forge:tag_empty')return !expand(c.tag).length;
  if(c.type==='forge:not'){
    const ok=gate(c.value,expand,loaded);
    return ok===null?null:!ok;
  }
  return null;
}

// A tag or ingredient array is one choice. Repeated recipe slots consume multiple units.
function slot(spec,expand) {
  const count=spec.count??1;
  assert(Number.isSafeInteger(count) && count>0,'Bad ingredient count');
  const from=[];
  function members(s) {
    if(typeof s==='string')return [s];
    if(Array.isArray(s))return s.flatMap(members);
    if(s.base_ingredient)return members(s.base_ingredient);
    if(s.values && Array.isArray(s.values))return members(s.values);
    if(s.tag){from.push(s.tag);return expand(s.tag);}
    return s.item?[s.item]:[];
  }
  const ids=unique(members(spec));
  return {ids,count,...(from.length?{tags:unique(from)}:{})};
}
function inputsOf(raw,expand) {
  const grouped=new Map();
  for(const entry of raw) {
    const s=slot(entry,expand),key=JSON.stringify(s.ids);
    if(!grouped.has(key))grouped.set(key,s);
    else {
      const prev=grouped.get(key);
      prev.count+=s.count;
      if(s.tags)prev.tags=unique([...(prev.tags??[]),...s.tags]);
    }
  }
  return [...grouped.values()];
}
const storage=new Map([
  ['minecraft:gold_nugget','minecraft:gold_ingot'],['minecraft:gold_ingot','minecraft:gold_block'],
  ['minecraft:iron_nugget','minecraft:iron_ingot'],['minecraft:iron_ingot','minecraft:iron_block'],
  ['minecraft:diamond','minecraft:diamond_block'],['minecraft:netherite_ingot','minecraft:netherite_block'],
  ['immersiveengineering:ingot_steel','immersiveengineering:storage_steel'],
  ['immersiveengineering:nugget_steel','immersiveengineering:ingot_steel'],
  ['create:brass_ingot','create:brass_block'],['create:brass_nugget','create:brass_ingot'],
  ...['crimson_iron','crimson_steel'].flatMap(k=>[
    ['silentgear:'+k+'_nugget','silentgear:'+k+'_ingot'],['silentgear:'+k+'_ingot','silentgear:'+k+'_block']])
]);
function conversion(a,b,n,m) {
  if(storage.get(a)===b && n===9*m || storage.get(b)===a && m===9*n)return 'storage';
  if(n===m && a!==b && ((/_(dust|ingot)$/.test(a) && /_(dust|ingot)$/.test(b) &&
    a.replace(/_(dust|ingot)$/,'')===b.replace(/_(dust|ingot)$/,'')) ||
    [a,b].sort().join('/')==='immersiveengineering:dust_steel/immersiveengineering:ingot_steel'))return 'form';
  return null;
}
function parts(id,r) {
  const info={};
  for(const k of ['energy','time','processingTime','process_time','cookingtime','heatRequirement','mold','category','damage'])
    if(r[k]!=null)info[k]=r[k];
  switch(r.type) {
    case 'minecraft:crafting_shaped':
      return [r.pattern.join('').split('').filter(c=>c!==' ').map(c=>r.key[c]),[r.result],info];
    case 'minecraft:crafting_shapeless':case 'silentgear:damage_item':
    case 'silents_mechanisms:alloy_smelting':case 'silentgear:compounding/metal':
      return [r.ingredients,[r.result],info];
    case 'minecraft:smelting':case 'minecraft:blasting':
      return [[r.ingredient],[r.result],{...info,fuel:true}];
    case 'silentgear:salvaging':return [[r.ingredient],r.results,{...info,upperOnly:true}];
    case 'apotheosis:salvaging':
      return [[r.input],r.outputs.map(x=>({...x.stack,min:x.min_count,max:x.max_count})),info];
    case 'create:crushing':case 'create:milling':case 'create:pressing':case 'create:compacting':case 'create:mixing':
      return [r.ingredients,r.results,info];
    case 'create:sequenced_assembly':
      if(id!=='create:sequenced_assembly/sturdy_sheet')return;
      assert.equal(r.loops,1);
      assert.deepEqual(r.sequence.map(s=>s.type),['create:filling','create:pressing','create:pressing']);
      assert.equal(r.sequence[0].ingredients[1].fluid,'minecraft:lava');
      return [[r.ingredient],r.results,{sequence:r.sequence.map(s=>s.type),lavaMb:r.sequence[0].ingredients[1].amount}];
    case 'immersiveengineering:crusher':case 'immersiveengineering:arc_furnace':
      return [[r.input,...(r.additives??[])],[...(r.results??[r.result]),...(r.secondaries??[])],info];
    case 'immersiveengineering:metal_press':case 'immersiveengineering:blast_furnace':
      return [[r.input],[r.result],r.type.endsWith(':blast_furnace')?{...info,fuel:true}:info];
    case 'immersiveengineering:alloy':return [[r.input0,r.input1],[r.result],{...info,fuel:true}];
    case 'immersiveengineering:blueprint':return [r.inputs,[r.result],info];
  }
}

// Restrict crafting to materials, not manufacturing equipment just to dismantle it.
const craftingIntermediates=new Set([...storage.keys(),...storage.values(),
  'create:polished_rose_quartz','create:iron_sheet','immersiveengineering:plate_iron',
  'minecraft:magma_cream','minecraft:copper_ingot','minecraft:blaze_rod','create:zinc_ingot']);
function buildProcessGraph(raw,optional,targets) {
  const expand=resolver(raw.tags,optional),book=new Map(),graph=new Map(),ignored=new Set();
  for(const [id,r] of raw.recipes) {
    const p=parts(id,r);
    if(!p)continue;
    const [ingredients,results,info]=p;
    const fluids=ingredients.filter(x=>x.fluid || x.fluidTag).map(({fluid,fluidTag,amount})=>
      ({fluid:fluid??'#'+fluidTag,amount}));
    if(fluids.length)info.fluids=fluids;
    const outputs=[];
    for(const res of results) {
      if(!res || res.fluid)continue;
      const out=slot(res.output??res,expand);
      if(!out.ids.length)continue;
      // Multiple members of a result tag are alternatives, never simultaneous yields.
      const value={item:out.ids[0],count:out.count};
      if(out.ids.length>1)value.alternatives=out.ids;
      if(out.tags)value.tags=out.tags;
      if(res.chance!=null) {
        assert(Number.isFinite(res.chance) && res.chance>=0 && res.chance<=1,'Check probability '+id);
        value.chance=res.chance;
      }
      if(res.max!=null){
        assert(Number.isInteger(res.min) && Number.isInteger(res.max) && res.min>=0 && res.max>=res.min,id);
        value.min=res.min;value.max=res.max;delete value.count;
      }
      if(res.conditions?.length)value.conditions=res.conditions;
      outputs.push(value);
    }
    if(!outputs.length)continue;
    if(r.type.startsWith('minecraft:crafting_') && !outputs.some(o=>targets.has(o.item)||craftingIntermediates.has(o.item)))continue;
    const inputs=inputsOf(ingredients.filter(x=>!x.fluid && !x.fluidTag),expand);
    const conditions=r.conditions??[];
    const checks=conditions.map(c=>gate(c,expand,raw.loaded));
    const status=checks.includes(false)?'disabled':checks.includes(null)?'conditional':
      inputs.some(s=>!s.ids.length)?'unresolved':'available';
    const rec={type:r.type,inputs,outputs,...info,...(conditions.length?{conditions}:{}),status};
    book.set(id,rec);
    if(status==='unresolved')ignored.add(id);
    for(const s of inputs)for(const input of s.ids) {
      // Tools are not a feedstock, even if they are present in the loot.
      if(s.tags?.includes('forge:hammers') || input==='immersiveengineering:hammer')continue;
      for(const output of unique(outputs.flatMap(o=>o.alternatives??[o.item]))) {
        if(output===input)continue;
        const lines=outputs.filter(o=>(o.alternatives??[o.item]).includes(output));
        const amount=lines.reduce((n,o)=>n+(o.max??o.count)*(o.chance??1),0);
        const kind=conversion(input,output,s.count,amount);
        const coInputs=!!(info.lavaMb || fluids.length) || inputs.some(x=>x!==s && !x.tags?.includes('forge:hammers') &&
          !(x.ids.length===1 && x.ids[0]==='immersiveengineering:hammer'));
        const e={id,input,output,status,kind,coInputs,rate:amount/s.count,upper:!!info.upperOnly || lines.some(o=>o.max!=null),
          stochastic:lines.some(o=>o.chance<1)};
        if(status==='available' && lines.some(o=>o.conditions || o.alternatives))e.status='conditional';
        if(!graph.has(input))graph.set(input,[]);
        graph.get(input).push(e);
      }
    }
  }
  return {graph,book,expand,ignored};
}

// Track the path, never mark an intermediate globally visited: two devices can produce it at different rates.
function reach(graph,item,targets) {
  const out=[];
  for(const edge of graph.get(item)??[]) {
    if(targets.has(edge.output))out.push([edge]);
    for(const last of graph.get(edge.output)??[]) {
      if(last.output===item || !targets.has(last.output))continue;
      out.push([edge,last]);
    }
  }
  return out;
}
module.exports={originals,resolver,gate,slot,inputsOf,conversion,buildProcessGraph,reach,unique,byName};
