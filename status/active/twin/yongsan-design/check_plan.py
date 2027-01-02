"""Checks the saved plans against the drawing and the product files. Does not use plan.py."""
import csv,json,collections,glob,re
R=lambda n:list(csv.DictReader(open(n,encoding='utf-8'))); F={f['code']:f for f in json.load(open('yongsan.json'))['fixtures']}
real={r['ean'] for p in glob.glob('../../../../reference/data/chain/stores/*/assortment.csv') for r in csv.DictReader(open(p))}|{r['ean'] for r in R('yongsan-new-products.csv')}
J,M,S=R('yongsan-plan-january.csv'),R('yongsan-plan-week-of-15-february.csv'),R('yongsan-plan-spring.csv')
def most(f,lv):      # facings a level can take, from the drawing's sizes
    a,b,c,d=F[f]['rect']; w=max(c-a,d-b)*(2 if F[f]['kind']=='rack' or f=='HR-01' else 1)/1000; p=f[:2]
    return {'HS':6,'SR':6,'SD':6,'AW':2,'HW':5,'RW':5,'AB':2 if f[:3]=='ABE' or lv=='5' else 8,'IM':8}.get(p,25 if p in('HA','HB','RA','RB','HR') and lv=='1' else 5 if p in('HA','HB','RA','RB') else 2 if f=='RK-PACK' else 8)*w
for n,L in(('january',J),('15 february',M),('spring',S)):
    bad=[]; row=collections.Counter(); pos=collections.Counter((l['fixture'],l['level'],l['position']) for l in L); shelf={l['ean'] for l in L if l['role'] in('stock','clearance')}; janu={l['ean'] for l in J}
    bad+=[('same place twice',k) for k,v in pos.items() if v>1]
    for l in L:
        f=l['fixture']; row[f,l['level']]+=int(l['facings'])
        if f not in F: bad.append(('no such fixture',f))
        if l['ean'] not in real: bad.append(('unknown barcode',l['ean']))
        if n=='january' and l['season']=='summer': bad.append(('summer in January',l['name']))
        if n=='spring' and l['season']=='winter' and l['role']!='clearance': bad.append(('winter at full price in March',l['name']))
        if l['role']=='clearance' and (l['ean'] not in janu or l['season']!='winter'): bad.append(('odd clearance line',l['name']))
        if l['role'] in('worn','display shoe') and l['ean'] not in shelf: bad.append(('worn but not for sale',f,l['name']))
        if l['role']=='stock' and ((f[:2] in('HA','HB','HS','HW','HR') and l['sport']!='hiking') or (f[:2] in('RA','RB','RW','SD','SR') and l['sport']!='running')): bad.append(('wrong area',f,l['name']))
        if re.search(r'\bkids?\b',l['name'],re.I): bad.append(('kids',l['name']))
    bad+=[('shelf too full',k,v) for k,v in row.items() if F[k[0]]['kind'] not in('mann',) and k[0]!='SB-01' and not(k[0][:2]=='SD' and int(k[1])<5) and v>most(*k)+.01]
    bad+=[('empty fixture',c) for c,f in F.items() if f['kind'] in('rack','wall','gond','shoe','mann') and c not in {l['fixture'] for l in L}]
    print(n,'units',sum(int(l['quantity']) for l in L),'| faults',bad[:12] or 'none',len(bad) if bad else '')
tot=lambda L:collections.Counter({k:v for k,v in sum((collections.Counter({(l['fixture'],l['ean']):int(l['quantity'])}) for l in L),collections.Counter()).items()})
at=tot(J)
for x in R('yongsan-changeover.csv'):
    k=(x['fixture'],x['ean']); assert at[k]==int(x['units_before']),k; at[k]=int(x['units_after'])
print('January plus the changeover equals spring:',+at==+tot(S))
