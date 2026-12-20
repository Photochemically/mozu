'use strict';
// 1.20.1 joined + Forge 47.4.10 + Create 6.0.8 + Apotheosis 7.4.8 + WDA 2.1.58.
// Verify the access paths on disk. Never read a save, start Minecraft or invoke a mod.
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {archive,readNbt}=require('../audit-lib.cjs');
const {inspect,forgeDefault}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {ordered}=require('../pumpkin-review/verify-pumpkin-paths.cjs');

const OUT=path.join(__dirname,'results.json');
const BRIDGE=path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge');
const mods=process.env.MOZU_MODS||'C:/mods';
const pins={
  vanilla:'fc29f5048dbe3ca6e4c7440a62329e83eedd8c53abf2eb1a4b4090249f1b90de',
  forge:'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f',
  create:'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  apo:'5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da',
  wda:'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90'
};
const files={
  vanilla:process.env.MOZU_MC_SRG_JAR||path.join(__dirname,'../gradle-cache/caches/forge_gradle/mcp_repo/net/minecraft/joined/1.20.1-20230612.114412/joined-1.20.1-20230612.114412-srg.jar'),
  forge:process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg'),
  create:process.env.MOZU_CREATE_JAR||path.join(mods,'create-1.20.1-6.0.8.jar'),
  apo:process.env.MOZU_APO_JAR||path.join(mods,'Apotheosis-1.20.1-7.4.8.jar'),
  wda:process.env.MOZU_WDA_JAR||path.join(mods,'DungeonsArise-1.20.x-2.1.58-release.jar')
};
function pinned(key,file=files[key]){
  assert.ok(fs.existsSync(file),'Missing '+key+' fixture');
  const jar=archive(file);
  assert.equal(jar.sha256,pins[key],key+' fixture drift');
  return jar;
}
const block='net.minecraft.world.level.block.', entity=block+'entity.';
const MC={
  chest:entity+'RandomizableContainerBlockEntity', chestEntity:entity+'ChestBlockEntity',
  barrel:entity+'BarrelBlockEntity', hopper:entity+'HopperBlockEntity',
  chestBlock:block+'ChestBlock', barrelBlock:block+'BarrelBlock',
  combiner:block+'ChestBlock$1', menu:block+'ChestBlock$2$1',
  pair:'net.minecraft.world.CompoundContainer', drop:'net.minecraft.world.Containers',
  comparator:block+'ComparatorBlock', state:block+'state.BlockBehaviour$BlockStateBase',
  signal:'net.minecraft.world.inventory.AbstractContainerMenu', table:'net.minecraft.world.level.storage.loot.LootTable'
};
const FORGE={...MC,base:entity+'BaseContainerBlockEntity',hooks:'net.minecraftforge.items.VanillaInventoryCodeHooks',
  wrapper:'net.minecraftforge.items.wrapper.InvWrapper'};
const create='com.simibubi.create.',arm=create+'content.kinetics.mechanicalArm.';
const CREATE={arm:arm+'ArmBlockEntity',point:arm+'ArmInteractionPoint',
  chute:create+'content.logistics.chute.ChuteBlockEntity',funnel:create+'content.logistics.funnel.FunnelBlockEntity',
  manipulation:create+'foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour',
  helper:create+'foundation.item.ItemHelper'};
const loot='dev.shadowsoffire.apotheosis.adventure.loot.';
const APO={gem:loot+'GemLootModifier',player:loot+'GemLootPoolEntry'};

