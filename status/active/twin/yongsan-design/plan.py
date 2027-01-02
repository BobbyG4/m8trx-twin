#!/usr/bin/env python3
"""Yongsan product plan, on paper: running and hiking goods the chain already sells, placed on the fixtures of design.py.
Shelf rules are the chain's own (scripts/build_store_model.py LEVEL_CLASS). Reads the repo, writes only into this folder."""
import contextlib,csv,collections,glob,io,json,os
with contextlib.redirect_stdout(io.StringIO()): import design as D
HERE=os.path.dirname(os.path.abspath(__file__)); ROOT=os.path.abspath(HERE+'/../../../..')
CH=ROOT+'/reference/data/chain/stores/'
E={}; dem=collections.Counter()
for p in [CH+'dec-kr-seoul/assortment.csv']+sorted(glob.glob(CH+'*/assortment.csv')):
    for r in csv.DictReader(open(p)): E.setdefault(r['ean'],r)
for p in glob.glob(CH+'*/model/demand.csv'):
    for r in csv.DictReader(open(p)): dem[r['ean']]+=float(r['units_per_day_weekday'])
ST=collections.defaultdict(list)
for r in E.values():
    if r['department'] in('running','hike_camp'): ST[r['handle']].append(r)
def sz(r):
    try: return (0,float(r['size_us']))
    except ValueError: return (1,['XS','S','M','L','XL','2XL','XXL','3XL'].index(r['size_us']) if r['size_us'] in('XS','S','M','L','XL','2XL','XXL','3XL') else 9)
