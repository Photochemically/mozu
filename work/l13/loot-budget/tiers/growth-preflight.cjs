'use strict';
// Read the selected instance. Optional staging is always inside the ignored
// bridge build directory, never inside the game, a save or a release payload.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {assemble}=require('../../../integration/build.cjs');
const id='expedition_steelwoven_fiber',texture='kubejs/assets/expedition/textures/item/steelwoven_fiber.png';
const script='kubejs/startup_scripts/expedition_b4_growth_test.js';
function overlay() {
  const {files}=assemble();
  const source=files.get('kubejs/startup_scripts/expedition_items.js').content.toString();
  const lines=source.split(/\r?\n/).filter(line=>line.includes('event.create("'+id+'")'));
  assert.equal(lines.length,1,'当前配置未唯一注册试验材料');
  const image=files.get(texture).content;
  assert(Buffer.isBuffer(image)&&image.readUInt32BE(16)===16&&image.readUInt32BE(20)===16);
  return new Map([[script,Buffer.from("// Disposable B4 acceptance only. Remove before installing the full integration.\nStartupEvents.registry('item', event => {\n"+lines[0]+"\n});\n")],[texture,image]]);
}
function check(sources,image,kit=overlay()) {
  const lines=sources.flatMap(s=>s.split(/\r?\n/)).filter(line=>line.includes(id));
  const expected=kit.get(script).toString().split('\n').find(line=>line.includes('event.create('));
  const match=image!=null&&kit.get(texture).equals(image);
  const status=lines.length===0&&image==null?'missing':
    lines.length===1&&lines[0].trim()===expected.trim()&&match?'matches':'review';
  return {status,mentions:lines.length,textureMatches:match,runtimeVerified:false};
}
function scan(instance,kit) {
  const scripts=[];
  function visit(dir){
    for(const file of fs.readdirSync(dir,{withFileTypes:true})) {
      const p=path.join(dir,file.name);
      assert(!file.isSymbolicLink(),'请人工确认链接目录');
      if(file.isDirectory())visit(p);
      else if(file.isFile()&&/\.js$/i.test(file.name))scripts.push(fs.readFileSync(p,'utf8'));
    }
  }
  visit(path.join(instance,'kubejs/startup_scripts'));
  const img=path.join(instance,texture);
  const result=check(scripts,fs.existsSync(img)?fs.readFileSync(img):null,kit);
  if(result.status==='missing'&&fs.existsSync(path.join(instance,script)))result.status='review';
  return result;
}
function stage(instance){
  const kit=overlay(),result=scan(instance,kit);
  assert.equal(result.status,'missing','已有注册、贴图或冲突文件，不生成重复补丁');
  const bridge=fs.realpathSync(path.resolve(__dirname,'../../bridge'));
  const parent=path.join(bridge,'build','tmp');
  assert.equal(fs.realpathSync(parent),parent);
  const rel=path.relative(fs.realpathSync(instance),parent);
  assert(path.isAbsolute(rel)||rel==='..'||rel.startsWith('..'+path.sep),'实例目录不能包含暂存区');
  const dir=fs.mkdtempSync(path.join(parent,'growth-overlay-'));
  for(const [file,bytes] of kit) {
    const out=path.join(dir,file);
    fs.mkdirSync(path.dirname(out),{recursive:true});
    fs.writeFileSync(out,bytes,{flag:'wx'});
  }
  assert.equal(scan(dir,kit).status,'matches');
  return {directory:dir,files:[...kit.keys()],installed:false};
}
module.exports={overlay,check,scan};
if(require.main===module) {
  const [instance,flag,...rest]=process.argv.slice(2);
  assert(instance&&!rest.length&&(flag==null||flag==='--stage'),'需要实例目录，可选 --stage');
  const result=flag?stage(instance):scan(instance,overlay());
  console.log(JSON.stringify(result));
  if(!flag&&result.status!=='matches')process.exitCode=2;
}
