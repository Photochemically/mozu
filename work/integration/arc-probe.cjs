'use strict';
// Optional isolated-world observation only. Never bundled by build.cjs.
const fs=require('node:fs');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {contract}=require('./economy.cjs');

function targets(built=assemble()){
  const rows=contract(built,'careers').orders.map(row=>row.result.item);
  const parts=Object.values(built.modules.find(m=>m.id==='workshop_recovery').recipes);
  const kits=Object.values(built.modules.find(m=>m.id==='industrial_kits')?.recipes||{}).map(r=>r.result.item);
  const service=built.modules.some(m=>m.id==='industrial_service')?contract(built,'service').service.flatMap(r=>r.targets):[];
  const sites=Object.values(built.modules.find(m=>m.id==='site_recovery')?.recipes||{}).map(r=>r.ingredients[0].item);
  const refit=built.modules.some(m=>m.id==='reclaimed_orders')?contract(built,'refit').orders.map(row=>row.result.item):[];
  if(kits.length)kits.push(...['very_crude','crude','sturdy'].map(t=>'silentgear:'+t+'_repair_kit'));
  return [...new Set([...sites,...refit,...rows,...parts.map(r=>r.ingredients[0].item),...kits,...service])].sort();
}

// Serialized for the pinned Rhino. Read the IE cache, not just the recipe manager's
// generated-list wrapper. Use pristine sample stacks and the dynamic recycling subclass only.
function observe(event,ids,stamp){
  console.info('[MOZU_ARC_BEGIN] '+stamp);
  const Arc=Java.loadClass('blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe');
  const Recycling=Java.loadClass('blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe');
  const Empty=Java.loadClass('net.minecraft.core.NonNullList');
  const samples=ids.map(id=>{
    const stack=Item.of(id);
    if(stack.isEmpty()||String(stack.id)!==id)throw Error('unknown sample '+id);
    return stack;
  });
  const recipes=Arc.RECIPES.getRecipes(event.server.overworld()).iterator();
  const hits=[];
  let dynamic=0;
  while(recipes.hasNext()){
    const r=recipes.next();
    if(!(r instanceof Recycling))continue;
    dynamic++;
    const qty=r.input.getCount();
    const ingredient=r.input.getBaseIngredient();
    for(let i=0;i<samples.length;i++){
      if(!ingredient.test(samples[i]))continue;
      const sample=samples[i].copy();
      sample.setCount(qty);
      const empty=Empty.create();
      if(!r.matches(sample,empty))throw Error('unexpected arc predicate '+ids[i]);
      const stacks=r.generateActualOutput(sample,empty,0).iterator();
      const returned=[];
      while(stacks.hasNext()){
        const stack=stacks.next();
        if(!stack.isEmpty())returned.push([String(stack.id),stack.getCount()]);
      }
      hits.push({item:ids[i],required:qty,recipe:String(r.getId()),returned:returned});
    }
  }
  console.info('[MOZU_ARC_RESULT] '+JSON.stringify({stamp:stamp,checked:ids.length,dynamic:dynamic,hits:hits}));
}
const stamp=ids=>crypto.createHash('sha256').update(JSON.stringify(ids)).update(observe.toString().replace(/\r/g,'')).digest('hex').slice(0,16);
function script(ids=targets()){
  return '// Isolated test only. Remove this script after inspection.\nPlayerEvents.loggedIn(event => {\n  ('+
    observe.toString()+')(event,'+JSON.stringify(ids)+',"'+stamp(ids)+'");\n});\n';
}
function result(log,ids=targets()){
  const begin='[MOZU_ARC_BEGIN] ',end='[MOZU_ARC_RESULT] ';
  const [a,b]=log.split(/\r?\n/).filter(l=>l.includes(begin)||l.includes(end)).slice(-2);
  assert(a?.endsWith(begin+stamp(ids))&&b?.includes(end),'no completed matching arc session');
  const report=JSON.parse(b.slice(b.indexOf(end)+end.length));
  assert.equal(report.stamp,stamp(ids));
  assert.equal(report.checked,ids.length);
  assert(Number.isSafeInteger(report.dynamic)&&report.dynamic>0,'dynamic IE recipes missing or not ready');
  assert(Array.isArray(report.hits));
  for(const hit of report.hits){
    assert(ids.includes(hit.item)&&Number.isSafeInteger(hit.required)&&hit.required>0);
    assert(Array.isArray(hit.returned)&&hit.recipe.includes(':'));
    for(const [id,n] of hit.returned)assert(id.includes(':')&&Number.isSafeInteger(n)&&n>0);
  }
  return {...report,needsReview:report.hits.length>0};
}
module.exports={targets,script,result};
if(require.main===module){
  const [mode,file,...extra]=process.argv.slice(2);
  assert(file&&!extra.length&&['--emit','--read'].includes(mode),'--emit NEW_FILE.js | --read latest.log');
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(),{flag:'wx'});
  }else{
    const report=result(fs.readFileSync(file,'utf8'));
    console.log(JSON.stringify(report,null,2));
    if(report.needsReview)process.exitCode=2;
  }
}
