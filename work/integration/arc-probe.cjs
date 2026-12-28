'use strict';
// Optional isolated-world observation only. Never bundled by build.cjs.
const fs=require('node:fs');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {contract}=require('./economy.cjs');

function targets(built=assemble(),includeShapes=true){
  const rows=contract(built,'careers').orders.map(row=>row.result.item);
  const parts=Object.values(built.modules.find(m=>m.id==='workshop_recovery').recipes);
  const kits=Object.values(built.modules.find(m=>m.id==='industrial_kits')?.recipes||{}).map(r=>r.result.item);
  const service=built.modules.some(m=>m.id==='industrial_service')?contract(built,'service').service.flatMap(r=>r.targets):[];
  const sites=Object.values(built.modules.find(m=>m.id==='site_recovery')?.recipes||{}).map(r=>r.ingredients[0].item);
  const refit=built.modules.some(m=>m.id==='reclaimed_orders')?contract(built,'refit').orders.map(row=>row.result.item):[];
  if(kits.length)kits.push(...['very_crude','crude','sturdy'].map(t=>'silentgear:'+t+'_repair_kit'));
  const shapes=[];
  if(includeShapes)shapes.push(...require('./cross-market.cjs').additional);
  if(includeShapes)for(const metal of ['steel','alu']){
    shapes.push('immersiveengineering:'+metal+'_slope');
    for(const shape of ['stairs','slab'])for(const style of ['standard','wooden_top','grate_top'])
      shapes.push('immersiveengineering:'+shape+'_'+metal+'_scaffolding_'+style);
  }
  return [...new Set([...shapes,...sites,...refit,...rows,...parts.map(r=>r.ingredients[0].item),...kits,...service])].sort();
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
  // The pinned Rhino re-declares loop-local const bindings on the next iteration.
  while(recipes.hasNext()){
    var r=recipes.next();
    if(!(r instanceof Recycling))continue;
    dynamic++;
    var qty=r.input.getCount();
    var ingredient=r.input.getBaseIngredient();
    for(let i=0;i<samples.length;i++){
      if(!ingredient.test(samples[i]))continue;
      var sample=samples[i].copy();
      sample.setCount(qty);
      var recipe=String(r.getId());
      var max=sample.isDamageableItem()?sample.getMaxDamage():0;
      var wear=[0];
      if(max>1)wear.push(Math.floor(max/2));
      if(max>2)wear.push(max-1);
      var trials=[];
      for(let j=0;j<wear.length;j++){
        var input=sample.copy();
        if(max>0)input.setDamageValue(wear[j]);
        var empty=Empty.withSize(4,Item.of('minecraft:air'));
        var chosen=Arc.findRecipe(event.server.overworld(),input,empty);
        var selected=chosen==null?null:String(chosen.getId());
        var matches=r.matches(input,empty);
        var returned=[];
        let tagged=false;
        if(matches){
          var stacks=r.generateActualOutput(input,empty,0).iterator();
          while(stacks.hasNext()){
            var stack=stacks.next();
            if(stack.isEmpty())continue;
            // KubeJS masks hasTag() with its item-tag membership overload.
            var nbt=String(stack.getNbtString());
            if(nbt!=='null'&&nbt!=='{}')tagged=true;
            returned.push([String(stack.id),stack.getCount()]);
          }
        }
        // Keep an overridden or rejected candidate for diagnosis, never credit its hypothetical return.
        trials.push({damage:input.getDamageValue(),matches:matches,selected:selected,tagged:tagged,returned:returned});
      }
      hits.push({item:ids[i],required:qty,recipe:recipe,max:max,trials:trials});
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
  const seen=new Set(),idPattern=/^[a-z0-9_.-]+:[a-z0-9_./-]+$/;
  for(const hit of report.hits){
    assert(ids.includes(hit.item)&&Number.isSafeInteger(hit.required)&&hit.required>0&&hit.required<=64);
    assert(idPattern.test(hit.recipe)&&Number.isSafeInteger(hit.max)&&hit.max>=0);
    const key=hit.item+'|'+hit.recipe;
    assert(!seen.has(key),'duplicate arc hit');
    seen.add(key);
    const wear=[0];
    if(hit.max>1)wear.push(Math.floor(hit.max/2));
    if(hit.max>2)wear.push(hit.max-1);
    assert.deepEqual(hit.trials.map(t=>t.damage),wear,'incomplete wear samples');
    for(const t of hit.trials){
      assert(t.selected===null||idPattern.test(t.selected));
      assert(typeof t.matches==='boolean'&&typeof t.tagged==='boolean'&&Array.isArray(t.returned));
      assert(t.matches ? t.selected!==null : t.returned.length===0 && t.selected!==hit.recipe,'arc predicate mismatch');
      for(const row of t.returned)assert(Array.isArray(row)&&row.length===2&&idPattern.test(row[0])&&Number.isSafeInteger(row[1])&&row[1]>0);
    }
  }
  return {...report,needsReview:report.hits.length>0};
}
function reconcile(report,book){
  const {exposure}=require('./circular.cjs');
  return report.hits.flatMap(({item,required,recipe,trials})=>trials.map(t=>{
    const base={item,recipe,damage:t.damage};
    if(!t.matches)return {...base,state:'rejected'};
    if(t.selected!==recipe)return {...base,state:'shadowed'};
    if(!t.returned.length)return {...base,state:'no-output'};
    if(t.tagged)return {...base,state:'tagged'};
    return {...base,...exposure(book,{item,required,returned:t.returned})};
  }));
}
module.exports={targets,script,result,reconcile};
if(require.main===module){
  const [mode,file,...extra]=process.argv.slice(2);
  assert(file&&!extra.length&&['--emit','--read'].includes(mode),'--emit NEW_FILE.js | --read latest.log');
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(),{flag:'wx'});
  }else{
    const report=result(fs.readFileSync(file,'utf8'));
    const {offers,prices}=require('./circular.cjs'),src=require('./economy.cjs').sources();
    const stock=offers(src);
    report.channels=require('./cross-market.cjs').scan(report);
    if(report.channels.alerts.length)report.needsReview=true;
    report.assessment=reconcile(report,prices(src,stock));
    report.recovery=require('./recovery.cjs').review(report,src,stock,assemble());
    // The pinned pack previously returned six scaffolds and a tank. A silent cache is not proof.
    if(report.recovery.missing.length || report.recovery.violations.length)report.needsReview=true;
    console.log(JSON.stringify(report,null,2));
    if(report.needsReview)process.exitCode=2;
  }
}