function inspectClasses(key,classes){
  pinned(key);
  const api=inspect(files[key],Object.values(classes));
  return (name,method)=>api.code(classes[name],method);
}
// Require the exact instruction immediately before an invocation, not just any null/flag in the method.
function preceding(lines,call,pattern,n=1) {
  const hits=lines.flatMap((line,i)=>line.includes(call)?[i]:[]);
  assert.equal(hits.length,n,call);
  for(const i of hits)assert.match(lines[i-1],pattern,call);
}
function verifyVanilla(key) {
  pinned(key);
  const api=inspect(files[key],Object.values(MC)),code=(k,m)=>api.code(MC[k],m);
  const javap=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const hierarchy=execFileSync(javap,['-p','-classpath',files[key],MC.barrel,MC.chestEntity],{encoding:'utf8'});
  for(const name of [MC.chestEntity,MC.barrel]) {
    assert(hierarchy.includes(name+' extends '+MC.chest));
    api.definesNone(name,/^(m_7983_|m_8020_|m_7407_|m_8016_|m_6836_|m_59640_|m_7208_)$/);
    const size=api.code(name,'m_6643_');
    assert.equal(size.length,2);
    ordered(size,/bipush\s+27$/,'ireturn');
  }
  const unpack=code('chest','m_59640_');
  preceding(unpack,'putfield',/aconst_null$/);
  ordered(unpack,'getfield','f_58857_','LootDataManager.m_278676_','aconst_null',/putfield.*f_59605_/,
    'LootContextParams.f_81460_',/ifnull\s+109$/,'Player.m_36336_','LootParams$Builder.m_287239_',
    'LootContextParams.f_81455_',/109:\s+aload_2/,'LootContextParamSets.f_81411_','f_59606_','LootTable.m_287188_');
  const accessors={m_7983_:'isEmpty',m_8020_:'getItem',m_7407_:'removeItem',m_8016_:'removeItemNoUpdate',m_6836_:'setItem'};
  for(const m of Object.keys(accessors))preceding(code('chest',m),'m_59640_',/aconst_null$/);
  assert.equal(api.count(MC.chest,'m_6211_','m_59640_'),0);
  preceding(code('chest','m_7208_'),'m_59640_',/Inventory\.f_35978_/);
  ordered(code('combiner','m_6959_'),'CompoundContainer','CompoundContainer."<init>"');
  const menu=code('menu','m_7208_');
  preceding(menu,'ChestBlockEntity.m_59640_',/Inventory\.f_35978_/,2);
  ordered(menu,'ChestBlockEntity.m_7525_','ChestBlockEntity.m_7525_',key==='vanilla'?'f_51612_':'val$p_51604_','ChestBlockEntity.m_59640_',
    key==='vanilla'?'f_51613_':'val$p_51605_','ChestBlockEntity.m_59640_','ChestMenu.m_39246_');
  ordered(code('pair','m_8020_'),'Container.m_6643_','if_icmplt','f_18911_','isub','Container.m_8020_','areturn','f_18910_','Container.m_8020_');
  ordered(code('pair','m_7983_'),'Container.m_7983_','ifeq','Container.m_7983_');
  ordered(code('pair','m_6643_'),'Container.m_6643_','Container.m_6643_','iadd');
  ordered(code('comparator','m_7312_'),'BlockState.m_60807_','BlockState.m_60674_');
  ordered(code('state','m_60674_'),'Block.m_6782_');
  ordered(code('chestBlock','m_6782_'),'m_51511_','AbstractContainerMenu.m_38938_');
  ordered(code('barrelBlock','m_6782_'),'AbstractContainerMenu.m_38918_');
  ordered(code('signal','m_38918_'),'m_38938_');
  ordered(code('signal','m_38938_'),'Container.m_6643_','Container.m_8020_','goto');
  for(const k of ['chestBlock','barrelBlock'])ordered(code(k,'m_6810_'),'Level.m_7702_','Containers.m_19002_');
  ordered(code('drop','m_19002_'),'m_18986_');
  ordered(code('drop','m_18986_'),'Container.m_6643_','Container.m_8020_','m_18992_');
  assert.equal(api.count(MC.drop,'m_18986_','m_8016_'),0);
  ordered(code('hopper','m_155552_'),'m_155596_','m_59397_','IntStream.anyMatch');
  ordered(code('hopper','m_59354_'),'Container.m_8020_','Container.m_7407_');
  return {accessors,menuCalls:api.count(MC.menu,'m_7208_','ChestBlockEntity.m_59640_'),
    dropsVia:'Containers.m_19002_ → m_18986_ → Container.m_8020_',signal:'AbstractContainerMenu.m_38938_ → Container.m_8020_'};
}

