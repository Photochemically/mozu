'use strict';
// The offline archive tests also rebuild older manifests with the current generator.
exports.active=({version,modules})=>!!modules.quiet_progress && !/^0\.\d{1,2}\./.test(version);

exports.script=(reference,rations,version,limbo)=>{
  const pages=[
    '无名者的笔记\n\n'+(version==='0.100.0'?
      '我来时，城中还有人点灯。如今灯下只剩门。\n\n带些食物和火把。要走就走，无须登记。':
      '城里一扇扇窗都黑了。最后一盏，在空街，或在旧遗迹旁。\n\n夜里站进窗下影圈，主手持火把，蹲下对空右键。\n\n不想答应就走。'),
    '深海\n\n有人听见神殿的石墙里有心跳。击败一位远古守卫者，水下主手持海洋之心，蹲下对空使用，借潮疾泳。'+(rations?'\n\n此后吃潜潮莓果，也能看清海底。':''),
    '灰烬\n\n凋灵死后，灰落进每一座炉子。着火时主手持下界之星，蹲下对空使用，便能灭火。'+(rations?'\n\n此后余烬蜜果能短暂护住血肉。':'')+'\n\n海与灰，先往哪边都行。',
    '天尽头\n\n龙死以后，去末地外岛。留意那些头顶有名字的长影。它们会在受伤后消失片刻。\n\n拾到的遗物，握在主手，对空使用。',
    '另一边\n\n边狱有人点名。若它叫到你，别让同伴独自应答。\n\n用 /mozu boss 看这个世界发生过的变化。',
    '留在桌上的纸条\n\n/mozu 看首领和工坊。\n\n需要旧工具时，输入 /mozu tools。\n\n书、铜锭再加一张纸，可抄录完整手册。'
  ];
  if(!/^0\.10[01]\./.test(version)){
    pages[1]='深海\n\n神殿里的心跳停了。海水深处，金光一节节向上浮。穿过三道水门，尽头的白光会替后来者留一口气。\n\n水下持海洋之心，蹲下对空使用可疾泳。'+(rations?'\n潜潮莓果也能看清海底。':'');
    pages[2]='灰烬\n\n凋灵死后，灰中有路。去下界的要塞或灵魂沙峡谷，循金柱过灰渡。尽头的白光能灭火。\n\n着火时持下界之星，蹲下对空使用。'+(rations?'\n余烬蜜果能短暂护身。':'');
    pages[3]='天尽头\n\n龙死后，外岛还有残照。脚下起了紫框，就让开，或迎面举盾。它隐去后，留心第二重红影。\n\n握住余响对空使用。下坠时蹲下使用，可收住横移。';
  }
  if(!/^0\.10[012]\./.test(version)){
    pages[1]='深海\n\n神殿里，光束盯住你时，躲到墙后。听见高音，也可蓄足力近身重击。\n\n胜后穿过三道水门，替后来者留一口气。水下持海洋之心蹲用可疾泳。'+(rations?'\n潜潮莓果能明目。':'');
    pages[2]='灰烬\n\n凋灵盯住你时，也有那声高音。想换个接法，翻看世界见闻。\n\n胜后去下界要塞或灵魂沙峡谷，过灰渡能灭火。持下界之星蹲用亦可。'+(rations?'\n余烬蜜果能护身。':'');
  }
  if(!/^0\.10[0123]\./.test(version)){
    if(limbo){
      pages[3]='天尽头\n\n龙死后，外岛还有残照。紫框亮起时让开或迎面举盾，别忘了第二重红影。\n\n主手使用余响能缓降。把它换到副手，走上平坦末地石。\n\n脚印里，有一双朝里走。';
      pages[4]='第七声\n\n白门通往边狱。带上书和裂隙珍珠。观察过一异，副手持余响，回门旁听点名。\n\n想回来，双手空着在门旁蹲两秒。迷路就看 /mozu boss。\n\n册上早有你的名字。';
    }else pages[4]='另一边\n\n脚印到了纸边，再没往下走。\n\n用 /mozu boss 看这个世界发生过的变化。';
  }
  if(limbo && !/^0\.10[01234]\./.test(version)){
    pages[4]='第七声\n\n白门通往边狱。带书和裂隙珍珠。看过一异，副手持余响回门旁。双手空着蹲两秒回岛。迷路看 /mozu boss。\n\n点名后，遗址多了把空椅子。主手持余响，副手空着。';
  }
  const notes={title:'无名者的笔记',author:'佚名',generation:0,pages:pages.map(text=>JSON.stringify({text}))};
  return 'const expeditionNotes = '+JSON.stringify(notes,null,2)+';\n'+
    'const expeditionGuideData = '+JSON.stringify(reference,null,2)+';\n'+
    "ServerEvents.recipes(event => {\n"+
    "  event.shapeless(Item.of('minecraft:written_book', expeditionNotes), ['minecraft:book', 'minecraft:copper_ingot']).id('expedition:field_notes');\n"+
    "  event.shapeless(Item.of('minecraft:written_book', expeditionGuideData), ['minecraft:book', 'minecraft:copper_ingot', 'minecraft:paper']).id('expedition:field_guide');\n});\n";
};
