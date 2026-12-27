package dev.expedition.bridge.domain;

import java.util.*;

/** An admin may reopen a failed build, never reset a visited dungeon.
 * A retained draw is safe only with a one-to-one unlanded entry intent. */
public record RecoveryReview(Action action,int held,String reason) {
    public enum Action { HOLD, RETRY, REASSIGN }
    private static RecoveryReview hold(String reason){return new RecoveryReview(Action.HOLD,0,reason);}
    public static RecoveryReview inspect(PortalRecord portal,TravelLedger ledger,Collection<PortalRecord> records){
        if(portal.phase()!=PortalRecord.Phase.FAILED)return hold("仅失败实例需要恢复");
        if(portal.kind()==PortalKind.GOLD)return hold("奖励门不走探索门恢复");
        var dest=portal.destination();
        if(dest==null&&portal.generationAttempts()!=PortalRecord.MAX_GENERATION_ATTEMPTS)
            return hold("不能证明分配前失败");
        if(portal.visits().enteredBefore()||!portal.livingVisitors().isEmpty())
            return hold("已有到达记录或生活空间访客");
        if(!portal.defeatedBosses().isEmpty()||portal.bossDropPermit()!=null||
                portal.pumpkin()!=null&&portal.pumpkin().state()!=PumpkinTrigger.State.ARMED)
            return hold("已有首领、祭坛或奖励进度");
        if(dest!=null){
            if(portal.selection()==null||!portal.selection().content().target().equals(portal.structureId()))
                return hold("已分配实例缺少一致的锁定内容");
            for(var other:records){
                var d=other.destination();
                if(other!=portal&&d!=null&&d.dimension().equals(dest.dimension())&&
                        (dest.nativePocketId()==d.nativePocketId()||dest.bounds().intersects(d.bounds())))
                    return hold("旧空间与其他实例重叠或共用预留");
            }
        }
        var visits=portal.visits().snapshot();
        var anchors=portal.returnAnchors();
        var held=new HashSet<UUID>();
        for(var op:ledger.operations()){
            if(!portal.id().equals(op.portal())){
                if(inside(dest,op.landing())||inside(dest,op.source())||inside(dest,op.anchor()))
                    return hold("其他行程涉及旧空间");
                continue;
            }
            var player=op.player();
            var state=visits.get(player);
            if(!op.route().entering()||!op.belongsTo(portal)||op.landing()!=null||op.releaseAfter()!=0
                    ||op.state()!=TravelOperation.State.PREPARED||op.outcome()!=TravelOperation.Outcome.DESTINATION
                    ||ledger.moving(player)||ledger.hasLanded(player)||!op.anchor().equals(anchors.get(player))
                    ||state!=VisitLedger.Presence.ENTERING&&state!=VisitLedger.Presence.DISCONNECTED||!held.add(player))
                return hold("有传送进行中、既定落点或行程与访客不符");
        }
        if(!held.equals(visits.keySet())||!held.equals(anchors.keySet()))
            return hold("缺少对应的进入意图或返回锚点");
        return new RecoveryReview(dest==null?Action.RETRY:Action.REASSIGN,held.size(),"账本核对通过");
    }
    private static boolean inside(PortalRecord.Destination d,PortalRecord.Site site){
        return d!=null&&site!=null&&d.dimension().equals(site.dimension())
                &&d.bounds().contains(site.x(),site.y(),site.z());
    }
}
