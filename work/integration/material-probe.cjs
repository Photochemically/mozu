'use strict';
// Optional KubeJS server script for an isolated test session. Never installed by build.cjs.
const fs=require('node:fs');
const assert=require('node:assert/strict');
const crypto=require('node:crypto');
const {assemble}=require('./build.cjs');
const {originals,audit}=require('./materials.cjs');

function plan(src=originals()){
  const a=assemble(), proof=audit(src,a), cases=[];
  for(const [name,mat] of Object.entries(a.materials)){
    // A substitute-only rod has no primary ingredient for MaterialManager.from.
    if(mat.crafting_items.main?.item)
      cases.push(['material',mat.crafting_items.main.item,'expedition:'+name,Object.keys(mat.stats).sort()]);
  }
  for(const name of ['brass','electrum','steel','crimson_steel','azure_electrum']){
    const mat=src.read('data/silentgear/silentgear_materials/'+name+'.json');
    cases.push(['material',proof.tags[mat.crafting_items.main.tag][0],'silentgear:'+name,Object.keys(mat.stats).sort()]);
  }
  for(const [tag,items] of Object.entries(proof.tags))for(const item of items)cases.push(['tag',item,tag]);
  for(const [name,r] of Object.entries(a.recipes)){
    if(!['precision_finishing','industrial_alloys','gear_alloys','wire_weaving','slate_processing','dark_lining','workshop_assembly','woven_transport',
      'workshop_recovery','sigil_workshop','sheet_finishing','advanced_metallurgy','industrial_kits','powder_finishing','affix_grading','site_recovery','rift_metallurgy','ether_industry',
      "scrap_components","scrap_sheets","socket_workshop","thread_press","wire_recovery","scrap_parts","woven_shortcut",
      'astral_fiber','steelwoven_fiber','apotheosis_support','resource_processing'].some(id=>
        a.modules.find(m=>m.id===id)?.recipes?.[name]))continue;
    const out=(r.results??[r.result])[0];
    const row=['recipe','expedition:'+name,out.item,out.count??1,r.type];
    if(r.type==='create:crushing')row.push(r.results.map(entry=>[entry.item,entry.count??1,entry.chance??1]));
    if(r.type==='immersiveengineering:blueprint')row[6]=r.inputs.map(i=>[i.base_ingredient?.item??i.item??(i.tag==='forge:ingots/copper'?'minecraft:copper_ingot':null),i.count??1]);
    if(name.startsWith('press_scrap_')||name.startsWith('press_wire_'))row[6]=[[r.input.base_ingredient.item??'immersiveengineering:nugget_copper',r.input.count]];
    if(name==='basin_withdrawal')row[7]=[r.ingredients.at(-1).fluid,r.ingredients.at(-1).amount];
    if(out.nbt?.SGear_Grade){
      const owner=Object.keys(a.materials).find(k=>a.materials[k].crafting_items.main?.item===out.item);
      row[8]=[out.nbt.SGear_Grade,(r.inputs??r.ingredients)[0].item,owner?'expedition:'+owner:null];
    }
    cases.push(row);
  }
  const market=require('./master-materials.cjs');
  for(const id of Object.keys(market.changes)){
    const file=a.files.get('kubejs/'+market.pathFor(id));
    if(!file)continue;
    const recipe=JSON.parse(file.content);
    cases.push(['upgrade','enigmaticlegacy:'+id,recipe.result.item,1,market.grid(recipe),market.changes[id]]);
  }
  for(const path of require('./relic-forging.cjs').paths){
    if(!a.files.has(path))continue;
    const recipe=JSON.parse(a.files.get(path).content);
    // Vanilla trims the empty first or last row before constructing a ShapedRecipe.
    const grid=recipe.pattern.filter(s=>s.trim()).join('').split('').map(c=>c===' '?null:
      c==='Y'?recipe.key.Y.map(k=>k.item):recipe.key.X.item);
    cases.push(['etherium',recipe.result.item,recipe.result.item,1,grid]);
  }
  if(a.files.has(market.materialFile))for(const row of market.stock(a)){
    const owner=Object.keys(a.materials).find(k=>a.materials[k].crafting_items.main?.item===row.material);
    for(const grade of ['C','A','S'])cases.push(['tradeGrade',row.material,
      owner?'expedition:'+owner:'silentgear:blaze_gold',grade]);
  }
  const tiers=['common','uncommon','rare','epic','mythic'];
  if(a.modules.some(m=>m.id==='affix_salvage'))for(const tier of tiers)
    cases.push(['salvage','apotheosis:salvaging/'+tier+'_material','apotheosis:'+tier+'_material',1,tier==='common'?1:2]);
  if(a.modules.some(m=>m.id==='affix_grading')){
    for(const [i,dust] of ['glowing','blazing','glittery'].entries())cases.push(['grade','silentgear:'+dust+'_dust',i+1]);
    for(const [i,tier] of tiers.slice(2).entries())cases.push(['grade','apotheosis:'+tier+'_material',i+2]);
  }
  return cases;
}

