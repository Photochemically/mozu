"""Original two-tile rift artwork. Pillow, no game data or external assets needed."""
import argparse
from math import cos, sin, hypot, atan2, pi, tau
from pathlib import Path
from PIL import Image, ImageDraw

OUT = Path(__file__).parent / 'bridge/src/main/resources/assets/expedition_bridge/textures/rift'
# Ink, penumbra, distant silhouettes, haze, reflected light, bloom, glints.
PALETTES = {
    'cherry': '301633 63294a a54368 e27190 f3a5a5 ffd5bd fff5d9',
    'oak': '091e24 123635 116050 399356 89c85a d8ec81 fff9b3',
    'dark_oak': '090d2c 161c4d 293777 3756ac 529bd9 7fddfa e1faff',
    'warped': '130d2d 31174f 5a3888 4656a0 25b5ba 5cf3d6 dcffdf',
    'crimson': '180d26 3b102a 71142e ba1e37 f3413d ff8d56 ffe2a7',
    'gold': '32132e 6b2720 b85b1e f79226 ffc749 ffef81 fffff2',
    'unstable': '100d27 382065 902ba2 ec5489 57b0f2 53f5db fcf7ff',
    'ember': '210e22 471632 8b2530 d43b1f ff7522 ffc435 fff5a2',
    'echo': '100e26 291943 4a2979 8245ad c383ee c2d0ff ffffea',
}
MOTES = [
    ['.44..', '456.4', '35665', '.4554', '..33.'],
    ['.....', '..4..', '.464.', '..4..', '.....'],
    ['..4..', '..5..', '45654', '..5..', '..4..'],
    ['.555.', '5...5', '5.6.5', '.5.5.', '..5..'],
    ['...4.', '...5.', '..54.', '.65..', '.4...'],
    ['..5..', '.565.', '56.65', '.565.', '..5..'],
    ['....5', '..355', '.365.', '.33..', '.3...'],
    ['..4..', '..5..', '.454.', '45654', '.454.'],
    ['..6..', '.5.5.', '4...4', '.5.5.', '..6..'],
]


