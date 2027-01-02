#!/usr/bin/env python3
"""Decathlon Yongsan (demo): a floor designed from the real store's photos. Draws it and checks it. Writes only into this folder.

Module:  European shelving, 1,000 long x 470 deep a side (m8trx-shared RESEARCH-FIXTURE-STANDARD-SIZES-2026-11-07.md); racks on wheels are judged by eye.
Known:   225 m2, running and hiking only, about 500 visitors a day (tnnews.co.kr/archives/292208).
Seen:    open front, zones, shoe display, track, podium, bench, wheeled racks, two checkout stations (photos on the same page,
         fashionbiz.co.kr/article/225780 and decathlon.co.kr/s/our-stores).
Assumed: 18.75 x 12 m, every size and distance, the back room, the fitting rooms, and everything the photos do not show.
"""
import json,math,os,collections
HERE=os.path.dirname(os.path.abspath(__file__)); W,D=18750,12000
F={}   # code -> (rect, shopped sides, kind, name)
def add(code,x1,y1,x2,y2,sides,kind,name): F[code]=((x1,y1,x2,y2),sides,kind,name)
def col(pre,n,x1,x2,y,l,s,k,nm):
    for i in range(n): add(f'{pre}-{i+1:02d}',x1,y+i*l,x2,y+i*l+l,s,k,f'{nm} {i+1}')
def row(pre,n,x,l,y1,y2,s,k,nm):
    for i in range(n): add(f'{pre}-{i+1:02d}',x+i*l,y1,x+i*l+l,y2,s,k,f'{nm} {i+1}')
# front, racks on wheels, end-on to the mall
for c,x,n in(('RK-HAT',1300,'Hat rack'),('RK-PACK',3300,'Backpack rack'),('RK-SOCK',5400,'Sock rack'),('RK-CAP',14300,'Running cap rack'),('RK-BAG',16000,'Bag rack')): add(c,x,700,x+600,2200,'EW','rack',n)
# hiking, left
col('HW',8,0,470,2600,1000,'E','wall','Hiking wall bay')
for r,x in(('HA',1800),('HB',4200)): col(r+'W',5,x,x+470,5400,1000,'W','gond',f'Hiking run {r[1]} west'); col(r+'E',5,x+470,x+940,5400,1000,'E','gond',f'Hiking run {r[1]} east')
row('HS',5,1300,1000,11530,12000,'N','wall','Hiking boot wall')
add('HR-01',1500,3700,2700,4200,'NS','gond','Hiking hanging rack')
add('MURAL',3400,4250,5000,4400,'','show','Mountain panel')
# running, middle
row('SD',3,7000,1250,2600,3050,'NS','shoe','Running shoe display')
add('PODIUM',11300,500,13100,1600,'','show','Display platform'); add('BENCH',11300,3000,12800,3450,'','seat','Try-on seat')
row('RAN',5,7000,1000,7000,7470,'N','gond','Running run A front'); row('RAS',5,7000,1000,7470,7940,'S','gond','Running run A back')
row('RBN',3,7000,1000,9300,9770,'N','gond','Running run B front'); row('RBS',3,7000,1000,9770,10240,'S','gond','Running run B back')
row('RW',3,6300,1000,11530,12000,'N','wall','Running wall bay')
# accessories and checkout, right
col('AW',7,18280,18750,2400,1000,'W','wall','Accessories wall bay')
for r,x,nm in(('SR',13900,'Running shoe run'),('AB',16070,'Accessories run')): col(r+'W',3,x,x+470,2900,1000,'W','gond',nm+' west'); col(r+'E',3,x+470,x+940,2900,1000,'E','gond',nm+' east')
row('IM',2,14300,1200,6800,7400,'NS','rack','Impulse rack')
add('CO-01',14300,8600,15200,9300,'N','desk','Checkout 1'); add('CO-02',15900,8600,16800,9300,'N','desk','Checkout 2')
add('FR-01',10850,10500,12050,12000,'N','stall','Fitting room 1'); add('FR-02',12050,10500,13250,12000,'N','stall','Fitting room 2')   # same size: Bob, from mall stores like this
# one oval each, 600 x 400, holding what it wears. Seen in the photos: the runner on the podium, the hiker at the panel, one at the right front.
for c,x,y,n in(('MN-01',12350,850,'Mannequin, runner'),('MN-02',3900,3750,'Mannequin, hiker'),('MN-03',18050,900,'Mannequin, right front')): add(c,x,y,x+600,y+400,'','mann',n)
add('SB-01',11450,750,12150,1350,'NS','shoe','Shoe blocks on the platform')   # its own fixture: the shoes on it are real products (Bob)
BACK=(13250,10000,18750,12000)
R={'Hiking':([(0,0,6300,12000)],'#dcebdc'),'Running shoes':([(6300,0,13300,6800),(13300,2400,15450,6400)],'#dde7f5'),
   'Running clothing':([(6300,6800,13300,9000),(6300,9000,10250,12000)],'#e6e2f4'),'Accessories':([(13300,0,18750,2400),(15450,2400,18750,6400),(17100,6400,18750,10000)],'#f6ead2'),
   'Checkout':([(13300,6400,17100,10000)],'#efe3e3'),'Fitting rooms':([(10250,9000,13250,12000)],'#e3ecec')}