function verifyForge(code=inspectClasses('forge',FORGE)) {
  ordered(code('table','m_230922_'),'getLootTableId','ForgeHooks.modifyLoot');
  ordered(code('table','m_230919_'),'Container.m_6643_','Container.m_8020_');
  ordered(code('table','m_287188_'),'m_230922_','m_230919_','List.size','m_230924_','Logger.warn',
    /\breturn$/,'Container.m_6836_',/\breturn$/);
  for(const k of ['base','chestEntity'])ordered(code(k,'getCapability'),'ForgeCapabilities.ITEM_HANDLER','areturn');
  ordered(code('base','createUnSidedHandler'),'InvWrapper."<init>"');
  ordered(code('chestEntity','createHandler'),'ChestBlock.m_51511_','InvWrapper."<init>"');
  ordered(code('chestBlock','m_51511_'),'m_5641_','DoubleBlockCombiner$NeighborCombineResult.m_5649_');
  ordered(code('hopper','m_155552_'),'VanillaInventoryCodeHooks.extractHook','ifnull','ireturn','m_155596_');
  ordered(code('hooks','extractHook'),'getItemHandler','Optional.map','Optional.orElse');
  ordered(code('hooks','getItemHandler'),'BlockEntity.getCapability');
  ordered(code('hooks','lambda$extractHook$0'),'IItemHandler.getSlots','iconst_1','iconst_1','IItemHandler.extractItem',
    'iconst_1','iconst_0','IItemHandler.extractItem');
  for(const [method,call] of Object.entries({getSlots:'m_6643_',getSlotLimit:'m_6893_',getStackInSlot:'m_8020_'})) {
    const lines=code('wrapper',method);
    ordered(lines,'getInv','Container.'+call);
    assert.equal(lines.filter(l=>l.includes('Container.')).length,1);
  }
  ordered(code('wrapper','extractItem'),'iload_2','ifne','areturn','Container.m_8020_','iload_3','ifeq',
    'ItemStack.m_41777_','areturn','Container.m_7407_');
  ordered(code('wrapper','insertItem'),'ItemStack.m_41619_','areturn','Container.m_8020_','iload_3','Container.m_6836_');
  return {handler:'InvWrapper',simulateReadsBeforeRemoval:true,zeroAmountReads:false,
    hopper:'VanillaInventoryCodeHooks.extractHook → IItemHandler.extractItem',fillExits:['overflow','normal']};
}

function verifyCreate(code=inspectClasses('create',CREATE)) {
  ordered(code('point','getHandler'),'ForgeCapabilities.ITEM_HANDLER','BlockEntity.getCapability');
  preceding(code('arm','getDistributableAmount'),'ArmInteractionPoint.extract',/iconst_1$/);
  preceding(code('arm','collectItem'),'ArmInteractionPoint.extract',/iconst_0$/);
  // inspect groups overloads by name. Verify each edge locally, without chaining across overloads.
  const point=code('point','extract');
  preceding(point,'IItemHandler.extractItem',/iload_3$/);
  ordered(point,/bipush\s+64$/,'iload_2',/Method extract:\(IIZ\)/);
  ordered(code('point','getSlotCount'),'IItemHandler.getSlots');
  for(const name of ['activateExtractor','activateExtractingBeltFunnel'])
    ordered(code('funnel',name),'InvManipulationBehaviour.extract');
  ordered(code('manipulation','extract'),'Field simulateNext:','iconst_1','ItemHelper.extract','iconst_0','ItemHelper.extract');
  ordered(code('chute','handleInput'),'iconst_1','ItemHelper.extract','iconst_0','ItemHelper.extract');
  const helper=code('helper','extract');
  const reads=helper.flatMap((v,i)=>v.includes('IItemHandler.getStackInSlot')?[i]:[]);
  assert.equal(reads.length,2);
  reads.forEach((i,n)=>ordered(helper.slice(i,reads[n+1]),'IItemHandler.getStackInSlot','iconst_1','IItemHandler.extractItem'));
  return {armProbe:'getDistributableAmount → extract(slot,true)',armTake:'collectItem → extract(slot,amount,false)',
    funnel:'InvManipulationBehaviour.extract',chute:'handleInput',shared:'ItemHelper.extract → getStackInSlot'};
}

function verifyGemModifier(code=inspectClasses('apo',APO)) {
  const lines=code('gem','doApply');
  ordered(lines,'getQueriedLootTableId','chance:','ifgt','GemLootPoolEntry.findPlayer',/ifnonnull\s+80$/,
    'aload_1',/79:\s+areturn$/,/80:\s+aload_2/,'LootContext.m_78945_','createRandomGemStack','ObjectArrayList.add');
  const fields=['f_81455_','f_81459_','f_81458_','f_81456_'];
  ordered(code('player','findPlayer'),...fields.map(f=>'LootContextParams.'+f),'aconst_null','areturn');
  return {playerFields:fields,returnsOnNoPlayer:true,scope:'GemLootModifier.doApply'};
}