def frame(kind, n, state):
    p = tau*n/16
    palette = [bytes.fromhex(c) for c in PALETTES[kind].split()]
    ink = Image.new('L', (16, 32))
    d = ImageDraw.Draw(ink)
    # Contour bands are quantised before colouring so the grid stays visible.
    for y in range(32):
        for x in range(16):
            a, b = x-7.5, y-14.5
            r, theta = hypot(a, b*.72), atan2(b*.72, a)
            wave = sin(a*.55 + p + .36*b) + .6*cos(.85*b - p)
            if kind in ('cherry', 'oak'):
                c = 5.3-hypot(a, (b+2)*.63)*.37 + .25*wave
                if kind == 'cherry' and abs(b+1) < 4:
                    c += .4*cos(b*2 + wave)
            elif kind == 'dark_oak':
                c = 1.2 + y/10 + .55*wave
                if y >= 17:
                    ring = hypot(a, (y-21)*2.3)
                    c = 2.5-.14*ring+2.6*max(0, cos(ring*1.45-p*2))**3
            elif kind == 'warped':
                c = 3.5 - r*.22 + 1.15*sin(3*theta-r+p) + .45*wave
                if abs(r-5.6) < .52 and sin(6*theta+p) > -.48:
                    c = 5
            elif kind == 'crimson':
                c = 3.9-abs(r-4.5)*.74+.45*wave+.35*cos(p)
                if r < 3.8: c = .6
                if abs(r-4.2) < .5: c = 5+.65*cos(p)
            elif kind == 'gold':
                c = 5.4-r*.38 + .45*cos(theta*8+p) + .24*wave
                if abs(abs(a)+abs(b)*.62 - 5.8) < .46: c = 5
            elif kind == 'unstable':
                k = (y//4 + n//4)%5
                q = a+(2 if k == 0 else -1 if k == 1 else 0)
                c = 1+.8*cos(q*.85+.2*b-p)+.45*wave
                if abs(abs(q)+abs(b)*.5-4.7) < .9: c = 3 if q < 0 else 5
                if abs(abs(q)+abs(b)*.5-3.8) < .37: c = 6
            elif kind == 'ember':
                c = 5.5-.21*abs(b-4)-.44*abs(a)+.58*wave
                if y > 18: c = 1+wave+4*max(0,cos(a*.72+wave*.7))**2
            else:
                c = 4.8-abs(r-4.1)*.61+.4*wave
                if r < 3.9: c = .2
                if abs(r-4.1) < .42: c = 6
                if abs(b+.42*a) < .6 and (r > 4 or b>0): c = 5
            ink.putpixel((x,y),max(0,min(6,int(c+.5))))

    if kind in ('cherry','dark_oak'):
        d.ellipse((5,7,10,12),fill=6)
        if kind=='dark_oak':
            d.ellipse((7,6,11,10),fill=2)
        for x in range(16):
            peak = round(16-2*cos(x*.56)+.7*sin(2*x))
            d.line((x,peak,x,17),fill=2)
        if kind=='cherry':
            for x in range(16):
                for y in range(18,32):
                    v = (1.7+.52*sin(.7*x+2*y+p)+.6*sin(y-p)
                         + 3.2*max(0,1-abs(x-7.5+sin(y+p))/(2+.22*(y-18))))
                    ink.putpixel((x,y),max(1,min(5,round(v))))
            for dx,dy in [(0,0),(1,0),(0,1)]:
                d.line([(dx,11+dy),(2+dx,7+dy),(6+dx,5+dy),(8+dx,2+dy)],fill=0)
            for x,y in [(1,3),(5,3),(2,6),(8,2),(13,5),(15,8),(14,3)]:
                d.rectangle((x-2,y-1,x+1,y+1),fill=2)
                d.line((x-1,y+1,x+1,y+1),fill=4)
                d.point((x-1,y),fill=5)
        else:
            for x in (1,3,12,14):
                d.polygon([(x,11+x%3),(x-2,17),(x+2,17)],fill=1)
    elif kind=='oak':
        for x,y in [(0,2),(14,4),(3,7),(12,8)]:
            d.line((x,y,x,23+(x%4)),fill=1,width=2)
            d.line((x,y+6,7,y-2),fill=2)
        for x in range(16):
            h=round(2+abs(x-8)*.58+sin(1.5*x))
            d.line((x,0,x,h),fill=1)
            d.point((x,h),fill=3)
            d.line((x,round(26-abs(x-7)*.9+sin(2*x)),x,31),fill=1)
        d.line((8,27,7,20,9,17),fill=4)
    elif kind in ('gold','warped','unstable'):
        if kind=='gold':
            d.polygon([(7,6),(9,13),(13,14),(9,16),(8,23),(6,16),(2,15),(6,13)],fill=5)
            d.line((7,9,7,19),fill=6)
            d.line((4,14,11,14),fill=6)
        if kind=='warped':
            d.polygon([(7,10),(10,14),(8,19),(5,15)],fill=0,outline=5)
            d.line((8,13,7,16),fill=6)
        if kind=='unstable':
            d.line((7,11,8,17),fill=6)
        for i in range(5):
            a = p+tau*i/5
            x,y=round(7.5+6*cos(a)),round(15+12*sin(a))
            d.line((x,y,x+1,y+1),fill=5 if i%2 else 3)
            d.point((x,y),fill=6)
    elif kind in ('ember','crimson'):
        for side in (0,15):
            dx=1 if side==0 else -1
            if kind=='ember':
                d.polygon([(side,7),(side+dx*4,18),(side,30)],fill=0)
                d.line((side+dx*3,16,side+dx*4,19,side+dx*2,21),fill=4)
            else:
                for y in (0,30):
                    sy=1 if y==0 else -1
                    d.line([(side+dx*2,y),(side+dx*5,y+6*sy),(side+dx*3,y+7*sy),
                            (side+dx*6,y+10*sy)],fill=4+(cos(p)>0))
    for i in range(13):
        x=(3+i*7+round(sin(i+p)))%16
        y=(i*i*3+i*7+(n*2 if kind=='cherry' else -2*n))%32
        if kind!='crimson' or abs(y-14)>5:
            d.point((x,y),fill=5 if i%3 else 6)
    # Feather the silhouette into the wood; no transparency behind the window.
    for y in range(32):
        for x in range(16):
            v=ink.getpixel((x,y))
            edge=min(x,15-x,y,31-y)
            if edge==0:v=max(0,v-2)
            if state==1:v=min(5,max(1,round(v*.6+1+.35*sin(p+y*.4))))
            if state==2:v=min(2,v//2)
            ink.putpixel((x,y),v)
    if state==2:
        split=[(10,0),(6,7),(9,10),(4,16),(8,14),(6,21),(9,23),(5,31)]
        d.line([(x+1,y) for x,y in split],fill=3)
        d.line(split,fill=0,width=2)
        d.line([(7,14),(12,11),(12,8),(15,6)],fill=0)
        d.line([(6,21),(3,22),(0,20)],fill=0)
        d.line((7,11,8,15),fill=5)
        d.point((8,18),fill=5)
    image=Image.new('RGBA',(16,32))
    image.putdata([(*palette[v],255) for v in ink.tobytes()])
    return image


def atlas(kind):
    sheet=Image.new('RGBA',(256,128))
    for row in range(3):
        for n in range(16):
            sheet.paste(frame(kind,n,row),(n*16,row*32))
    colors=PALETTES[kind].split()
    for y,row in enumerate(MOTES[list(PALETTES).index(kind)]):
        for x,c in enumerate(row):
            if c!='.':sheet.putpixel((x+1,y+97),(*bytes.fromhex(colors[int(c)]),255))
    return sheet


if __name__=='__main__':
    cli=argparse.ArgumentParser()
    cli.add_argument('--check',action='store_true')
    cli.add_argument('--preview',type=Path)
    args=cli.parse_args()
    if not args.check:OUT.mkdir(parents=True,exist_ok=True)
    grid=Image.new('RGBA',(20*9+2,110),'#100f1c')
    for i,kind in enumerate(PALETTES):
        sheet=atlas(kind)
        path=OUT/(kind+'.png')
        if args.check:
            with Image.open(path) as img:
                assert img.mode=='RGBA' and img.size==sheet.size and img.tobytes()==sheet.tobytes(),path
        else:sheet.save(path,optimize=True)
        for row in range(3):
            grid.paste(sheet.crop((0,row*32,16,row*32+32)),(3+20*i,3+35*row))
    if args.preview:grid.resize((grid.width*7,grid.height*7),Image.Resampling.NEAREST).save(args.preview)
