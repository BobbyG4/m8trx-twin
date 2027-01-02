#!/usr/bin/env python3
"""Yongsan through the seasons, on paper: the January floor, the spring floor (1 March) and the changeover between them.
Products: our own catalog (running, hiking, mountain; adults) plus yongsan-new-products.csv. Writes only into this folder.
Shelf rules start from scripts/build_store_model.py and are cut to these fixtures: shelves 470 deep, not 600, and 25 garments on a metre of rail."""
import contextlib,csv,collections,glob,html,io,os,re
with contextlib.redirect_stdout(io.StringIO()): import design as D
HERE=os.path.dirname(os.path.abspath(__file__)); CH=HERE+'/../../../../reference/data/chain/stores/'
RATE={'shoe':6,'fold':5,'hang':25,'peg':8,'bulk':2}; DEEP={'shoe':2,'fold':4,'hang':1,'peg':4,'bulk':2}; RACKPEG=3; FILL=.88; MAXF=4
HANG={'Jacket','Down jacket','Parka','Padded Jacket','Rain Poncho','Rain Jacket','3 in 1 jacket','Softshell','Overalls','Windbreaker','Midlayer'}
RUNHANG=HANG|{'Tank','T-shirt','Long-sleeved jersey','Long-sleeved t-shirt','Sweatshirt','Running vest'}
WINTER={'Down jacket','Parka','Padded Jacket','3 in 1 jacket','Snow boots','Gloves','Glove liner','Mittens','Beanie','Neck warmer','Snowshoe','Sweatshirt'}
SPRING={'Fleece','Pullover','Midlayer','Softshell','Windbreaker','Jacket','Rain Jacket','Rain Poncho','Overalls','Long-sleeved jersey','Long-sleeved t-shirt','Zip-Off Pants'}
SUMMER={'Shorts','Tank','Skort','Sandals','Hat','T-shirt','Tent','tent','Shelter','Hammock','Folding chair','Shower','Lantern'}
def season(t,n):
    if re.search(r'\bwarm\b|winter|snow|sherpa|fleece[- ]lined|fleece (hiking )?tights|SH\d00|MT500 merino wool (base|legging)|x-warm',n,re.I) and not re.search('warm weather',n,re.I): return 'winter'
    if t in WINTER: return 'winter'
    if 'erino' in n and t=='T-shirt': return 'all year'
    return 'spring/autumn' if t in SPRING else 'summer' if t in SUMMER else 'all year'
P={}; dem=collections.Counter()
for p in glob.glob(CH+'*/model/demand.csv'):
    for r in csv.DictReader(open(p)): dem[r['ean']]+=float(r['units_per_day_weekday'])
for p in [CH+'dec-kr-seoul/assortment.csv']+sorted(glob.glob(CH+'*/assortment.csv')):
    for r in csv.DictReader(open(p)):
        t,n=r['product_type'],r['name_en']
        if r['ean'] in P or r['department'] not in('running','hike_camp','climb') or re.search(r"\bkids?\b|kid.?s|ages \d",n,re.I): continue
        run=r['department']=='running'; c=r['category']
        k='shoe' if c=='footwear' and t!='Snowshoe' else 'hang' if c=='apparel' and t in(RUNHANG if run else HANG) else 'fold' if c=='apparel' else 'peg' if c=='accessories' else 'bulk'
        P[r['ean']]=dict(ean=r['ean'],name=n,color=r['color'],size=r['size_us'],type=t,sport='running' if run else 'hiking',shelf=k,season='all year' if run and t=='T-shirt' else season(t,n),source='our catalog',price=f"${r['price_usd']}",style=r['handle'],d=dem[r['ean']])
