'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {assemble} = require('./build.cjs');
const config = require('./config.json');
const {originals,audit} = require('./materials.cjs');
const src=originals(), built=assemble(), report=audit(src,built);
const optional=['industrial_alloys','gear_alloys','wire_weaving','slate_processing','dark_lining','hemp_grip'];
function rejects(edit) {
  const a=assemble();
  edit(a.recipes,a.materials);
  assert.throws(()=>audit(src,a),{name:'AssertionError'});
}
test('all ten new routes have live source contracts, no registrations, rewards or old data changed',()=>{
  const before=require('../../outputs/联动试用版-v0.2.2/文件清单.json');
  const hash=s=>require('node:crypto').createHash('sha256').update(s).digest('hex');
  for(const row of before.files){
    const now=built.files.get(row.path);
    assert(now,row.path);
    if(row.path.startsWith('kubejs/data/'))assert.equal(hash(now.content),row.sha256,row.path);
  }
  const legacy=Object.fromEntries(["career_orders","milestone_choices","workshop_assembly","woven_transport","rose_tip","sturdy_lining","workshop_demand","workshop_recovery","sigil_workshop","electrum_binding","enduring_lining","sigil_coating","sheet_finishing","advanced_metallurgy","industrial_kits","powder_finishing","affix_salvage","affix_grading","industrial_service","reclaimed_orders","site_recovery","rift_metallurgy","ether_industry","otherworld_parts","scrap_components","scrap_sheets","socket_workshop","thread_press","field_barter","wire_recovery","scrap_parts","woven_shortcut","industrial_returns","arcane_tempering","master_outfits","master_books","relic_workshop","armor_sets","gear_specialties","limbo_trial","relic_forging","master_materials","advanced_crafting","precision_finishing"].map(id=>[id,false]));
  const old=assemble({...config,modules:{...config.modules,...legacy,...Object.fromEntries(optional.map(id=>[id,false]))}});
  const previous=assemble({...config,modules:{...config.modules,...legacy}});
  assert.deepEqual(built.items,old.items);
  assert.equal(old.jeiInfo.size,14);
  assert.equal(old.book.pages.length,35);
  assert.equal(Object.keys(report.recipes).length,10);
  assert.deepEqual(Object.keys(previous.recipes).filter(k=>!old.recipes[k]).sort(),Object.keys(report.recipes).sort());
  assert.deepEqual(Object.keys(previous.materials).filter(k=>!old.materials[k]).sort(),['dark_plate','hemp_fabric']);
  for(const [file,row] of old.files)if(file.startsWith('kubejs/data/'))assert.deepEqual(row,built.files.get(file));
});
test('all independent switches remove their own recipes, equipment, guide, tooltips and JEI notes',()=>{
  for(const id of optional){
    const a=assemble({...config,modules:{...config.modules,[id]:false}});
    const m=built.modules.find(x=>x.id===id);
    for(const key of Object.keys(m.recipes||{}))assert(!a.recipes[key]);
    for(const key of Object.keys(m.materials||{}))assert(!a.materials[key]);
    for(const key of Object.keys(m.jeiInfo))assert(!a.jeiInfo.has(key));
    for(const page of m.guidePages)assert(!a.book.pages.map(require('./guide.cjs').content).includes(page));
    for(const [item,rows] of Object.entries(m.tooltips))
      for(const line of rows)assert(!a.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes(line),item);
    for(const output of a.files.values())assert(!output.modules.includes(id));
  }
});
test('Create and IE share sheet inputs, SG consumes the intended metals without merging alloys',()=>{
  for(const metal of ['iron','gold','copper'])assert.equal(report.tags['forge:plates/'+metal].length,2);
  for(const [key,values] of Object.entries(report.tags)){
    if(key.startsWith('forge:ingots/')){
      assert.equal(values.length,1);
      const name=key.split('/')[1];
      const expected=['iron','copper','gold'].includes(name)?'minecraft:'+name+'_ingot':
        ['brass','zinc'].includes(name)?'create:'+name+'_ingot':
        name.includes('_')?'silentgear:'+name+'_ingot':'immersiveengineering:ingot_'+name;
      assert.deepEqual(values,[expected]);
    }
  }
  assert.deepEqual(report.tags['forge:ender_pearls'],['minecraft:ender_pearl']);
  assert.deepEqual(report.tags['forge:rods/blaze'],['minecraft:blaze_rod']);
  rejects(r=>r.electrum_mixing.ingredients[1].tag='forge:ingots/azure_silver');
  rejects(r=>r.constantan_mixing.results[0].count++);
  rejects(r=>delete r.electrum_mixing.heatRequirement);
});
test('a drift in the original cost or an accidentally duplicated native route stops the review',()=>{
  const target='data/immersiveengineering/recipes/alloysmelter/constantan.json';
  assert.throws(()=>audit({...src,read:k=>k===target?{...src.read(k),input1:{tag:'forge:ingots/gold'}}:src.read(k)},built));
  const data=new Map(src.data);
  data.set('data/create/recipes/collision.json',JSON.stringify(built.recipes.crimson_steel_mixing));
  assert.throws(()=>audit({...src,data},built),/duplicate native process/);
});
test('the arc furnace needs four in the input stack, two in one additive stack and the catalyst',()=>{
  for(const name of ['azure_electrum','crimson_steel']){
    const key=name+'_arc';
    assert.equal(report.recipes[key].inputs.length,7);
    assert.deepEqual(report.recipes[key],report.recipes[name+'_mixing']);
    rejects(r=>r[key].input.count--);
    rejects(r=>r[key].additives.pop());
    rejects(r=>{const a=r[key].additives;a.splice(0,1,a[0].base_ingredient,a[0].base_ingredient);});
    rejects(r=>r[key].energy=0);
    rejects(r=>r[key].results[0].chance=0.5);
    rejects(r=>r[name+'_mixing'].ingredients.splice(1,1));
  }
});
test('pinned IE serializer and machine both read sized amounts, not just the JEI view',()=>{
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith('ImmersiveEngineering-')));
  const base='blusunrize.immersiveengineering.common.';
  const code=execFileSync(exe,['-classpath',jar,'-p','-c',base+'crafting.IngredientWithSizeSerializer',
    base+'crafting.serializers.ArcFurnaceRecipeSerializer',base+'blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic'],
    {encoding:'utf8',maxBuffer:4e6});
  assert(code.includes('String base_ingredient')&&code.includes('String count'));
  assert.match(code,/String input[^]*IngredientWithSize\.deserialize[^]*String additives[^]*IngredientWithSize\.deserialize/);
  assert.match(code,/getConsumedAdditives[^]*IngredientWithSize\.getCount[^]*\.setInputAmounts/);
});
test('single fibre route spends a full wire and half the batch weaving time',()=>{
  assert.deepEqual(report.recipes.steelwoven_wire_mixing,report.recipes.steelwoven_wire_weaving);
  rejects(r=>r.steelwoven_wire_weaving.weavingtime=1);
  rejects(r=>r.steelwoven_wire_mixing.ingredients.pop());
  rejects(r=>r.steelwoven_wire_weaving.result.count=2);
  rejects(r=>r.steelwoven_fiber_mixing.ingredients[2].tag='forge:wires/steel');
});
test('slate still needs the adventure module and dust, and a plate still needs four hides and five ingots',()=>{
  const plate=report.recipes.dark_plate_compacting.inputs,slate=report.recipes.fused_slate_compacting;
  assert.equal(plate.filter(x=>x.endsWith(':monster_skin')).length,4);
  assert.equal(plate.filter(x=>x.endsWith(':dark_metal_ingot')).length,5);
  assert.equal(slate.outputs.length,8);
  rejects(r=>delete r.fused_slate_compacting.conditions);
  rejects(r=>r.fused_slate_compacting.ingredients.pop());
  rejects(r=>r.dark_plate_compacting.ingredients.pop());
});
test('fabric and plate stay part-specific, existing stats retain their advantages',()=>{
  rejects((r,m)=>m.hemp_fabric.stats.main={});
  rejects((r,m)=>m.dark_plate.stats.lining.knockback_resistance.add=0.15);
  rejects((r,m)=>m.hemp_fabric.stats.grip.repair_efficiency.mul1=0.3);
});

