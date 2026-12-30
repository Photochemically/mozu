package dev.expedition.exchange;

/** A receipt is frozen. A separate view can show discoveries made after that receipt. */
enum TravelView {
    NOW("now","途中见闻"),LAST("last","收队时"),LATER("later","收队后补记");
    final String path,label;
    TravelView(String path,String label){this.path=path;this.label=label;}
    boolean closed(){return this!=NOW;}
    boolean matches(JourneyBook trip,String key){
        return (trip.end()!=null)==closed() && (key==null || trip.key().toString().equals(key));
    }
    String link(JourneyBook trip,int page){return "trip notes "+path+" "+page+" "+trip.key();}
    TravelReport report(TravelRecord notes,TravelFrame.Paper paper,TravelFrame current){
        Catalog.require((notes.end()!=null)==closed() && (this==LAST || current!=null),"Wrong report interval");
        var a=this==LATER?notes.end():notes.start();
        var b=this==LAST?notes.end():current;
        var result=TravelReport.compare(notes.mode(),notes.focus(),paper,a,b);
        return this==LATER?new TravelReport(java.util.List.of(),result.gains(),result.warnings()):result;
    }
}