OWN={'SB':'Running shoes','HW':'Hiking','HA':'Hiking','HB':'Hiking','HS':'Hiking','HR':'Hiking','MU':'Hiking','SD':'Running shoes','PO':'Running shoes','BE':'Running shoes','RA':'Running clothing','RB':'Running clothing','RW':'Running clothing',
     'AW':'Accessories','SR':'Running shoes','AB':'Accessories','IM':'Checkout','CO':'Checkout','FR':'Fitting rooms'}
# 'N' here means the side nearest the mall (small y), 'S' the side nearest the back
def strip(r,s,d): x1,y1,x2,y2=r; return {'N':(x1,y1-d,x2,y1),'S':(x1,y2,x2,y2+d),'E':(x2,y1,x2+d,y2),'W':(x1-d,y1,x1,y2)}[s]
def ov(a,b): return a[0]<b[2] and b[0]<a[2] and a[1]<b[3] and b[1]<a[3]
OUT=[(-9e3,-9e3,0,3e4),(W,-9e3,3e4,3e4),(-9e3,D,3e4,3e4),(-9e3,-9e3,3e4,0),BACK]
def depth(c,s):
    for d in range(50,3001,50):
        if any(ov(strip(F[c][0],s,d),o) for o in OUT[:3]+[BACK]+[F[k][0] for k in F if k!=c and not(c=='SB-01' and k=='PODIUM')]): return d-50
    return 3000
