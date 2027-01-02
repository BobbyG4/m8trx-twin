#!/usr/bin/env python3
"""Busan sales floor, before and after: a drawing and a walking check. Reads the repo, writes only into this folder."""
import json, math, os, collections
HERE=os.path.dirname(os.path.abspath(__file__)); ROOT=os.path.abspath(os.path.join(HERE,'../../../..'))
L=json.load(open(f'{ROOT}/reference/data/chain/stores/dec-kr-busan/layout.json'))
Z={z['code']:z for z in L['spaces'][0]['zones']}
old={c:tuple(z['rect_mm'][k] for k in('x1','y1','x2','y2')) for c,z in Z.items()}
old['D-01']=(3000,3000,11000,5500); old['D-02']=(3000,5500,11000,8000)   # the floor as it was before 2027-01-02
new=dict(old)
new.update({
 'GF-R2-U1':(4700,4500,6700,5100),'GB-R2-U1':(4700,5100,6700,5700),'GF-R2-U2':(6700,4500,8700,5100),'GB-R2-U2':(6700,5100,8700,5700),
 'GF-R1-U1':(4700,7700,6700,8300),'GB-R1-U1':(4700,8300,6700,8900),'GF-R1-U2':(6700,7700,8700,8300),'GB-R1-U2':(6700,8300,8700,8900),
 'PW-01':(3000,5200,3400,6600),'PW-02':(3000,6800,3400,8200),'PW-03':(3000,8200,3400,9600),
 'PE-01':(10600,5200,11000,6600),'PE-02':(10600,6800,11000,8200),'PE-03':(10600,8200,11000,9600),
 'GPS-01':(3900,11000,5700,11600),'GPS-02':(5700,11000,7500,11600),'GPS-03':(7500,11000,9300,11600),
 'GPS-04':(3900,11600,5700,12200),'GPS-05':(5700,11600,7500,12200),'GPS-06':(7500,11600,9300,12200),
 'ACC-01':(3000,14500,4400,15000),'ACC-02':(4400,14500,5800,15000),'ACC-03':(5800,14500,7200,15000),'ACC-04':(7200,14500,8600,15000),
 'GA-01':(10100,13000,11000,15000),'FB-01':(8700,13100,9200,14500),
 'CO-01':(12500,2200,14300,3000),'CO-02':(15200,2200,17000,3000),
 'D-01':(3000,3000,11000,6700),'D-02':(3000,6700,11000,9950),'Z-06':(3000,9950,9650,12650),'Z-07':(3000,12650,8650,15000),
 'Z-08':(8650,12650,9650,15000),'Z-09':(9650,9950,11000,15000)})
# the fitting rooms are their own 7 x 7 m space; drawn where the store has them, beside the specialty area
FX,FY=11000,8000
ft={z['code']:z for z in next(x for x in L['spaces'] if x['code']=='FT')['zones']}
for c,z in ft.items(): q=z['rect_mm']; old[c]=(FX+q['x1'],FY+q['y1'],FX+q['x2'],FY+q['y2'])
for k in range(4): new[f'FR-0{k+1}']=(FX+200+1200*k,FY+5500,FX+1400+1200*k,FY+7000)
new['FR-05']=(FX+5000,FY+5000,FX+6800,FY+7000)                          # accessible, a new one
# the circular route: hall -> shoe try-on -> service and checkout; the fitting rooms become a compact block at the back
new.update({'GA-01':(16000,8300,18000,9200),'FB-01':(12000,8500,13400,9000),'SV-01':(16400,4400,17100,6200),
 'GPS-01':(4200,11000,6000,11600),'GPS-02':(6000,11000,7800,11600),'GPS-03':(7800,11000,9600,11600),
 'GPS-04':(4200,11600,6000,12200),'GPS-05':(6000,11600,7800,12200),'GPS-06':(7800,11600,9600,12200),
 'Z-06':(3000,9950,11000,13350),'Z-07':(3000,13350,11000,15000),'Z-11':(11000,4000,18000,6500),
 'Z-08':(11000,6500,14000,11000),'Z-09':(14000,6500,18000,11000)})
