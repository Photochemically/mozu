package dev.expedition.exchange;

/** Only display text. Personal observations are still keyed by the original bits. */
final class LimboNotes {
    static final String TITLE="同行簿 · 边狱三异", AUTHOR="后下车的人";

    static String entry(LimboSurvey.Kind kind){
        return switch(kind){
            case MOTH -> "我把灯吹了。还有一点火星，拿指头去捻，捻着一只烫手的肚子。\n\n举灯，再空手站稳。";
            case HART -> "鹿一低头我就跟着低头。试了三回，才晓得铃铛响在我领口里。\n\n低铃伏，高铃起，再伏。";
            case GUEST -> "我特地踏进水里。啪嗒。啪嗒。我只下去一只脚。\n\n背对它。听见翻页就回身平视。";
        };
    }

    static final String KNOCK="叫门的\n\n有人敲门。我摸了半天，摸到一只门闩。长在我这边，横在我的两排牙齿当中。\n\n等它敲完。每响一下，潜行、松开一次。最后站直。";
    static final String FACE="捧脸的\n\n那张脸我认得。左耳冻掉了一小块，是前年冬天的事。想到这儿，我也伸手摸了摸。\n\n等它摘脸。低头看脚，再空出主手，抬头看它来时的方向。";
    static final String LAST="末页\n\n车上很冷。他把手塞进我的衣袋里。我们就这么睡着了。\n\n我下车的时候没叫醒他。\n\n这件衣裳穿了好多年。左边的口袋，到今天我也不敢拆开洗。";

    private LimboNotes(){}
}
