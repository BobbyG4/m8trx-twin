"""Reads only the csv and the drawing's json: does not use plan.py."""
import csv,json,collections
L=list(csv.DictReader(open('yongsan-plan.csv'))); F={f['code']:f for f in json.load(open('yongsan.json'))['fixtures']}
bad=[]; row=collections.Counter(); pos=set(); per=collections.Counter()
for l in L:
    if l['fixture'] not in F: bad.append(('no such fixture',l['fixture']))
    k=(l['fixture'],l['level'],l['position'])
    if k in pos: bad.append(('same place twice',k))
    pos.add(k); row[k[:2]]+=int(l['facings'])
    if l['role']=='stock': per[l['ean']]+=int(l['facings'])
    if l['department'] not in('running','hike_camp'): bad.append(('wrong sport',l['name']))
    z=l['fixture'][:2]
    if l['role']=='stock' and ((z in('HA','HB','HS','HW','HR') and l['department']!='hike_camp') or (z in('RA','RB','RW','SD','SR') and l['department']!='running')): bad.append(('wrong area',l['fixture'],l['name']))
for (f,lv),n in row.items():
    a,b,c,d=F[f]['rect']; w=max(c-a,d-b)*(2 if F[f]['kind']=='rack' or f=='HR-01' else 1)/1000
    t={l['type'] for l in L if (l['fixture'],l['level'])==(f,lv)}; mx=w*(25 if n>10*w else 8)
    if F[f]['kind']!='mann' and n>mx+.01: bad.append(('shelf too full',f,lv,n))
shelf={l['ean'] for l in L if l['role']=='stock'}
print('most facings of one size',max(per.values())); print('worn or displayed but not sold from a shelf',sorted({l['name'] for l in L if l['role']!='stock' and l['ean'] not in shelf}) or 'none')
print('stock fixtures with nothing',[c for c,f in F.items() if f['kind'] in('rack','wall','gond','shoe','mann') and c not in {l['fixture'] for l in L}] or 'none'); print('faults',bad or 'none')