# one open room round a straight main aisle, as in Decathlon Korea's own store photos (decathlon.co.kr/s/our-stores, seen 2027-01-02)
new.update({
 'GB-R2-U1':(4700,3900,5300,5900),'GF-R2-U1':(5300,3900,5900,5900),'GB-R2-U2':(4700,5900,5300,7900),'GF-R2-U2':(5300,5900,5900,7900),
 'GB-R1-U1':(4700,9300,5300,11300),'GF-R1-U1':(5300,9300,5900,11300),'GB-R1-U2':(4700,11300,5300,13300),'GF-R1-U2':(5300,11300,5900,13300),
 'PW-01':(3000,5200,3400,6600),'PW-02':(3000,9300,3400,10700),'PW-03':(3000,10700,3400,12100),
 'GPS-01':(8400,5400,10200,6000),'GPS-02':(10200,5400,12000,6000),'GPS-03':(12000,5400,13800,6000),
 'GPS-04':(8400,6000,10200,6600),'GPS-05':(10200,6000,12000,6600),'GPS-06':(12000,6000,13800,6600),
 'PE-01':(17600,6700,18000,8100),'PE-02':(17600,8100,18000,9500),'PE-03':(17600,9500,18000,10900),
 'FB-01':(9600,8900,11000,9400),'GA-01':(13800,9100,15800,10000),
 'D-01':(3000,3000,6800,8600),'D-02':(3000,8600,6800,13500),'Z-07':(3000,13500,11000,15000),'Z-06':(8400,4000,15000,7600),
 'Z-11':(15000,4000,18000,6500),'Z-08':(8400,7600,18000,11000),'Z-09':(0,0,1,1),'A-01':(6800,3000,8400,13500)})
MOVED={'PE-01':'Z-08','PE-02':'Z-08','PE-03':'Z-08','GA-01':'Z-08'}      # the shoe wall and the treadmill join the shoe area
# no round island in the doorway: the promo fixture becomes a rack on wheels, beside a low mannequin podium (new, holds no stock)
new.update({'PI-01':(4800,1500,6300,2100),'MP-01':(8000,1300,9200,2300),
 'PE-01':(17600,7500,18000,8900),'PE-02':(17600,8900,18000,10300),'PE-03':(17600,10300,18000,11700),
 'FB-01':(9600,9300,11000,9800),'GA-01':(13800,9500,15800,10400),'Z-06':(8400,4000,15000,7500),'Z-08':(8400,7500,18000,12000)})
# Bob, 2027-01-02: the 'not shop floor' strip becomes shop floor, with a second gondola run. NEW fixtures need stock and a plan.
new.update({'PW-01':(0,5200,400,6600),'PW-02':(0,9300,400,10700),'PW-03':(0,10700,400,12100),
 'D-01':(0,3000,6800,8600),'D-02':(0,8600,6800,13500),'Z-07':(0,13500,11000,15000)}); new.pop('Z-03',None)
NEWFIX=[]
for run,y0 in(('R3',3900),('R4',9300)):
    for u in(0,1):
        new[f'GB-{run}-U{u+1}']=(1800,y0+2000*u,2400,y0+2000*u+2000); new[f'GF-{run}-U{u+1}']=(2400,y0+2000*u,3000,y0+2000*u+2000)
        NEWFIX+=[f'GB-{run}-U{u+1}',f'GF-{run}-U{u+1}']
FTBOX={False:(11000,8000,18000,15000),True:(11000,12000,18000,15000)}
FIX=[c for c,z in Z.items() if z['zone_type']=='fixture']+[f'FR-0{k}' for k in range(1,6)]+['SV-01','MP-01']+NEWFIX
def faces(c,after):
    f=c.split('-')[0]
    if f=='GF': return 'E' if after else 'S'
    if f=='GB' and after: return 'W'
    if f=='GB' or c=='CO-IR': return 'N'
    if f=='PW': return 'E'
    if f=='PE': return 'W'
    if f=='CO': return 'S'
    if f=='SV': return 'W'
    if f=='MP': return ''
    if f=='PI' and after: return 'NS'
    if f=='FR': return 'S' if after else 'NSEW'
    if after: return {'GPS':'S' if c in('GPS-01','GPS-02','GPS-03') else 'N','ACC':'S','GA':'W','FB':'NS'}.get(f,'')
    return {'GPS':'NSEW','ACC':'NSEW','GA':'NS','FB':'EW'}.get(f,'')          # before: any side will do