G=100
def reach(w):
    obs=OUT[:3]+[BACK]+[f[0] for f in F.values()]
    def ok(i,j):
        x,y=i*G+50,j*G+50
        return all(math.hypot(max(r[0]-x,0,x-r[2]),max(r[1]-y,0,y-r[3]))>=w/2-50 for r in obs)
    free={(i,j) for i in range(W//G) for j in range(D//G) if ok(i,j)}; st=[c for c in free if c[1]==0]; seen=set(st); q=collections.deque(st)
    while q:
        i,j=q.popleft()
        for n in((i+1,j),(i-1,j),(i,j+1),(i,j-1)):
            if n in free and n not in seen: seen.add(n); q.append(n)
    return seen
ks=list(F); print('overlaps',[(a,b) for i,a in enumerate(ks) for b in ks[i+1:] if ov(F[a][0],F[b][0]) and not('PODIUM' in(a,b) and {a,b}&{'MN-01','SB-01'})]+[a for a in ks if ov(F[a][0],BACK)] or 'none')
dep={(c,s):depth(c,s) for c in F for s in F[c][1]}
print('faces under 900 mm',{k:v for k,v in dep.items() if v<900} or 'none'); print('tightest',min(dep.values()),'median',sorted(dep.values())[len(dep)//2])
for w in(600,900,1200):
    seen=reach(w); print(f'a {w} mm path does not reach',[f'{c}/{s}' for c,s in dep if strip(F[c][0],s,900)[1]>=0 and not any(r[0]<=i*G+50<=r[2] and r[1]<=j*G+50<=r[3] for r in[strip(F[c][0],s,900)] for i,j in seen)] or 'none')
inside=lambda r,z:any(a[0]<=r[0] and a[1]<=r[1] and r[2]<=a[2] and r[3]<=a[3] for a in R[z][0])
print('outside their region',[c for c in F if OWN.get(c[:2]) and not inside(F[c][0],OWN[c[:2]])] or 'none')
ar=lambda r:(r[2]-r[0])*(r[3]-r[1])/1e6
stock=[c for c in F if F[c][2] in('rack','wall','gond','shoe','mann')]; cover=sum(ar(f[0]) for f in F.values() if f[2] not in('stall',))
print(f'{W*D/1e6} m2, back room {ar(BACK)} m2, shop floor {W*D/1e6-ar(BACK):.0f} m2; fixtures that hold stock {len(stock)}; fixtures cover {cover:.1f} m2 = {100*cover/(W*D/1e6-ar(BACK)):.0f}%')
COL={'rack':'#0f8a8a','wall':'#4a5560','gond':'#4a5560','shoe':'#1f4fbf','show':'#b9c0c7','seat':'#b9c0c7','desk':'#8a3a3a','stall':'#8fa3b8','mann':'#d97a00'}
s=.062; o=[f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1210 880" font-family="-apple-system,Helvetica,Arial,sans-serif"><rect width="1210" height="880" fill="#fff"/><text x="22" y="30" font-size="20" font-weight="700" fill="#111">Decathlon Yongsan (demo): design from the real store\'s photos</text><text x="22" y="52" font-size="14" fill="#444">225 m², 18.75 x 12 m. Area is reported; shape, sizes and distances are our estimate.</text><g transform="translate(22,92) scale({s})">']
for z,(rs,c) in R.items():
    for a in rs: o.append(f'<rect x="{a[0]}" y="{a[1]}" width="{a[2]-a[0]}" height="{a[3]-a[1]}" fill="{c}"/>')
o.append(f'<rect x="{BACK[0]}" y="{BACK[1]}" width="{BACK[2]-BACK[0]}" height="{BACK[3]-BACK[1]}" fill="#d6d6d6"/><text x="16000" y="11100" font-size="300" text-anchor="middle" fill="#444">Back room (assumed)</text>')
o.append('<rect x="6800" y="3600" width="5700" height="2900" rx="1400" fill="none" stroke="#2456c9" stroke-width="420" stroke-opacity=".35"/><text x="9650" y="5150" font-size="300" text-anchor="middle" fill="#12306e">running track on the floor</text>')
o.append(f'<rect x="0" y="0" width="{W}" height="350" fill="#2456c9" fill-opacity=".55"/><path d="M 0 0 V {D} H {W} V 0" fill="none" stroke="#333" stroke-width="80"/><text x="{W/2}" y="-130" font-size="300" text-anchor="middle" fill="#222">open front, the mall walkway</text>')
for c,(r,sd,k,n) in F.items():
    if k=='mann': o.append(f'<ellipse cx="{(r[0]+r[2])/2}" cy="{(r[1]+r[3])/2}" rx="300" ry="200" fill="{COL[k]}" stroke="#fff" stroke-width="28"><title>{n}</title></ellipse>'); continue
    o.append(f'<rect x="{r[0]}" y="{r[1]}" width="{r[2]-r[0]}" height="{r[3]-r[1]}" fill="{COL[k]}" stroke="#fff" stroke-width="28"><title>{n}</title></rect>')
def t(x,y,w,sz=290,b=600,an='middle',f='#222'): o.append(f'<text x="{x}" y="{y}" font-size="{sz}" font-weight="{b}" text-anchor="{an}" fill="{f}">{w}</text>')
t(2900,3200,'HIKING',360); t(9650,2150,'RUNNING SHOES',360); t(9300,8650,'RUNNING CLOTHING',360); t(16900,6250,'ACCESSORIES',300); t(14370,6250,'SHOES',260); t(15600,8150,'CHECKOUT',360); t(11750,9800,'FITTING ROOMS',300)
for x,w in((1600,'hats'),(3600,'packs'),(5700,'socks'),(14600,'caps'),(16300,'bags')): t(x,2480,w,250,400)
t(12200,1850,'display platform',240,400); t(11800,1120,'shoes',210,400,'middle','#fff'); t(12050,3750,'try-on seat',250,400); t(4200,4680,'mountain panel',250,400); t(3800,11420,'boots',250,400); t(7800,11420,'running shoes',250,400); t(8950,2910,'three-bay shoe display',250,600,'middle','#fff')
for x1,y1,x2,y2,w in((470,10200,1800,10200,'1.3'),(2740,8100,4200,8100,'1.5'),(5140,8100,7000,8100,'1.9'),(14840,4400,16070,4400,'1.2'),(17010,4400,18280,4400,'1.3')):
    o.append(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="#111" stroke-width="30"/>'); t((x1+x2)/2,y1-90,w+' m',240,400)
o.append('</g>')
for i,(c,w) in enumerate((('#1f4fbf','shoe display'),('#0f8a8a','rack on wheels'),('#4a5560','gondola or wall bay'),('#8a3a3a','checkout'),('#8fa3b8','fitting room'),('#b9c0c7','no stock'),('#d97a00','mannequin'))): o.append(f'<rect x="{22+168*i}" y="850" width="15" height="15" fill="{c}"/><text x="{43+168*i}" y="863" font-size="14" fill="#222">{w}</text>')
svg=''.join(o)+'</svg>'
open(f'{HERE}/yongsan.svg','w').write(svg)
open(f'{HERE}/yongsan.html','w').write('<!doctype html><html lang="en"><meta charset="utf-8"><title>Yongsan store design</title><style>body{margin:0;background:#fff}svg{width:100%;height:auto;display:block}</style>'+svg+'</html>')
json.dump({'status':'DESIGN, nothing created anywhere','units':'mm','origin':'left end of the open front, y into the store','size':[W,D],'back_room':BACK,'regions':{z:v[0] for z,v in R.items()},
 'fixtures':[{'code':c,'name':n,'kind':k,'shape':'oval' if k=='mann' else 'rect','rect':r,'shopped_sides':sd} for c,(r,sd,k,n) in F.items()]},open(f'{HERE}/yongsan.json','w'),indent=1)
