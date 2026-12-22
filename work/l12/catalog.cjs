'use strict';
// Read pinned definitions, not generated worlds. Multiplicity is a reference count.
const assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const manifest=require('../mod-audit/manifest.json');
function audit(){
  const pins=manifest.filter(r=>r.file.startsWith('lostcities-'));assert.equal(pins.length,1);
  const pin=pins[0],file=process.env.MOZU_LOSTCITIES_JAR||path.join(process.env.MOZU_MODS||'C:/mods',pin.file);
  const jar=archive(file);assert.equal(jar.sha256,pin.sha256.toLowerCase());
  const data=jar.names.filter(k=>k.startsWith('data/lostcities/')&&k.endsWith('.json'));
  const defs=key=>new Map(data.filter(k=>k.startsWith('data/lostcities/lostcities/'+key+'/'))
    .map(k=>[k.slice(('data/lostcities/lostcities/'+key+'/').length,-5),JSON.parse(jar.read(k))]));
  const buildings=defs('buildings'),parts=defs('parts'),multi=defs('multibuildings'),palettes=defs('palettes');
  const layout={},large=[],used=new Set();
  let references=0;
  for(const [name,b] of buildings){
    for(const row of [...b.parts,...(b.parts2||[])]){
      const p=parts.get(row.part);
      assert(p,'缺少建筑部件 '+name+' / '+row.part);
      assert(p.xsize===16&&p.zsize===16&&p.slices.length>0,'单区块规划假设失效');
      used.add(row.part);references++;
    }
  }
  for(const name of [...used].sort()) {
    const slices=parts.get(name).slices.length;
    if(slices>6)large.push({name,slices});
  }
  for(const [name,d] of multi){
    assert(Number.isInteger(d.dimx)&&d.dimx>=1&&d.dimx<=16&&Number.isInteger(d.dimz)&&d.dimz>=1&&d.dimz<=16);
    assert.equal(d.dimx,d.buildings.length);
    for(const column of d.buildings){
      assert.equal(column.length,d.dimz);
      for(const child of column)assert(buildings.has(child),name+' 缺少分件 '+child);
    }
    const key=d.dimx+'x'+d.dimz;layout[key]=(layout[key]||0)+1;
  }
  function mention(value){return [...palettes.values()].filter(p=>JSON.stringify(p).includes(value)).length}
  return {file:pin.file,sha256:jar.sha256,buildings:buildings.size,multi:multi.size,layout,parts:parts.size,
    references,distinctUsed:used.size,large,palettes:palettes.size,glassPane:mention('glass_pane'),
    ironBars:mention('iron_bars'),literalVanillaBedFiles:data.filter(k=>/minecraft:(?:[a-z_]+_)?bed\b/.test(jar.read(k).toString())).length,
    runtimeAcceptancePassed:false};
}
module.exports={audit};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