def strip(r,s,d): x1,y1,x2,y2=r; return {'S':(x1,y1-d,x2,y1),'N':(x1,y2,x2,y2+d),'E':(x2,y1,x2+d,y2),'W':(x1-d,y1,x1,y2)}[s]
def ov(a,b): return a[0]<b[2] and b[0]<a[2] and a[1]<b[3] and b[1]<a[3]
WALL=[(-9e3,-9e3,0,3e4),(18e3,-9e3,3e4,3e4),(-9e3,-9e3,3e4,0),(-9e3,15e3,3e4,3e4)]   # outside
def walls(fl): return WALL+([] if fl is new else [(0,3000,3000,15000)])   # today's strip is closed to shoppers
def has(fl): return [c for c in FIX if c in fl]
def depth(c,fl,s):
    """clear floor in front of a face: how far out until something else is in the way, up to 3 m"""
    for d in range(50,3001,50):
        if any(ov(strip(fl[c],s,d),o) for o in walls(fl)+[fl[k] for k in has(fl) if k!=c]): return d-50
    return 3000
G=100
def dist(x,y,r): return math.hypot(max(r[0]-x,0,x-r[2]),max(r[1]-y,0,y-r[3]))
def reach(fl,width):
    """cells the middle of a walking gap of this width can reach from the door"""
    obs=walls(fl)+[fl[k] for k in has(fl)]
    def free(i,j):
        x,y=i*G+50,j*G+50
        return all(dist(x,y,o)>=width/2-50 for o in obs)
    ok={(i,j) for i in range(180) for j in range(150) if free(i,j)}
    st=[c for c in ok if c[1]*G<1000 and 4600<=c[0]*G<=9400]; seen=set(st); q=collections.deque(st)
    while q:
        i,j=q.popleft()
        for n in((i+1,j),(i-1,j),(i,j+1),(i,j-1)):
            if n in ok and n not in seen: seen.add(n); q.append(n)
    return seen
