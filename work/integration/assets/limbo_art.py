"""Original RGBA pixel work for the server's private Limbo projections and field journal."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import argparse
import json

ROOT = Path(__file__).resolve().parents[1] / "exchange/src/main/resources/assets/expedition_exchange"
ink, shade, plum, iris = "#09090b", "#201d20", "#403a3d", "#8c8580"
teal, cyan, ice, bone = "#772032", "#d01736", "#c6bca9", "#e5ddc3"
rust, gold, sky, pale = "#6f1425", "#b99b70", "#665859", "#b3aeaa"

def tile(row, f):
    pic = Image.new("RGBA", (32,32))
    d = ImageDraw.Draw(pic)
    def pair(points, color, edge=None):
        d.polygon(points, color, edge)
        d.polygon([(31-x,y) for x,y in points], color, edge)
    def line(points, color):
        d.line(points,color)
        d.line([(31-x,y) for x,y in points],color)
    def box(x,y,w,h,c):
        d.rectangle((x,y,x+w-1,y+h-1),c)
        d.rectangle((32-x-w,y,31-x,y+h-1),c)
    def sparks(c):
        for x,y in [(2,20),(9,25),(6,3),(12,29)]:
            box(x,y-f if y>4 else y+f,1,1,c)
    def gem(x,y,c,sz=2):
        pair([(x-sz,y),(x,y-sz),(x+sz,y),(x,y+sz)],ink)
        if sz>1:
            pair([(x-sz+1,y),(x,y-sz+1),(x+sz-1,y),(x,y+sz-1)],c)
        box(x,y,1,1,bone)
    if row==0:  # forewings hinge upward and separate from the lower sails
        sparks(gold)
        a=(1,4,8,4)[f]
        t=(7,4,2,4)[f]
        pair([(15,15),(6+a//2,15),(4+a//2,23),(9,22),(8,28),(13,22)],plum,ink)
        pair([(14,16),(8,18),(6+a//2,21),(10,20),(10,23)],rust)
        line([(9,27),(12,21),(11,19)],iris)
        pair([(15,15),(10,8),(a,t),(a+1,t+7),(6+a//2,18),(12,19)],shade,ink)
        pair([(14,16),(9,10),(a+1,t+2),(a+2,t+7),(9+a//3,17)],pale)
        line([(a+1,t+1),(10,10),(13,14)],bone)
        line([(a+2,t+6),(11,14),(14,17)],rust)
        gem(8+a//2,13,cyan)
        line([(15,12),(13,10),(12,6),(10,5)],gold)
        box(13,12,3,6,ink); box(13,13,2,1,ice)
        box(14,18,2,4,rust); box(15,17,1,6,bone)
        box(15,12,1,3,teal)
    elif row==1:
        sparks(cyan)
        t=(0,1,2,1)[f]
        line([(12,13),(9,9),(4,7),(3,3)],teal)
        line([(11,12),(9,8),(5,6),(4,2)],ice)
        line([(10,10),(11,6),(9,4),(9,1)],cyan)
        line([(6,7),(3,8),(1,6)],cyan)
        box(10,2,1,2,ice);box(4,8,1,2,rust)
        gem(4,11,gold,2);gem(11,5+t,gold)
        pair([(9,12),(5,10),(7,14),(11,16),(14,15)],plum,ink)
        pair([(15,17),(10,23),(9,29),(12,27),(13,31),(15,26)],shade,ink)
        line([(10,27),(12,24),(13,21)],teal)
        pair([(15,9),(11,11),(9,15),(12,18),(13,22),(15,24)],bone,ink)
        pair([(15,11),(12,13),(12,17),(14,18),(15,22)],"#aa8879")
        box(10,15,4,2,ink);box(11,16,2,1,cyan if f!=2 else gold)
        box(14,21,2,2,ink)
        box(15,12,1,6,ice);box(15,18,1,2,teal)
        gem(15,26+t,cyan,2)
        box(11,17,1,1+f,rust)
    elif row==2:
        drift=(0,1,2,1)[f]
        sparks(pale)
        pair([(15,2),(11,4),(10,9),(12,12),(6,15),(4,26),(7,24),(9,30),(13,26),(15,30)],ink,plum)
        pair([(11,5),(13,4),(12,10),(14,13),(10,17),(5,23),(7,16),(11,13)],plum)
        line([(12,13),(8,17),(6,20+drift)],iris)
        line([(9,25),(11,20),(10,17)],plum)
        box(12,6,1,4,iris)
        box(13,8,1,1,ice)
        box(5,24+drift,1,4,pale)
        box(14,27,1,3,iris)
        for y in range(4,28):
            x=15+((y//3+f)%3-1)
            d.point((x,y),pale if y<14 else cyan)
            if (y+f)%4==0:d.line((x-2,y,x+2,y),teal)
        d.rectangle((13,14,18,17),ink);d.rectangle((14,15,17,16),ice)
    elif row in (3,4,5):
        # The crown is an open codex. Broken rings surround its pupil.
        h,b,c=(plum,pale,ice) if row==3 else (shade,iris,cyan) if row==4 else (rust,cyan,bone)
        u=(0,1,2,1)[f]
        sparks(b)
        pair([(15,2),(13,5),(8,2+u),(10,10),(15,13)],h,ink)
        line([(9,3+u),(13,7),(15,3)],gold)
        box(15,4,1,5,c)
        pair([(15,14),(8,11),(2,7+u),(4,15),(1,14),(5,20),(2,20),(9,24),(13,23),(15,30)],shade,ink)
        for i in range(3):
            x,y=1+i,7+6*i+u
            line([(x,y),(x+4,y+3),(10,13+4*i),(15,17+4*i)],h)
            line([(x,y-1),(x+3,y+1),(9,11+4*i)],b if i!=1 else gold)
        pair([(15,12),(10,14),(9,19),(13,25),(15,28)],h,ink)
        line([(10,19),(13,22),(15,23)],gold)
        box(15,20,1,8,b)
        gem(15,26,c,2)
        pair([(15,8),(10,10),(7,14),(11,19),(15,20)],shade,ink)
        line([(7,14),(11,10),(15,9)],b)
        line([(8,15),(12,18),(15,19)],h)
        if f==2 and row==4: box(10,14,6,1,c)
        else:
            pair([(15,11+u//2),(10,14),(15,17-u//2)],c)
            box(14,12,2,5,h)
            box(15,12,1,5,ink)
            d.point((15,13),bone)
        box(15,3,1,3,cyan)
        box(6,12+u,1,4,rust);box(6,13+u,1,1,cyan)
        if row==3: box(14,14,1,1,cyan)
        if row==4:
            for j in range(4):box(3+j*3,20+(j+f)%5,1,6-(j+f)%3,ink)
        if row==5: line([(7,8),(6,4),(3,2)],bone)
    elif row==7:  # knuckles rap on a dark, hollow lintel
        j=(0,2,4,1)[f]
        pair([(15,1),(9,3),(8,12),(4,16),(3,29),(7,24),(9,30),(15,25)],shade,ink)
        line([(12,3),(10,4),(9,14),(5,18),(5,23)],iris)
        box(11,4,5,21,ink)
        box(12,6,4,15,plum)
        box(13,7,3,15,ink)
        box(14,9+j,2,1,cyan)
        box(15,8+j,1,3,bone)
        for x in (4,7,10,14):
            box(x,24-x%4,1,5+(x+f)%4,ink)
        # Two bony hands closing at different beats.
        for s in range(4):
            x=1+s*2+j
            y=8+abs(s-2)+j
            box(x,y,2,8-s%2,ink)
            box(x,y,1,5,ice)
            box(x,y+5,1,2,iris)
            box(x,y+2,1,1,shade)
        line([(2+j,16+j),(5+j,20+j),(10,19+j),(12,16+j)],pale)
        box(6+j,16+j,3,2,rust)
        box(15,24,1,2,cyan)
    elif row==8:  # the face breaks in two, exposing the second gaze
        j=(0,1,3,2)[f]
        pair([(15,1),(9,3),(7,8),(9,14),(3,17),(1,26),(7,23),(8,31),(15,26)],ink,shade)
        line([(7,24),(6,20),(11,16),(9,13)],iris)
        box(12,7,4,9,rust);box(13,11,3,1,bone)
        box(15,9,1,5,ink)
        pair([(15-j,3),(10-j,5),(9-j,10),(11-j,16),(15-j,19)],bone,shade)
        line([(10-j,10),(14-j,11),(13-j,12)],ink)
        box(12-j,11,1,1,cyan)
        line([(12-j,14),(14-j,15),(14-j,17)],iris)
        line([(3,24),(5,19),(9-j,16),(8-j,11)],pale)
        for t in range(4):
            box(7-j+t,14+t,1,4-t//2,ice)
        box(15,18+j,1,8,rust)
        box(14,22+j,2,1,cyan)
        for t in range(6):
            box(2*(1+t),23+(3*t+f)%7,1,2,iris)
    elif row==9:  # four distinct perimeter stones
        box(12,3,4,27,ink)
        box(12,3,1,23,iris)
        box(13,4,1,19,shade)
        box(11,24,5,5,shade)
        box(10,28,6,3,ink)
        box(12,24,4,1,rust)
        line([(14,1),(15,0)],pale)
        box(15,2,1,7,rust)
        box(14,8,2,2,cyan)
        box(15,8,1,2,bone)
        for t in range(1+f):
            box(14,13+t*2,2,1,pale)
        for t in range(3):
            box(6+t,5+(f+t*4)%12,1,3,plum)
            box(8-t,20+(f+2*t)%6,1,1,rust)
    elif row==10:  # the strike closes around a vertical pupil
        pair([(15,0),(13,5),(9,2),(10,9),(2,7),(4,13),(0,16),(6,19),(3,25),(12,22),(15,31)],ink,plum)
        for t in range(4):
            y=3+t*7
            line([(1,y),(4+f,y+2),(9,15)],rust)
            line([(3,y+1),(8,14)],cyan if t==f else iris)
        k=4+f
        pair([(15,15-k),(3,15),(15,15+k)],cyan,rust)
        line([(5,15),(12,16-k),(15,15-k)],bone)
        box(13,15-k,3,k*2+1,ink)
        box(15,13-f,1,5+2*f,bone)
        box(15,1,1,6,cyan);box(15,23,1,7,cyan)
        box(11,9-f,1,2,bone)
    elif row==11:  # weather and rare relics
        if f==0:
            for x in (5,9,14):
                line([(x+2,6+x//3),(x,16),(x+2,24-x//3)],pale if x!=14 else cyan)
        elif f==1:
            for x in (6,10,14):
                box(x,4+(x*5)%7,1,9,pale)
                box(x,17+x%4,1,3,cyan)
        elif f==2:
            pair([(15,3),(8,5),(7,9),(9,14),(6,23),(10,28),(15,29)],shade,ink)
            for y in (7,12,21,25):
                box(8,y,8,2,iris);box(9,y,6,1,bone)
            box(13,4,3,24,ink);box(14,6,1,17,cyan)
            box(15,11,1,7,pale)
        else:
            for k in range(4):
                d.line([(4,19+k),(15,4+k),(23,7+k),(11,21+k),(23,25+k),(28,17+k)],(ink,pale,iris,ink)[k],2)
            gem(15,14,cyan,4)
    else:  # relic miniatures sit on a 16 by 16 grid
        g=Image.new("RGBA",(16,16));p=ImageDraw.Draw(g)
        if f==0:
            p.polygon([(2,14),(3,7),(10,1),(14,1),(13,7),(7,12)],gold,ink)
            p.polygon([(3,12),(7,6),(13,2),(9,9)],rust)
            p.line((2,14,12,3),bone)
            p.rectangle((8,5,10,7),teal);p.point((9,6),ice)
        elif f==1:
            p.polygon([(7,1),(9,1),(10,8),(13,11),(10,14),(5,14),(3,11),(6,8)],gold,ink)
            p.rectangle((7,3,8,9),rust);p.rectangle((6,10,9,12),teal)
            p.line((6,10,8,10),ice)
        elif f==2:
            p.polygon([(1,14),(6,6),(11,1),(14,2),(13,5),(9,9)],pale,ink)
            p.line((2,13,10,5),ice);p.rectangle((10,3,12,4),plum)
            p.line([(12,3),(14,8),(10,10),(11,14)],teal)
        else:
            p.polygon([(1,7),(7,1),(14,7),(8,14)],gold,ink)
            p.line((3,7,12,7),rust,3);p.rectangle((7,4,8,10),ink);p.point((7,5),bone)
        pic=g.resize((32,32),Image.Resampling.NEAREST)
    if row!=6 and row!=11:
        for j in range(4):
            x=(3+row*5+j*9)%31
            d.point((x,24+(f+j*2)%8),iris if j%2 else rust)
    return pic

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--check",action="store_true")
    ap.add_argument("--preview",type=Path)
    args=ap.parse_args()
    sheet=Image.new("RGBA",(128,384))
    for row in range(12):
        for f in range(4):
            icon=tile(row,f)
            assert icon.getbbox() and icon.getbbox()[2]>=16
            sheet.paste(icon,(f*32,row*32))
    chars=["".join(chr(0xe200+4*j+i) for i in range(4)) for j in range(12)]
    font={"providers":[{"type":"bitmap","file":"expedition_exchange:font/limbo.png",
                        "ascent":7,"height":8,"chars":chars}]}
    atlas=ROOT/"textures/font/limbo.png"
    meta=ROOT/"font/limbo.json"
    if args.check:
        with Image.open(atlas) as old:
            assert old.mode==sheet.mode and old.size==sheet.size and old.tobytes()==sheet.tobytes()
        assert json.loads(meta.read_text("utf-8"))==font
    else:
        atlas.parent.mkdir(parents=True,exist_ok=True)
        meta.parent.mkdir(parents=True,exist_ok=True)
        sheet.save(atlas)
        meta.write_text(json.dumps(font,indent=2)+"\n",encoding="utf-8")
    if args.preview:
        view=Image.new("RGBA",(640,1114),"#292729")
        for row in range(12):
            for k in range(4):
                image=tile(row,k).resize((88,88),Image.Resampling.NEAREST)
                view.alpha_composite(image,(152+k*122,6+92*row))
        font=ImageFont.truetype("msyh.ttc",17)
        for k,name in enumerate(("折灯蛾","藏铃鹿","缝隙客","校对者 · 初读","校对者 · 复写","校对者 · 逆读","遗物与金印","叩门客","拾面人","界碑","校对者 · 落笔","潮汐与遗物")):
            ImageDraw.Draw(view).text((25,41+k*92),name,fill=bone,font=font)
        view.save(args.preview)
    print("48 glyphs verified" if args.check else "48 glyphs written")
if __name__=="__main__":
    main()