// Serialized verbatim. Keep this function compatible with the pinned Rhino.
function inspect(event, cases, stamp){
  console.info('[MOZU_MATERIAL_BEGIN] '+stamp);
  const server=event.server;
  const failures=[];
  // The pinned Rhino re-declares loop-local const bindings on the next iteration.
  cases.forEach(row=>{
    try {
      if(row[0]==='tag'){
        if(!Ingredient.of('#'+row[2]).test(Item.of(row[1])))throw Error('tag '+row[2]);
      }else if(row[0]==='grade'){
        var Grader=Java.loadClass('net.silentchaos512.gear.block.grader.GraderTileEntity');
        var sample=Item.of(row[1]);
        if(sample.isEmpty()||!Ingredient.of('#silentgear:grader_catalysts').test(sample)
            ||Grader.getCatalystTier(sample)!==row[2])throw Error('wrong catalyst tier');
      }else if(row[0]==='tradeGrade'){
        var goods=Item.of(row[1],'{SGear_Grade:"'+row[3]+'"}');
        var resolved=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialInstance').from(goods);
        if(!resolved||String(resolved.getMaterialId())!==row[2]||String(resolved.getGrade().name())!==row[3])
          throw Error('unknown graded order '+row[3]);
      }else if(row[0]==='material'){
        var Manager=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialManager');
        var Instance=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialInstance');
        var mat=Manager.from(Item.of(row[1]));
        if(!mat||String(mat.getId())!==row[2])throw Error('material '+(mat?mat.getId():'missing'));
        var it=mat.getPartTypes(Instance.of(mat)).iterator();
        var parts=[];
        while(it.hasNext())parts.push(String(it.next().getName()));
        if(parts.sort().join(',')!==row[3].map(p=>'silentgear:'+p).join(','))throw Error('parts '+parts);
      }else{
        var RL=Java.loadClass('net.minecraft.resources.ResourceLocation');
        var lookup=server.getRecipeManager().byKey(new RL(row[1]));
        if(!lookup.isPresent())throw Error('missing');
        var recipe=lookup.get();
        if(row[0]==='salvage'){
          var outputs=recipe.getOutputs();
          if(outputs.size()!==1)throw Error('duplicate salvage output');
          var output=outputs.get(0);
          if(output.getMin()!==row[3]||output.getMax()!==row[4]||output.getStack().getCount()!==1||
              !output.getStack().getItem().equals(Item.of(row[2]).getItem()))throw Error('unexpected salvage rule');
          return;
        }
        if(row[0]==='etherium'){
          var inputs=recipe.getIngredients();
          if(inputs.size()!==row[4].length)throw Error('wrong armor shape');
          row[4].forEach((expected,index)=>{
            var cell=inputs.get(index);
            if(expected===null){
              if(!cell.isEmpty())throw Error('blocked armor slot '+index);
            }else if(Array.isArray(expected)){
              if(cell.isEmpty()||cell.test(Item.of('enigmaticlegacy:etherium_ingot')))throw Error('missing armor gate');
              expected.forEach(id=>{
                if(Item.of(id).isEmpty()||!cell.test(Item.of(id))||cell.test(Item.of(id,'{SGear_Grade:"S"}')))
                  throw Error('wrong gate or protected item accepted '+id);
              });
            }else if(!cell.test(Item.of(expected)))throw Error('wrong ingot '+index);
          });
        }else if(row[0]==='upgrade'){
          var grid=recipe.getIngredients();
          if(grid.size()!==9)throw Error('unexpected recipe shape');
          for(var cell=0;cell<9;cell++){
            var part=grid.get(cell), id=row[4][cell], change=row[5][cell];
            if(id===null?!part.isEmpty():part.isEmpty()||Item.of(id).isEmpty()||!part.test(Item.of(id)))
              throw Error('wrong upgrade ingredient '+cell);
            if(change && change[0] && part.test(Item.of(change[0])))throw Error('cheap material still allowed '+cell);
          }
        }else if(row[5]){
          var drops=recipe.getRollableResults();
          if(drops.size()!==row[5].length)throw Error('wrong recovery output count');
          for(let j=0;j<drops.size();j++){
            var entry=drops.get(j), item=entry.getStack(), expected=row[5][j];
            if(item.isEmpty()||!item.getItem().equals(Item.of(expected[0]).getItem())
                ||item.getCount()!==expected[1]||Math.abs(entry.getChance()-expected[2])>0.000001)
              throw Error('wrong recovery output '+j);
          }
        }
        if(row[6]){
          var inputs=row[4]==='immersiveengineering:blueprint'?recipe.inputs:[recipe.input];
          if(inputs.length!==row[6].length)throw Error('wrong size of bill');
          for(let j=0;j<inputs.length;j++){
            var bill=row[6][j];
            if(inputs[j].getCount()!==bill[1]||!inputs[j].getBaseIngredient().test(Item.of(bill[0])))
              throw Error('wrong batch ingredient '+j);
            if((row[1]==='expedition:press_scrap_copper'||row[1]==='expedition:press_wire_copper')&&!inputs[j].getBaseIngredient().test(Item.of('create:copper_nugget')))
              throw Error('other copper rejected');
          }
        }
        if(row[7]){
          var fluids=recipe.getFluidIngredients(), regs=Java.loadClass('net.minecraftforge.registries.ForgeRegistries');
          if(fluids.size()!==1||fluids.get(0).getRequiredAmount()!==row[7][1])throw Error('wrong fluid amount');
          var matches=fluids.get(0).getMatchingFluidStacks();
          if(matches.size()!==1||String(regs.FLUIDS.getKey(matches.get(0).getFluid()))!==row[7][0])throw Error('wrong fluid');
        }
        var stack=row[4]==='immersiveengineering:arc_furnace'?recipe.getBaseOutputs().get(0):
          recipe.getResultItem(server.registryAccess());
        if(!stack||stack.isEmpty()||!stack.getItem().equals(Item.of(row[2]).getItem())||stack.getCount()!==row[3])
          throw Error('unexpected output '+stack);
        if(row[8]){
          var grade=Java.loadClass('net.silentchaos512.gear.api.part.MaterialGrade');
          if(String(grade.fromStack(stack).name())!==row[8][0])throw Error('missing finished grade');
          if(row[8][2]){
            var finish=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialInstance').from(stack.copy());
            if(!finish||String(finish.getMaterialId())!==row[8][2]||String(finish.getGrade().name())!==row[8][0])
              throw Error('graded material not recognized');
          }
          var base=row[4]==='immersiveengineering:blueprint'?recipe.inputs[0].getBaseIngredient():recipe.getIngredients().get(0);
          if(!base.test(Item.of(row[8][1])) || base.test(Item.of(row[8][1],'{SGear_Grade:"S"}')))
            throw Error('finished input NBT policy');
        }
      }
    }catch(err){
      failures.push(row[0]+' '+row[1]+' '+row[2]);
      console.error('[MOZU_MATERIAL_ERROR] '+row[0]+' '+row[1]+' '+err);
    }
  });
  console.info('[MOZU_MATERIAL_RESULT] '+JSON.stringify({stamp:stamp,checked:cases.length,failures:failures}));
}
function stampFor(rows){
  return crypto.createHash('sha256').update(JSON.stringify(rows)).update(inspect.toString().replace(/\r/g,'')).digest('hex').slice(0,16);
}
function script(rows){
  return '// Temporary, read-only. One report per login. Remove after the test.\n'+
    'PlayerEvents.loggedIn(event => {\n  ('+inspect.toString()+')(event, '+
    JSON.stringify(rows)+', "'+stampFor(rows)+'");\n});\n';
}
function result(log,rows){
  const marker='[MOZU_MATERIAL_RESULT] ';
  const recent=log.split(/\r?\n/).filter(l=>l.includes(marker)||l.includes('[MOZU_MATERIAL_BEGIN] ')).slice(-2);
  const [begin,line]=recent;
  assert(begin?.includes('[MOZU_MATERIAL_BEGIN] '+stampFor(rows))&&line?.includes(marker),'no completed material observation');
  const r=JSON.parse(line.slice(line.indexOf(marker)+marker.length));
  assert.equal(r.stamp,stampFor(rows),'different probe version');
  assert.equal(r.checked,rows.length,'incomplete observation');
  assert.deepEqual(r.failures,[],'unresolved checks: '+JSON.stringify(r.failures));
  return r;
}
module.exports={plan,script,result};
if(require.main===module){
  const [mode,file,...rest]=process.argv.slice(2);
  assert(['--emit','--read'].includes(mode)&&file&&!rest.length,'--emit NEW_FILE.js | --read latest.log');
  const rows=plan();
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(rows),{flag:'wx'});
    console.log('Generated '+rows.length+' checks. No installation performed.');
  }else console.log(result(fs.readFileSync(file,'utf8'),rows));
}