def report(name,fl,after):
    bad=[a+'/'+b for i,a in enumerate(has(fl)) for b in has(fl)[i+1:] if ov(fl[a],fl[b])]
    res={}
    r6,r9=reach(fl,600),reach(fl,900)
    for c in has(fl):
        fs=faces(c,after)
        if not fs: continue
        ds={s:depth(c,fl,s) for s in fs}; req=fs if after else max(ds,key=ds.get)
        d=min(ds[s] for s in req)
        def can(seen,w): return any(any(s_[0]<=i*G+50<=s_[2] and s_[1]<=j*G+50<=s_[3] for i,j in seen) for s_ in (strip(fl[c],s,w) for s in req))
        res[c]=(d,can(r6,900),can(r9,900))
    print(f'== {name}: overlaps {bad or "none"}')
    print('   under 900 mm to stand in front:',{c:v[0] for c,v in res.items() if v[0]<900} or 'none')
    print('   a 600 mm wide person cannot reach:',[c for c,v in res.items() if not v[1]] or 'none')
    print('   a 900 mm wide path does not reach:',[c for c,v in res.items() if not v[2]] or 'none')
    print('   shopped faces, smallest/median clear depth:',min(v[0] for v in res.values()),sorted(v[0] for v in res.values())[len(res)//2])
    return res
ro,rn=report('before',old,False),report('draft',new,True)
AREAS=['Z-01','D-01','D-02','Z-06','Z-07','Z-08','Z-09','Z-02','Z-11','A-01']
for i,a in enumerate(AREAS):
    for b in AREAS[i+1:]: assert 'Z-09' in(a,b) or not ov(new[a],new[b]),(a,b)
own={c:z.get('in_area_zone') for c,z in Z.items() if c in FIX}
own2=lambda c,fl:MOVED.get(c,own[c]) if fl is new else own[c]
cross=lambda fl:[c for c in own if own[c] in fl and not(fl[own2(c,fl)][0]<=fl[c][0] and fl[own2(c,fl)][1]<=fl[c][1] and fl[c][2]<=fl[own2(c,fl)][2] and fl[c][3]<=fl[own2(c,fl)][3])]
print('fixtures not wholly in their own region: before',cross(old),'draft',cross(new))
# drawing
NAME={'Z-01':'Entrance','D-01':'Hiking','D-02':'General','Z-06':'GPS cases','Z-07':'Accessories','Z-08':'Bench','Z-09':'Treadmill','Z-02':'Checkout','Z-11':'Service','A-01':''}
TINT={'Z-01':'#eef1f4','D-01':'#dcebdc','D-02':'#dde7f5','Z-06':'#f6ead2','Z-07':'#efe0ef','Z-08':'#e3ecec','Z-09':'#f3e1da','Z-02':'#eceaf4','Z-11':'#f3f3f3','A-01':'#9db8ea'}
def svg(fl,res,after,ox):
    s=.034; o=[f'<g transform="translate({ox},70) scale({s})">','<rect width="18000" height="15000" fill="#fff" stroke="#333" stroke-width="60"/>',
      ]
    if not after: o+=['<rect x="0" y="3000" width="3000" height="12000" fill="#d6d6d6"/>','<text x="1500" y="9000" font-size="380" fill="#555" text-anchor="middle">Not shop floor</text>']
    for a in AREAS:
        if a not in fl or (after and a=='Z-09'): continue
        x1,y1,x2,y2=fl[a]; o.append(f'<rect x="{x1}" y="{y1}" width="{x2-x1}" height="{y2-y1}" fill="{TINT[a]}" stroke="#8a8a8a" stroke-width="25" stroke-dasharray="120 90"/>')
    o.append(f'<rect x="11000" y="{FTBOX[after][1]}" width="7000" height="{15000-FTBOX[after][1]}" fill="#eef3f8" stroke="#8a8a8a" stroke-width="25"/>')
    for c in has(fl):
        if c not in res: continue
        fs=faces(c,after); ds={k:depth(c,fl,k) for k in fs}
        for k in (fs if after else max(ds,key=ds.get)):
            x1,y1,x2,y2=strip(fl[c],k,min(900,max(ds[k],120))); ok=ds[k]>=900
            o.append(f'<rect x="{x1}" y="{y1}" width="{x2-x1}" height="{y2-y1}" fill="{"#2e9e5b" if ok else "#d93a2b"}" fill-opacity="{.28 if ok else .75}"/>')
    for c in has(fl):
        x1,y1,x2,y2=fl[c]
        if c=='MP-01':
            o.append(f'<rect x="{x1}" y="{y1}" width="{x2-x1}" height="{y2-y1}" fill="#b9c0c7" stroke="#4a5560" stroke-width="40"/>'); continue
        if c.startswith('FR'):
            o.append(f'<rect x="{x1}" y="{y1}" width="{x2-x1}" height="{y2-y1}" fill="#8fa3b8" stroke="#fff" stroke-width="45"/>'); continue
        if c.startswith('PI') and not after: o.append(f'<circle cx="{(x1+x2)/2}" cy="{(y1+y2)/2}" r="{(x2-x1)/2}" fill="#4a5560"/>'); continue
        o.append(f'<rect x="{x1}" y="{y1}" width="{x2-x1}" height="{y2-y1}" fill="{"#0f8a8a" if c in NEWFIX else "#4a5560"}" stroke="#fff" stroke-width="30"/>')
    pos=({'Z-01':(5600,2850),'D-01':(900,3500),'D-02':(900,9000),'Z-06':(11000,4600),'Z-07':(9900,14400),'Z-08':(13000,11600),'Z-02':(14750,3750),'Z-11':(16000,4330)} if after else
         {'Z-01':(5500,2850),'D-01':(7000,3600),'D-02':(7000,7720),'Z-06':(4360,9300),'Z-07':(6520,9050),'Z-08':(10080,9300),'Z-09':(8240,9300),'Z-02':(14500,3980),'Z-11':(14500,6000)})
    for a,(x,y) in pos.items():
        t=({'Z-06':'Shoes (the GPS cases)','Z-08':'Shoe try-on, treadmill, shoe wall','Z-11':'Service desk'} if after else {}).get(a,NAME[a]); inside=not after and a in('Z-06','Z-07','Z-08','Z-09')
        o.append(f'<text x="{x}" y="{y}" font-size="330" font-weight="600" text-anchor="middle" fill="{"#fff" if inside else "#222"}">{t}</text>')
    o.append(f'<text x="14500" y="{12480 if after else 11600}" font-size="330" font-weight="600" text-anchor="middle" fill="#222">Fitting rooms</text>')
    if after:
        for x1,y1,x2,y2,t in((5900,8250,8400,8250,'2.5 m'),(400,7600,1800,7600,'1.4 m'),(3000,7600,4700,7600,'1.7 m'),(5000,7900,5000,9300,'1.4 m'),(10000,6600,10000,9300,'2.7 m'),(5300,13300,5300,14500,'1.2 m')):
            o.append(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="#111" stroke-width="35"/>'); v=x1==x2
            o.append(f'<text x="{x1+120 if v else (x1+x2)/2}" y="{(y1+y2)/2+110 if v else y1-120}" font-size="300" fill="#111" text-anchor="{"start" if v else "middle"}">{t}</text>')
    if after: o.append('<path d="M 7200 300 L 7600 3200 L 7600 13900 M 7600 8300 L 14400 8300 L 14400 3500 L 11900 3500 L 11900 1750 L 9600 1750 L 9600 700 L 9000 300" fill="none" stroke="#e07b00" stroke-width="70" stroke-dasharray="220 140"/>'); o.append('<text x="7600" y="11200" font-size="330" font-weight="600" fill="#12306e" text-anchor="middle" transform="rotate(-90 7600 11200) translate(0 -130)">Main aisle</text>')
    o.append('<line x1="4600" y1="0" x2="9400" y2="0" stroke="#fff" stroke-width="140"/><text x="7000" y="-180" font-size="330" text-anchor="middle" fill="#222">door</text></g>')
    return ''.join(o)
body=(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1290 640" font-family="-apple-system,Helvetica,Arial,sans-serif"><rect width="1290" height="640" fill="#fff"/>'
 '<text x="15" y="32" font-size="20" font-weight="700" fill="#111">Busan today</text><text x="662" y="32" font-size="20" font-weight="700" fill="#111">Busan draft</text>'
 +svg(old,ro,False,15)+svg(new,rn,True,662)+
 '<rect x="15" y="602" width="16" height="16" fill="#2e9e5b" fill-opacity=".4"/><text x="38" y="615" font-size="14" fill="#222">0.9 m or more to stand and look</text>'
 '<rect x="290" y="602" width="16" height="16" fill="#d93a2b"/><text x="313" y="615" font-size="14" fill="#222">less than 0.9 m</text>'
 '<rect x="450" y="602" width="16" height="16" fill="#4a5560"/><rect x="1060" y="602" width="16" height="16" fill="#0f8a8a"/><text x="1083" y="615" font-size="14" fill="#222">new gondola</text><text x="473" y="615" font-size="14" fill="#222">fixture (light blue: fitting stall)</text><text x="760" y="615" font-size="14" fill="#222">dashed grey: region</text><line x1="905" y1="610" x2="945" y2="610" stroke="#e07b00" stroke-width="2.5" stroke-dasharray="7 5"/><text x="953" y="615" font-size="14" fill="#222">main route</text></svg>')
open(f'{HERE}/busan-before-after.svg','w').write(body)
open(f'{HERE}/busan-before-after.html','w').write('<!doctype html><meta charset="utf-8"><title>Busan layout draft</title><style>body{margin:0;background:#fff}svg{width:100%;height:auto;display:block}</style>'+body)
json.dump({'units':'mm','status':'DRAFT, not applied anywhere','zones':{c:dict(zip(('x1','y1','x2','y2'),new[c])) for c in new if new[c]!=old.get(c)}},open(f'{HERE}/busan-draft.json','w'),indent=1)