for v in ST.values(): v.sort(key=lambda r:(r['color'],sz(r)))
sdem={h:sum(dem[r['ean']] for r in v) for h,v in ST.items()}
RULE={'shoe':(6,3),'fold':(5,6),'hang':(25,2),'peg':(8,6),'bulk':(2,2)}; FILL=.88; MAXF=6
lines=[]; cap=collections.Counter(); facs=collections.Counter(); used=set()
def pool(dep,types,f=lambda r:True): return sorted([h for h,v in ST.items() if h not in used and v[0]['department']==dep and v[0]['product_type'] in types and f(v[0])],key=lambda h:-sdem[h])
def W(c): r,sd,k,n=D.F[c]; w=max(r[2]-r[0],r[3]-r[1]); return w*(2 if k=='rack' or c=='HR-01' else 1)
def fill(fixtures,levels,goods,pl,maxf=MAXF):
    """whole size runs, best sellers first, along consecutive shelves; spare room becomes extra facings, at most maxf a size"""
    slots=[(c,l,int(W(c)/1000*RULE[goods][0]+1e-9)) for c in fixtures for l in levels]; room=sum(s[2] for s in slots)
    take=[]; n=0
    for h in pl:
        if n+len(ST[h])<=room: take.append(h); n+=len(ST[h])
    fac={r['ean']:1 for h in take for r in ST[h]}; spare=room-n
    while spare>0 and fac:
        ok=[e for e in fac if fac[e]<maxf]
        if not ok: break
        ok.sort(key=lambda e:-dem[e]/fac[e]); k=ok[:max(1,min(spare,len(ok)//4 or 1))]
        for e in k: fac[e]+=1
        spare-=len(k)
    for c,l,w in slots: cap[c]+=w*RULE[goods][1]; facs[c]+=w
    i=0; left=slots[0][2]; seq=0
    for h in take:
        used.add(h)
        for r in ST[h]:
            f=fac[r['ean']]
            while f:
                if not left: i+=1; left=slots[i][2]; seq=0
                g=min(f,left); seq+=1; c,l,_=slots[i]
                lines.append(dict(fixture=c,level=l,position=seq,ean=r['ean'],name=r['name_en'],color=r['color'],size=r['size_us'],type=r['product_type'],department=r['department'],facings=g,quantity=max(1,round(g*RULE[goods][1]*FILL)),price_usd=r['price_usd'],role='stock')); left-=g; f-=g
    return [h for h in pl if h not in take]
fx=lambda *p:[c for c in D.F if c.rsplit('-',1)[0] in p]
left={}
HANG={'Jacket','Down jacket','Parka','Padded Jacket','Rain Poncho','3 in 1 jacket','Softshell','Overalls','Windbreaker'}
top=pool('hike_camp',{'Down jacket','Parka'})[:2]; fill(['HR-01'],[1],'hang',top)
left['boots']=fill(fx('HS'),range(1,7),'shoe',pool('hike_camp',{'Shoes'})+pool('hike_camp',{'Snow boots'}))
left['hiking wall']=fill(fx('HW'),range(1,7),'fold',pool('hike_camp',{'Fleece','Pullover','Sweatshirt','T-shirt','Long-sleeved t-shirt','Leggings','Skort'}))
G=fx('HAW','HAE','HBW','HBE'); left['hiking jackets']=fill(G,[1],'hang',pool('hike_camp',HANG)); left['hiking trousers']=fill(G,[2,3],'fold',pool('hike_camp',{'Trousers/pants','Zip-Off Pants','Shorts'}))
RUNS=pool('running',{'Shoes'}); left['running shoes']=fill(fx('SRW','SRE'),range(1,7),'shoe',RUNS)
left['running shoes']=fill(fx('RW'),range(1,7),'shoe',left['running shoes']); left['running shoes']=fill(fx('SD'),[5,6,7,8],'shoe',left['running shoes'])
if not any(l['fixture'].startswith('SD') for l in lines): [cap.pop(c,0) or facs.pop(c,0) for c in fx('SD')]
R=fx('RAN','RAS','RBN','RBS'); left['running hang']=fill(R,[1],'hang',pool('running',{'Windbreaker','Jacket','Tank','T-shirt','Long-sleeved jersey','Long-sleeved t-shirt'})); left['running fold']=fill(R,[2,3],'fold',pool('running',{'Shorts','Trousers/pants'}))
fill(['RK-HAT'],range(1,6),'peg',pool('hike_camp',{'Hat','Cap','Glove liner'})); fill(['RK-SOCK'],range(1,6),'peg',pool('hike_camp',{'Socks'}))
packs=fill(['RK-PACK'],range(1,5),'bulk',pool('hike_camp',{'Backpack'}))
fill(['RK-CAP'],range(1,6),'peg',pool('running',{'Cap','Beanie','Socks'})); fill(['RK-BAG'],range(1,6),'peg',pool('running',{'Water bottle waist pack','Belt','Water bag'}))
small=sorted([h for h,v in ST.items() if h not in used and v[0]['category'] in('accessories',) ],key=lambda h:-sdem[h])
cheap=[h for h in small if float(ST[h][0]['price_usd'])<=20]; fill(fx('IM'),range(1,5),'peg',cheap[:16])
small=[h for h in small if h not in used]; left['accessories']=fill(fx('ABW','ABE'),range(1,7),'peg',small)
bulk=packs+sorted([h for h,v in ST.items() if h not in used and h not in packs and v[0]['category'] in('outdoor','bag_pack')],key=lambda h:-sdem[h]); left['camping']=fill(fx('AW'),range(1,6),'bulk',bulk)
# single display shoes: the front of the shoe display (4 shelves x 3 a bay, as in the photo) and the blocks on the platform
def one(c,l,p,h,role,want=None):
    v=ST[h]; r=next((x for x in v if x['size_us']==want),v[len(v)//2]); lines.append(dict(fixture=c,level=l,position=p,ean=r['ean'],name=r['name_en'],color=r['color'],size=r['size_us'],type=r['product_type'],department=r['department'],facings=1,quantity=1,price_usd=r['price_usd'],role=role)); cap[c]+=1; facs[c]+=1
allrun=sorted([h for h,v in ST.items() if v[0]['department']=='running' and v[0]['product_type']=='Shoes'],key=lambda h:-float(ST[h][0]['price_usd']))
k=0
for c in fx('SD'):
    for l in range(1,5):
        for p in(1,2,3): one(c,l,p,allrun[k%len(allrun)],'display shoe'); k+=1
for p,h in enumerate(allrun[:4],1): one('SB-01',1,p,h,'display shoe')
# each mannequin is its own fixture; one line per thing it wears, top to bottom
def find(text,ty): return next(h for h in sorted(ST,key=lambda h:-sdem[h]) if text in ST[h][0]['name_en'] and ST[h][0]['product_type']==ty)
OUT={'MN-01':[('Ultra-Light 5-Panel','Cap'),("Men's Run 500 Comfort Seamless",'T-shirt'),("Men's Run 500 2-in-1",'Shorts'),("Kipstorm Tempo Men's",'Shoes')],
     'MN-02':[('Forclaz MT500 UPF 50+','Hat'),("Men's Hiking Synthetic",'T-shirt'),("Men's MH500",'Jacket'),("Men's MT100 2-in-1",'Zip-Off Pants')],
     'MN-03':[("Women's 100 Long-Sleeved Half-Zip",'Long-sleeved jersey'),("Women's Run 100 Windproof",'Windbreaker'),("Women's Run 500 2-in-1",'Shorts'),("Kipride Max Women's",'Shoes')]}
onshelf={l['ean'] for l in lines if l['role']=='stock'}
def best(ty,sex): return next(h for h in sorted(ST,key=lambda h:-sdem[h]) if ST[h][0]['product_type']==ty and ST[h][0]['department']=='hike_camp' and (not sex or sex in ST[h][0]['name_en']) and 'Kid' not in ST[h][0]['name_en'] and any(r['ean'] in onshelf for r in ST[h]))
for m,items in OUT.items():
    hs=[find(*i) for i in items]
    if m=='MN-02': hs+=[best('Backpack',''),best('Shoes',"Men's")]
    for p,h in enumerate(hs,1): one(m,1,p,h,'worn',{'Shoes':'9' if m!='MN-03' else '7.5','Zip-Off Pants':'W33 L33'}.get(ST[h][0]['product_type'],'M'))
if __name__=='__main__':
    os.chdir(HERE); T=collections.defaultdict(lambda:[0,0,0,0,0])
    grp=lambda c:c.rsplit('-',1)[0] if not c.startswith(('RK','MN','SB','HR')) else c
    for c in cap: T[grp(c)][0]+=1; T[grp(c)][3]+=cap[c]; T[grp(c)][4]+=facs[c]
    for l in lines: T[grp(l['fixture'])][1]+=l['quantity']; T[grp(l['fixture'])][2]+=l['facings']
    print('group     fixtures units facings capacity fill%')
    for g,t in T.items(): print(f'{g:8} {t[0]:3} {t[1]:6} {t[2]:4}/{t[4]:4} {t[3]:6} {100*t[1]/t[3]:4.0f}%')
    print('total',len(lines),'lines',len({l["ean"] for l in lines}),'products',sum(l['quantity'] for l in lines),'units',sum(cap.values()),'capacity')
    print('left out',{k:len(v) for k,v in left.items() if v}); print('over capacity',[c for c in cap if sum(l['quantity'] for l in lines if l['fixture']==c)>cap[c]] or 'none')
    print('stock fixtures with no plan',[c for c,f in D.F.items() if f[2] in('rack','wall','gond','shoe','mann') and c not in cap])
    with open('yongsan-plan.csv','w',newline='') as f: w=csv.DictWriter(f,list(lines[0])); w.writeheader(); w.writerows(lines)
    print('styles',len({E[l['ean']]['handle'] for l in lines}),'| retail value on the floor $',round(sum(float(l['price_usd'])*l['quantity'] for l in lines)))
    for m in OUT: print(m,[(l['name'],l['size'],l['price_usd']) for l in lines if l['fixture']==m])
    import html
    WHAT=[('Running shoes',('SRW','SRE','RW'),'all 16 running shoe styles, in boxes, every size'),('Shoe display',('SD',),'one display shoe each, 12 a bay, front side'),('Platform shoe blocks',('SB-01',),'the 4 most expensive running shoes'),
      ('Running clothing',('RAN','RAS','RBN','RBS'),'tops and jackets on rails, shorts and trousers folded'),('Caps and bags racks',('RK-CAP','RK-BAG'),'running caps, socks, belts, bottles'),
      ('Hiking boots',('HS',),'best-selling hiking shoes'),('Hiking wall',('HW',),'fleece, T-shirts, leggings'),('Hiking runs',('HAW','HAE','HBW','HBE','HR-01'),'jackets on rails, trousers and shorts folded'),
      ('Hats, packs, socks racks',('RK-HAT','RK-PACK','RK-SOCK'),'hiking hats, backpacks, hiking socks'),('Accessories run',('ABW','ABE'),'gloves, poles, bottles and small kit'),('Right wall',('AW',),'camping kit and larger backpacks'),('By the checkout',('IM',),'small items at $20 or less'),('Mannequins',tuple(OUT),'one outfit each')]
    rows=''
    for n,gs,w in WHAT:
        ls=[l for l in lines if grp(l['fixture']) in gs or l['fixture'] in gs]; rows+=f"<tr><td><b>{n}</b><br><span>{w}</span></td><td>{len({E[l['ean']]['handle'] for l in ls})}</td><td>{len({l['ean'] for l in ls})}</td><td>{sum(l['quantity'] for l in ls):,}</td></tr>"
    allst={E[l['ean']]['handle'] for l in lines}; rows+=f"<tr class=t><td>Whole store (each product counted once)</td><td>{len(allst)}</td><td>{len({l['ean'] for l in lines})}</td><td>{sum(l['quantity'] for l in lines):,}</td></tr>"
    NM={'MN-01':'Runner, on the platform','MN-02':'Hiker, by the mountain panel','MN-03':'Runner, right front'}
    outs=''.join(f"<div><h3>{NM[m]}</h3><ol>"+''.join(f"<li>{html.escape(l['name'])} <span>{html.escape(l['size'])}, ${l['price_usd']}</span></li>" for l in lines if l['fixture']==m)+'</ol></div>' for m in OUT)
    svg=open('yongsan.svg').read()
    open('yongsan-plan.html','w').write(f"""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Yongsan product plan</title><style>body{{margin:0 auto;max-width:1100px;padding:20px;background:#fff;color:#1b1f23;font:15px/1.45 -apple-system,Helvetica,Arial,sans-serif}}svg{{width:100%;height:auto}}h2{{font-size:19px;margin:26px 0 8px}}h3{{font-size:15px;margin:0 0 4px}}span{{color:#5b6570}}table{{border-collapse:collapse;width:100%}}td,th{{padding:7px 10px;border-bottom:1px solid #dde2e7;text-align:right;vertical-align:top;font-variant-numeric:tabular-nums}}td:first-child,th:first-child{{text-align:left}}.t td{{font-weight:700}}.o{{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:20px}}ol{{margin:0;padding-left:20px}}</style>{svg}<h2>What goes where</h2><table><tr><th>Place</th><th>Styles</th><th>Products (size and color)</th><th>Units</th></tr>{rows}</table><h2>What each mannequin wears</h2><div class=o>{outs}</div></html>""")