function readSource(file){return fs.readFileSync(path.join(BRIDGE,file),'utf8');}
function injectionPoints(read=readSource) {
  function check(file,...sequence) {
    const src=read(file+'.java').replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
    let cursor=0;
    for(const pattern of sequence){
      const index=src.indexOf(pattern,cursor);
      assert(index>=0,file+' missing or reordered '+pattern);
      cursor=index+pattern.length;
    }
  }
  check('mixin/TechSupplyFillMixin','@Mixin(LootTable.class)','"m_287188_"',
    'target="Ljava/util/List;size()I",ordinal=0','GemFill.before(container,(LootTable)(Object)this,seed,context,generated);',
    '"m_287188_"','@At("RETURN")','require=2','GemFill.after(container,context);','TechSupplyPilot.afterFill(container,(LootTable)(Object)this);');
  check('mixin/GemAppendMixin','@Pseudo','adventure.loot.GemLootModifier','method="doApply"',
    'ObjectArrayList;add(Ljava/lang/Object;)Z','shift=At.Shift.AFTER','GemFill.appended(ctx,loot.get(loot.size()-1))');
  check('mixin/GemScopeMixin','@Mixin(LootContext.class)','implementsGemFill.Scope','@UniqueprivateGemFillexpedition$gem;');
  const w='content/wda/';
  check(w+'IslandPlacementRegion','target.setBlock(','Blocks.CHEST','Blocks.BARREL','supplies.placed(pos)');
  check(w+'WdaBuildJob','region.observeContainers(supplies,lootRepair)','lootRepair.index(chunk,portal.id())',
    'supplies.index(chunk)','supplies.finish(world)');
  check(w+'TechSupplyPilot','gemSites.computeIfAbsent(','ChunkPos.asLong(pos)','add(pos.immutable())','voidindex(LevelChunkchunk)',
    'gemSites.remove(chunk.getPos().toLong())','for(varpos:positions)','saved.getString("LootTable")','gems.stamp(',
    'GemFill.ledger(level).register(gems)','voidafterFill(','saved.contains("LootTable")','level.getBlockEntity(pos)!=box');
  check(w+'GemFill','voidbefore(','instanceofRandomizableContainerBlockEntity','!level.getServer().isSameThread()',
    '!TechSupplies.DIMENSION.equals(','!level.hasChunkAt(pos)||level.getBlockEntity(pos)!=box',
    'if(saved.contains("LootTable")||!source.hasUUID("Portal"))return;','GemLedger.marker(data,site,portal)',
    'cost=roll==null?0:', 'ledger(level).open(portal,site,seed,owner,cost)','remove(GemLedger.MARK)',
    'if(claim.settlesGoods())','if(roll==null)','newGoodsFill(container,generated,claim)',
    'voidafter(','roll.goods.actual(box)','claim.finish(slot>=0,actual)');
  check(w+'GemLedger','entries.putIfAbsent(newPosition(site)','a.entries.get(newPosition(site))',
    '!e.table.equals(site.table())','e.seed!=seed','if(e.used)','Decision.REPLAY','e.used=true');
  check(w+'GoodsFill','BuildingBudget.restricted(','claim.hold(rows,blocked)','generated.add(gold)',
    'box.getItem(i).isEmpty()','vacant.set(i)','vacant.nextSetBit(0)','ItemStack::isSameItemSameTags');
  return {fill:'LootTable.m_287188_',before:'List.size ordinal 0',after:'both RETURN',
    appender:'GemLootModifier.doApply after ObjectArrayList.add',scope:'LootContext',
    owner:'portal + pocket + position + table + seed',consumption:'first verified fill including null player'};
}