med=sorted(p['d'] for p in P.values())[len(P)//2]
for r in csv.DictReader(open(HERE+'/yongsan-new-products.csv',encoding='utf-8')):
    if r['ean'] in P: continue
    P[r['ean']]=dict(ean=r['ean'],name=r['name_en'],color=r['color'],size=r['size'],type=r['product_type'],sport='running' if 'Run' in r['name_en'] or 'Kiprun' in r['name_en'] else 'hiking',shelf=r['shelf'],season=r['season'],source='Decathlon Korea',price=f"₩{int(r['price_krw']):,}",style=f"{r['name_en']}|{r['model']}",d=med*1.5)
ST=collections.defaultdict(list)
for p in P.values(): ST[p['style']].append(p)
MULT={'january':{'winter':3,'all year':1,'spring/autumn':.5,'summer':0},'spring':{'winter':0,'all year':1,'spring/autumn':3,'summer':.4}}
fx=lambda *pre:[c for c in D.F if c in pre or c.rsplit('-',1)[0] in pre]
HIKE=('HAW','HAE','HBW','HBE'); RUN=('RAN','RAS','RBN','RBS')
def plan(ph,before=None):
    L=[]; cap=collections.Counter(); facs=collections.Counter(); used=set(); M=MULT[ph]; out={}
    def W(c): r,sd,k,n=D.F[c]; return max(r[2]-r[0],r[3]-r[1])*(2 if k=='rack' or c=='HR-01' else 1)/1000
    deep=lambda c,g:RACKPEG if g=='peg' and D.F[c][2]=='rack' else DEEP[g]
    weight=lambda p:1.3 if p['shelf']=='shoe' and p['season']=='winter' and ph=='january' else M[p['season']]      # ordinary hiking shoes sell all winter too
    score=lambda s:weight(ST[s][0])*sum(p['d'] for p in ST[s])/len(ST[s])**.5
    def pool(sport,shelf,f=lambda p:True): return sorted([s for s,v in ST.items() if s not in used and v[0]['sport'] in sport and v[0]['shelf']==shelf and M[v[0]['season']] and f(v[0])],key=lambda s:(-score(s),s))
    def fill(slots,g,pl,role='stock',cut='',maxf=MAXF):
        S=[(c,l,int(W(c)*RATE[g]+1e-9)) for c,ls in slots for l in ls]; room=sum(s[2] for s in S); take=[]; n=0
        for s in pl:
            if n+len(ST[s])<=room: take.append(s); n+=len(ST[s])
        fac={p['ean']:1 for s in take for p in ST[s]}; spare=room-n; top={p['ean']:1 if ph=='spring' and p['season']=='summer' and g in('hang','fold') else maxf for s in take for p in ST[s]}; w={p['ean']:(weight(p) or 1)*p['d'] for s in take for p in ST[s]}
        while spare>0:
            ok=[e for e in fac if fac[e]<top[e]]
            if not ok: break
            ok.sort(key=lambda e:(-w[e]/fac[e],e)); k=ok[:max(1,min(spare,len(ok)//4 or 1))]
            for e in k: fac[e]+=1
            spare-=len(k)
        for c,l,n_ in S: cap[c]+=n_*deep(c,g); facs[c]+=n_
        i=0; left=S[0][2]; seq=0
        for s in take:
            used.add(s)
            for p in ST[s]:
                f=fac[p['ean']]
                while f:
                    if not left: i+=1; left=S[i][2]; seq=0
                    a=min(f,left); seq+=1; c,l,_=S[i]; add(c,l,seq,p,a,max(1,round(a*deep(c,g)*FILL)),role,cut); left-=a; f-=a
        return [s for s in pl if s not in take]
    def add(c,l,pos,p,f,q,role,cut=''): L.append(dict(fixture=c,level=l,position=pos,ean=p['ean'],name=p['name'],color=p['color'],size=p['size'],type=p['type'],sport=p['sport'],season=p['season'],source=p['source'],facings=f,quantity=q,price=p['price'],price_cut=cut,role=role))
    hl=fx(*HIKE); hat=range(1,6)
    if ph=='spring':       # what is left of winter: one hiking run and the two lowest rows of one rack
        was={l['ean'] for l in before}; old=sorted([s for s,v in ST.items() if v[0]['season']=='winter' and any(p['ean'] in was for p in v)],key=lambda s:(-sum(p['d'] for p in ST[s]),s))
        cl=fx('HAW'); hl=[c for c in hl if c not in cl]; hat=range(1,4)
        fill([(c,[1]) for c in cl],'hang',[s for s in old if ST[s][0]['shelf']=='hang'],'clearance','50%',1); fill([(c,[2,3]) for c in cl],'fold',[s for s in old if ST[s][0]['shelf']=='fold'],'clearance','50%',1); fill([('RK-HAT',[4,5])],'peg',[s for s in old if ST[s][0]['shelf']=='peg'],'clearance','50%',1)
        for s in old: used.add(s)
    both=('running','hiking')
    out['running shoes']=fill([(c,range(1,7)) for c in fx('SRW','SRE')]+[(c,range(5,9)) for c in fx('SD')],'shoe',pool(['running'],'shoe'))
    out['boots']=fill([(c,range(1,7)) for c in fx('HS')],'shoe',pool(['hiking'],'shoe'))
    out['running rails']=fill([(c,[1]) for c in fx(*RUN)],'hang',pool(['running'],'hang')); out['running folded']=fill([(c,range(1,7)) for c in fx('RW')]+[(c,[2,3]) for c in fx(*RUN)],'fold',pool(['running'],'fold'))
    out['hiking rails']=fill([('HR-01',[1])]+[(c,[1]) for c in hl],'hang',pool(['hiking'],'hang')); out['hiking folded']=fill([(c,range(1,7)) for c in fx('HW')]+[(c,[2,3]) for c in hl],'fold',pool(['hiking'],'fold'))
    HEAD={'Hat','Cap','Beanie','Neck warmer','Headband'}
    fill([(c,range(1,5)) for c in fx('IM')],'peg',pool(['running'],'peg',lambda p:p['type'] =='Socks' and len(ST[p['style']])<=6),maxf=6)
    fill([('RK-HAT',hat)],'peg',pool(['hiking'],'peg',lambda p:p['type'] in HEAD or (ph=='january' and 'love' in p['type'])),maxf=6); fill([('RK-SOCK',range(1,6))],'peg',pool(['hiking'],'peg',lambda p:p['type']=='Socks'),maxf=6)
    fill([('RK-CAP',range(1,6))],'peg',pool(['running'],'peg',lambda p:p['type'] in HEAD|{'Gloves','Sleeves'} or (ph=='spring' and p['type']=='Socks')),maxf=6); fill([('RK-BAG',range(1,6))],'peg',pool(['running'],'peg',lambda p:p['type'] not in HEAD|{'Socks','Gloves'}),maxf=6)
    out['small items']=fill([(c,range(1,5)) for c in fx('ABW')],'peg',pool(both,'peg'),maxf=6)
    out['packs']=fill([('RK-PACK',range(1,5))]+[(c,range(1,6)) for c in fx('ABE')]+[(c,[5]) for c in fx('ABW')],'bulk',pool(['hiking'],'bulk',lambda p:p['type']=='Backpack')); out['large']=fill([(c,range(1,6)) for c in fx('AW')],'bulk',pool(both,'bulk'))
    # display shoes and mannequins: single items, each also on a shelf
    sold={l['ean'] for l in L if l['role']=='stock'}; lasting={l['ean'] for l in L if l['role']=='stock' and not l['fixture'].startswith('HAW')}   # HAW empties first, so no mannequin wears from it
    def one(c,l,pos,s,role,want):
        v=[p for p in ST[s] if p['ean'] in sold]; p=next((x for w in want for x in v if re.match(rf'{w}(\b|$)',x['size'])),v[len(v)//2]); add(c,l,pos,p,1,1,role); cap[c]+=1; facs[c]+=1
    shoes=sorted([s for s in used if ST[s][0]['sport']=='running' and ST[s][0]['shelf']=='shoe' and ST[s][0]['ean'] in sold],key=lambda s:(-float(ST[s][0]['price'][1:]),s)); k=0
    for c in fx('SD'):
        for l in range(1,5):
            for q in(1,2,3): one(c,l,q,shoes[k%len(shoes)],'display shoe',['9','7.5']); k+=1
    for q,s in enumerate(shoes[:4],1): one('SB-01',1,q,s,'display shoe',['9','7.5'])
    def wear(c,sport,sex,types):
        for q,(ty,pat) in enumerate(types,1):
            cand=[s for s in used if ST[s][0]['ean'] in lasting and ST[s][0]['type'] in ty.split(',') and (not sport or ST[s][0]['sport']==sport) and re.search(pat,ST[s][0]['name'],re.I) and not re.search(r"\bwomen" if sex=='m' else r"\bmen",ST[s][0]['name'],re.I)]
            if not cand: raise SystemExit(f'{ph} {c}: nothing on the floor for {ty} {pat}')
            one(c,1,q,max(cand,key=lambda s:(score(s),s)),'worn',['9','M','W32'] if sex=='m' else ['7.5','M','W30'])
    if ph=='january':
        wear('MN-01','running','m',[('Beanie',''),('Long-sleeved t-shirt','warm'),('Running vest','padded'),('Gloves',''),('Leggings,Trousers/pants','warm'),('Shoes','')])
        wear('MN-02','hiking','m',[('Beanie',''),('Down jacket,Parka,3 in 1 jacket',r'^(?!.*vest)'),('Gloves',''),('Trousers/pants','snow|warm|water'),('Backpack',''),('Shoes,Snow boots','warm')])
        wear('MN-03','running','w',[('Headband','warm'),('Jacket','warm'),('Gloves',''),('Leggings','warm'),('Shoes','')])
    else:
        wear('MN-01','running','m',[('Cap','cap'),('T-shirt',''),('Windbreaker,Running vest','wind'),('Leggings,Trousers/pants',''),('Shoes','')])
        wear('MN-02','hiking','m',[('Cap,Hat',''),('T-shirt',''),('Jacket,Softshell',''),('Trousers/pants,Zip-Off Pants',''),('Backpack',''),('Shoes','')])
        wear('MN-03','running','w',[('Cap','visor|cap'),('Long-sleeved t-shirt','half-zip'),('Leggings','comfort'),('Shoes','')])
    return L,cap,facs,{k:len(v) for k,v in out.items() if v}
if __name__=='__main__':
    os.chdir(HERE); J,jc,jf,jo=plan('january'); S,sc,sf,so=plan('spring',J)
    def save(n,rows):
        with open(n,'w',newline='\n',encoding='utf-8') as f: w=csv.DictWriter(f,list(rows[0]),lineterminator='\n'); w.writeheader(); w.writerows(rows)
    save('yongsan-plan-january.csv',J); save('yongsan-plan-spring.csv',S)
    grp=lambda c:c.rsplit('-',1)[0] if not c.startswith(('RK','MN','SB','HR')) else c
    for n,L,cp,fc,o in(('JANUARY',J,jc,jf,jo),('SPRING',S,sc,sf,so)):
        u=sum(l['quantity'] for l in L); print(f"\n{n}: {len({P[l['ean']]['style'] for l in L})} styles, {len({l['ean'] for l in L})} products, {u} units; by season",dict(collections.Counter({s:sum(l['quantity'] for l in L if l['season']==s) for s in('winter','spring/autumn','summer','all year')})),'| from Korea',len({l['ean'] for l in L if l['source']!='our catalog'}),'| clearance units',sum(l['quantity'] for l in L if l['role']=='clearance'),'| styles that did not fit',o)
        g=collections.defaultdict(lambda:[0,0]);
        for c in fc: g[grp(c)][1]+=fc[c]
        for l in L: g[grp(l['fixture'])][0]+=l['facings']
        print('   shelf space used:',' '.join(f'{k} {100*a//b}%' for k,(a,b) in g.items()))
        for m in('MN-01','MN-02','MN-03'): print('  ',m,[(l['name'],l['size'],l['season']) for l in L if l['fixture']==m])
    # the changeover: two Monday plans, running first, hiking a week later; winter is cut 30% in place from 18 January
    STEP1=('RAN','RAS','RBN','RBS','RW','RK-CAP','RK-BAG','IM','HAW','MN-01','MN-03','SRW','SRE','SD','SB-01')
    first=lambda c:grp(c) in STEP1; MID=[l for l in S if first(l['fixture'])]+[l for l in J if not first(l['fixture'])]; save('yongsan-plan-week-of-15-february.csv',MID)
    def at(L):
        d=collections.Counter()
        for l in L: d[l['fixture'],l['ean']]+=l['quantity']
        return d
    X=[]
    for day,a,b in(('2027-02-15',at(J),at(MID)),('2027-02-22',at(MID),at(S))):
        for f,e in sorted(set(a)|set(b)):
            x,y=a[f,e],b[f,e]
            if x!=y: X.append(dict(date=day,fixture=f,ean=e,name=P[e]['name'],size=P[e]['size'],season=P[e]['season'],action='put on' if not x else 'take off' if not y else 'more' if y>x else 'fewer',units_before=x,units_after=y))
    save('yongsan-changeover.csv',X)
    for day in('2027-02-15','2027-02-22'):
        v=[x for x in X if x['date']==day]; print(f"\n{day}: {len({x['fixture'] for x in v})} fixtures change, {sum(max(0,x['units_before']-x['units_after']) for x in v)} units off, {sum(max(0,x['units_after']-x['units_before']) for x in v)} units on")
    # the page
    SC={'winter':'#3f78c5','spring/autumn':'#4f9d4a','summer':'#e08a1e','all year':'#8a939c','clearance':'#c43d3d'}
    def floor(L,title):
        main={}
        for c in D.F:
            k=collections.Counter()
            for l in L:
                if l['fixture']==c: k['clearance' if l['role']=='clearance' else l['season']]+=l['quantity']
            main[c]=k
        s=.036; o=[f'<svg viewBox="0 0 715 {int(D.D*s)+62}" role="img" aria-label="{title}"><text x="18" y="22" font-size="17" font-weight="700" fill="#111">{title}</text><g transform="translate(18,44) scale({s})">']
        o.append(f'<rect width="{D.W}" height="{D.D}" fill="#f6f7f8"/><rect x="{D.BACK[0]}" y="{D.BACK[1]}" width="{D.BACK[2]-D.BACK[0]}" height="{D.BACK[3]-D.BACK[1]}" fill="#d9dcdf"/><rect x="6800" y="3600" width="5700" height="2900" rx="1400" fill="none" stroke="#2456c9" stroke-width="380" stroke-opacity=".16"/><path d="M 0 0 V {D.D} H {D.W} V 0" fill="none" stroke="#333" stroke-width="80"/>')
        for c,(r,sd,k,n) in D.F.items():
            w,h=r[2]-r[0],r[3]-r[1]; m=main[c]; t=sum(m.values())
            if k=='mann':
                f=SC[max(m,key=m.get)]; o.append(f'<ellipse cx="{r[0]+w/2}" cy="{r[1]+h/2}" rx="340" ry="240" fill="{f}" stroke="#111" stroke-width="45"/>'); continue
            if not t: o.append(f'<rect x="{r[0]}" y="{r[1]}" width="{w}" height="{h}" fill="#cfd4d9" stroke="#fff" stroke-width="28"/>'); continue
            q=0
            for sn in SC:                      # each fixture is split by what share of its stock belongs to each season
                if m[sn]:
                    z=m[sn]/t; o.append(f'<rect x="{r[0]+(q*w if w>=h else 0):.0f}" y="{r[1]+(0 if w>=h else q*h):.0f}" width="{z*w if w>=h else w:.0f}" height="{h if w>=h else z*h:.0f}" fill="{SC[sn]}"/>'); q+=z
            o.append(f'<rect x="{r[0]}" y="{r[1]}" width="{w}" height="{h}" fill="none" stroke="#fff" stroke-width="28"/>')
        for x,y,t in((3000,3250,'HIKING'),(9650,2150,'RUNNING SHOES'),(9300,8650,'RUNNING CLOTHING'),(15600,8150,'CHECKOUT'),(11750,9800,'FITTING ROOMS')): o.append(f'<text x="{x}" y="{y}" font-size="330" font-weight="600" text-anchor="middle" fill="#222">{t}</text>')
        return ''.join(o)+'</g></svg>'
    AREA=[('Running shoes',('SRW','SRE','SD','SB-01')),('Running clothing',('RAN','RAS','RBN','RBS','RW')),('Running caps, gloves, belts, socks',('RK-CAP','RK-BAG','IM')),('Hiking shoes and boots',('HS',)),('Hiking clothing',('HAW','HAE','HBW','HBE','HR-01','HW')),('Hats, socks, packs on the front racks',('RK-HAT','RK-SOCK','RK-PACK')),('Accessories and large items',('ABW','ABE','AW'))]
    KIND=('winter','spring/autumn','summer','all year'); rows=''
    for n,g in AREA+[('Whole store',None)]:
        cell=lambda L,k:sum(l['quantity'] for l in L if (g is None or grp(l['fixture']) in g) and l['season']==k)
        rows+=f"<tr{' class=t' if g is None else ''}><td>{n}</td>"+''.join(f"<td>{cell(J,k):,}</td>" for k in KIND)+''.join(f"<td{' class=b' if i==0 else ''}>{cell(S,k):,}</td>" for i,k in enumerate(KIND))+'</tr>'
    NM={'MN-01':'Runner on the platform','MN-02':'Hiker by the mountain panel','MN-03':'Runner at the right front'}
    def outfit(L,m): return '<ul>'+''.join(f"<li>{html.escape(l['name'])} <span>{html.escape(l['size'])}, {l['price']}</span></li>" for l in L if l['fixture']==m)+'</ul>'
    outs=''.join(f'<tr><td><b>{NM[m]}</b></td><td>{outfit(J,m)}</td><td>{outfit(S,m)}</td></tr>' for m in NM)
    key=''.join(f'<span class=k><i style="background:{c}"></i>{n if n!="clearance" else "winter clearance"}</span>' for n,c in SC.items())
    mv=lambda day,up:sum(max(0,(x['units_after']-x['units_before'])*(1 if up else -1)) for x in X if x['date']==day)
    fxn=lambda day:len({x['fixture'] for x in X if x['date']==day}); clr=sum(l['quantity'] for l in S if l['role']=='clearance')
    open('yongsan-plan.html','w',encoding='utf-8').write(f"""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Yongsan: January to spring</title><style>body{{margin:0 auto;max-width:1180px;padding:24px;background:#fff;color:#1b1f23;font:15px/1.5 -apple-system,Helvetica,Arial,sans-serif}}h1{{font-size:24px;margin:0 0 4px}}h2{{font-size:19px;margin:30px 0 8px}}p{{margin:0 0 12px;max-width:75ch}}svg{{width:100%;height:auto;display:block}}.m{{display:grid;grid-template-columns:repeat(auto-fit,minmax(440px,1fr));gap:18px}}.k{{display:inline-flex;align-items:center;margin:0 18px 6px 0}}.k i{{width:14px;height:14px;margin-right:7px}}table{{border-collapse:collapse;width:100%}}th,td{{padding:7px 9px;border-bottom:1px solid #dde2e7;text-align:right;vertical-align:top;font-variant-numeric:tabular-nums}}th{{font-weight:600}}td:first-child,th:first-child{{text-align:left}}.t td{{font-weight:700}}.b{{border-left:2px solid #9aa4ae}}.o td,.o th{{text-align:left}}ul{{margin:0;padding-left:18px}}li span{{color:#5b6570}}@media(max-width:560px){{.m{{grid-template-columns:1fr}}.w{{overflow-x:auto}}}}</style>
<h1>Decathlon Yongsan (demo): January to spring</h1><p>A plan on paper. Each fixture is split by the season of the stock on it.</p><div>{key}</div><div class=m>{floor(J,'January')}{floor(S,'1 March')}</div>
<h2>The changeover</h2><table class=o><tr><th>When</th><th>What happens</th></tr><tr><td>Mon 18 January</td><td>Winter goods cut by 30%, where they hang.</td></tr><tr><td>Mon 15 February</td><td>Running moves to spring. One hiking run becomes winter clearance at 50% off. {fxn('2027-02-15')} fixtures change: {mv('2027-02-15',0):,} units off, {mv('2027-02-15',1):,} on.</td></tr><tr><td>Mon 22 February</td><td>Hiking and accessories move to spring. {fxn('2027-02-22')} fixtures change: {mv('2027-02-22',0):,} units off, {mv('2027-02-22',1):,} on.</td></tr><tr><td>Mon 1 March</td><td>Spring floor complete. {clr:,} winter units left in clearance.</td></tr></table>
<h2>Units on the floor, by season</h2><div class=w><table><tr><th></th><th colspan=4 style="text-align:center">January</th><th colspan=4 class=b style="text-align:center">1 March</th></tr><tr><th>Area</th><th>Winter</th><th>Spring, autumn</th><th>Summer</th><th>All year</th><th class=b>Winter</th><th>Spring, autumn</th><th>Summer</th><th>All year</th></tr>{rows}</table></div>
<h2>What each mannequin wears</h2><div class=w><table class=o><tr><th></th><th>January</th><th>1 March</th></tr>{outs}</table></div></html>""")