const {plan,script,result}=require('./material-probe.cjs');
const checks=plan(src);
function simulate(rows,inject){
  const lines=[];
  const materials=new Map(rows.filter(x=>x[0]==='material').map(x=>[x[1],x]));
  const recipes=new Map(rows.filter(x=>x[0]==='recipe'||x[0]==='salvage'||x[0]==='upgrade'||x[0]==='etherium').map(x=>[x[1],x]));
  const classes={
    'net.silentchaos512.gear.api.part.MaterialGrade':{fromStack:s=>({name:()=>inject==='gradeLost'?'NONE':s.grade})},
    'net.minecraftforge.registries.ForgeRegistries':{FLUIDS:{getKey:k=>k}},
    'net.silentchaos512.gear.block.grader.GraderTileEntity':{getCatalystTier:stack=>
      inject==='grade'?5:rows.find(x=>x[0]==='grade'&&x[1]===stack.getItem())[2]},
    'net.minecraft.resources.ResourceLocation':class {constructor(id){this.id=id;}},
    'net.silentchaos512.gear.gear.material.MaterialInstance':{of:mat=>mat,from:s=>({
      getMaterialId:()=>inject==='wrongFinish'?'unknown':s.raw==='silentgear:blaze_gold_ingot'?'silentgear:blaze_gold':materials.get(s.raw)[2],getGrade:()=>({name:()=>s.grade})})},
    'net.silentchaos512.gear.gear.material.MaterialManager':{from:item=>{
      const row=materials.get(item.getItem());
      return {getId:()=>row[2],getPartTypes:()=>({iterator:()=>{
        const types=row[3].slice();
        if(inject==='wrongPart'&&row[2]==='expedition:hemp_fabric')types.push('main');
        return {hasNext:()=>types.length>0,next:()=>({getName:()=>'silentgear:'+types.pop()})};
      }})};
    }}
  };
  const server={registryAccess(){},getRecipeManager:()=>({byKey:key=>{
    const row=recipes.get(key.id);
    const allowed=item=>!row[8] || !item.nbt || inject==='acceptGraded';
    const out={grade:row[8]?.[0],raw:row[2],copy:()=>({...out}),getItem:()=>({equals:id=>id===row[2]}),isEmpty:()=>false,
      getCount:()=>row[3]+Number(inject==='extra'&&row[1].endsWith('_arc'))};
    const bills=(row[6]||[]).map(([id,n])=>({getCount:()=>inject==='wrongBill'?1:n,
      getBaseIngredient:()=>({test:item=>allowed(item)&&item.getItem()===id||(id==='immersiveengineering:nugget_copper'&&
        item.getItem()==='create:copper_nugget'&&inject!=='wrongCopper')})}));
    return {isPresent:()=>row&&!(inject==='missing'&&key.id.endsWith('wire_weaving')),
      get:()=>({getOutputs:()=>({size:()=>1,get:()=>({getStack:()=>out,getMin:()=>row[3],getMax:()=>inject==='salvage'?4:row[4]})}),
        inputs:bills,input:bills[0],getIngredients:()=>row[0]==='etherium'?{
          size:()=>row[4].length,
          get:i=>({isEmpty:()=>row[4][i]===null,test:stack=>Array.isArray(row[4][i])
            ?(inject==='cheapArmor'||row[4][i].slice(0,inject==='noRelic'?1:2).includes(stack.raw))&&(!stack.nbt||inject==='burnGrade')
            :stack.raw===row[4][i]})
        }:row[0]==='upgrade'?{
          size:()=>inject==='shortGrid'?8:9,
          get:i=>({isEmpty:()=>row[4][i]===null,test:stack=>inject==='oldIngredient'||stack.getItem()===row[4][i]})
        }:{get:()=>({test:allowed})},
        getFluidIngredients:()=>({size:()=>1,get:()=>({getRequiredAmount:()=>inject==='wrongAmount'?250:1000,
          getMatchingFluidStacks:()=>({size:()=>1,get:()=>({getFluid:()=>inject==='wrongFluid'?'minecraft:water':'minecraft:lava'})})})}),
        getRollableResults:()=>({size:()=>row[5].length+Number(inject==='bonus'),get:i=>({
          getChance:()=>inject==='chance'&&i===1?0.5:row[5][i][2],
          getStack:()=>({isEmpty:()=>false,getCount:()=>row[5][i][1]+Number(inject==='secondary'&&i===1),
            getItem:()=>({equals:id=>id===row[5][i][0]})})
        })}),
        getResultItem:()=>out,getBaseOutputs:()=>({get:()=>out})})};
  }})};
  const log=s=>lines.push(s);
  require('node:vm').runInNewContext(script(rows),{
    console:{info:log,error:log},Java:{loadClass:id=>classes[id]},PlayerEvents:{loggedIn:f=>f({server})},
    Item:{of:(id,nbt)=>({getItem:()=>id,nbt,isEmpty:()=>false,raw:id,
      grade:inject==='badOrder'?'NONE':nbt?.split('"')[1]})},
    Ingredient:{of:tag=>({test:item=>!(inject==='tag'&&tag==='#forge:wires/steel')})}
  });
  return lines.join('\n');
}
test('the pinned Rhino can revisit material callbacks without a const redeclaration',()=>{
  const source=script(checks);
  const start=source.indexOf('cases.forEach(');
  assert(start>0);
  assert.doesNotMatch(source.slice(start),/\bconst\s+\w+/);
});
test('standalone probe checks primary materials, tags and actual output counts in a simulated server',()=>{
  assert.equal(checks.filter(c=>c[0]==='recipe').length,90);
  assert.equal(checks.filter(c=>c[0]==='material').length,22);
  assert.equal(checks.filter(c=>c[0]==='upgrade').length,4);
  assert.deepEqual(checks.filter(c=>c[0]==='etherium').map(c=>c[4].length),[6,9,9,6]);
  assert.equal(checks.filter(c=>c[0]==='tradeGrade').length,15);
  assert.equal(checks.filter(c=>c[0]==='salvage').length,5);
  assert.equal(checks.filter(c=>c[0]==='grade').length,6);
  assert(!checks.some(c=>c.includes('expedition:mutant_bone')));
  assert(![...built.files.values()].some(row=>row.content.includes('MOZU_MATERIAL_')));
  assert.equal(result(simulate(checks),checks).checked,checks.length);
});
test('probe result cannot reuse an earlier pass after missing recipe, drift, wrong slot or incomplete login',()=>{
  const ok=simulate(checks);
  for(const fault of ['missing','tag','extra','wrongPart','grade','salvage','secondary','bonus','chance','wrongBill','wrongCopper','wrongAmount','wrongFluid','gradeLost','acceptGraded','wrongFinish','shortGrid','oldIngredient','badOrder','cheapArmor','noRelic','burnGrade']){
    const next=simulate(checks,fault);
    assert.throws(()=>result(ok+'\n'+next,checks),/unresolved checks/);
  }
  assert.throws(()=>result(ok+'\n'+ok.split('\n')[0],checks),/no completed/);
  assert.throws(()=>result(ok,checks.slice(0,-1)),/no completed/);
});