function collectPairs(template,halves) {
  const steps={north:[1,0],east:[0,1],south:[-1,0],west:[0,-1]};
  const right=new Map();
  for(const h of halves)if(h.side==='right')right.set(h.pos.join(','),h);
  const pairs=[];
  for(const h of halves)if(h.side==='left') {
    const [x,y,z]=h.pos,[dx,dz]=steps[h.facing];
    const key=[x+dx,y,z+dz].join(','),peer=right.get(key);
    assert(peer && peer.facing===h.facing,'incomplete pair in '+template);
    right.delete(key);
    pairs.push({template,left:h.pos,right:peer.pos,leftTable:h.table,rightTable:peer.table});
  }
  assert.equal(pairs.length*2,halves.length,'unpaired half in '+template);
  return pairs;
}
function verifyTemplates() {
  const wda=pinned('wda'),out={};
  const rates=require('../bridge/src/main/resources/b4/settlement-v1.json').tables;
  for(const key of ['bandit_towers','shiraz_palace']){
    const folder='data/dungeons_arise/structures/'+key+'/';
    const names=wda.names.filter(n=>n.startsWith(folder)&&n.endsWith('.nbt')).sort();
    const info={templates:names.length,barrels:0,singles:0,withoutTable:0,legacy:0,pairs:[],mixed:0};
    for(const path of names) {
      const template=readNbt(wda.read(path)),halves=[];
      for(const block of template.blocks) {
        const state=template.palette[block.state];
        if(!['minecraft:chest','minecraft:barrel'].includes(state.Name))continue;
        const table=block.nbt?.LootTable;
        if(!table)info.withoutTable++;
        else if(!rates[table]) {
          assert(key==='bandit_towers' && /^dungeons_arise:chests\/desert_city_(small|medium|big)$/.test(table));
          info.legacy++;
        }
        if(state.Name==='minecraft:barrel')info.barrels++;
        else if(state.Properties.type==='single')info.singles++;
        else {
          assert(rates[table],'unrecognised half table');
          halves.push({pos:block.pos,side:state.Properties.type,facing:state.Properties.facing,table});
        }
      }
      info.pairs.push(...collectPairs(path.slice(folder.length),halves));
    }
    info.mixed=info.pairs.filter(pair=>pair.leftTable!==pair.rightTable).length;
    out[key]=info;
  }
  return out;
}

function accessMatrix() {
  // Conditions for an intact unrolled container. These are observed bytecode branches, not in-world counts.
  return [
    ['player','通过开箱检查进入菜单','player','单箱或桶，各一次'],
    ['double','两半均可打开时创建双箱菜单','player','分别尝试两半，已开的一半不重抽'],
    ['capacity','getContainerSize / InvWrapper.getSlots、getSlotLimit','none','只查容量'],
    ['zero','InvWrapper.extractItem 数量零','none','读取前返回'],
    ['read','isEmpty / getItem / getStackInSlot','null','按槽路由，双箱 isEmpty 可短路'],
    ['simulate','InvWrapper 模拟提取正数，或模拟插入非空栈','null','读取可先填箱，模拟不搬货'],
    ['hopper','Forge 漏斗探测来源，或回退至容器读槽','null','按需访问，不保证读遍两半'],
    ['comparator','比较器实际取得容器并读信号','null','组合库存按槽遍历'],
    ['break','替换成不同方块时进入原容器撒落路径','null','按被移除位置读取，不推定另一半'],
    ['create','机械臂、漏斗、溜槽触及标准 InvWrapper 的内容','null','仅已核对的处理器分支']
  ].map(([id,condition,context,scope])=>({id,condition,context,scope}));
}

function main({write=false}={}) {
  const vanilla=verifyVanilla('vanilla');
  assert.deepEqual(verifyVanilla('forge'),vanilla);
  const result={
    schema:2,date:'2026-12-20',base:'9267e43',settlement:'54d2f70',sha256:pins,
    vanilla,forge:verifyForge(),create:verifyCreate(),gem:verifyGemModifier(),
    bridge:injectionPoints(),templates:verifyTemplates(),accessMatrix:accessMatrix(),
    risks:['模拟读槽可能触发无玩家填充，玩家后开不补抽','混表双箱须按坐标分别结算，不能按菜单合并',
      '来源不符时回退原生，不保证物资计入试点','跨文件异常保存和第三方改写需合测']
  };
  if(write)fs.writeFileSync(OUT,JSON.stringify(result,null,2)+'\n');
  return result;
}
module.exports={files,pinned,inspectClasses,FORGE,CREATE,APO,verifyVanilla,verifyForge,verifyCreate,verifyGemModifier,
  readSource,injectionPoints,collectPairs,accessMatrix,main};
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const result=main({write:!!args.length});
  if(!args.length)assert.deepEqual(result,JSON.parse(fs.readFileSync(OUT,'utf8')),'Access audit drift');
  console.log(args.length?'Wrote results.json':'Verified B4 first-fill access paths');
}
