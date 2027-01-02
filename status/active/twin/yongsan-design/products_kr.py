"""Turns saved decathlon.co.kr product pages into yongsan-new-products.csv. usage: python3 -I products_kr.py <folder with pages/>
Regular price in won (not the sale price), barcode, size, color and the photo's address. The photos belong to Decathlon; none is copied."""
import csv,json,os,re,sys,glob
src=sys.argv[1]; ns={}; exec(open(os.path.dirname(os.path.abspath(__file__))+'/styles_kr.py',encoding='utf-8').read(),ns); ROWS={r[0]:r for r in ns['ROWS']}
here=os.path.dirname(os.path.abspath(__file__)); own={r['ean'] for p in glob.glob(here+'/../../../../reference/data/chain/stores/*/assortment.csv') for r in csv.DictReader(open(p))}
def walk(o):
    if isinstance(o,dict):
        yield o
        for v in o.values(): yield from walk(v)
    elif isinstance(o,list):
        for v in o: yield from walk(v)
out=[]; seen=set(); empty=[]
for f in sorted(glob.glob(src+'/pages/*.html')):
    mid=os.path.basename(f)[:-5]; h=open(f,encoding='utf-8').read(); n0=len(out)
    for t in re.findall(r'<script[^>]*>(.*?)</script>',h,re.S):
        if '"ean"' not in t or '"pageProps"' not in t: continue
        for m in walk(json.loads(t)):
            if str(m.get('modelId'))!=mid or not isinstance(m.get('items'),list) or 'shortname' not in m: continue
            slug=m['shortname'].rsplit('-',1)[0]; r=ROWS.get(slug)
            if not r: continue
            col=next((x.get('value') for x in walk(m) if 'COLO' in str(x.get('propertyID','')).upper() and x.get('value')),'')
            for it in m['items']:
                e=it.get('ean') or ''
                if len(e)!=13 or e in seen: continue
                seen.add(e); img=next((i['url'] for i in it.get('images',[]) if i.get('type')=='PRODUCT'),next((i['url'] for i in it.get('images',[])),''))
                out.append(dict(ean=e,item_cd=it.get('itemId',''),model=mid,name_en=r[1],name_ko=m['name'],brand=m.get('brand',{}).get('name',''),product_type=r[2],shelf=r[3],season=dict(W='winter',M='spring/autumn',S='summer',A='all year')[r[4]],size=(it.get('size') or 'One size').replace('단일 사이즈','One size').replace('[짧은 기장]','(short)').replace('[긴 기장]','(long)').strip(),color=col,price_krw=int(it.get('oldPrice') or it.get('currentPrice') or 0),image=img,already_ours=e in own))
    if len(out)==n0: empty.append(mid)
with open(here+'/yongsan-new-products.csv','w',newline='\n') as f: w=csv.DictWriter(f,list(out[0]),lineterminator='\n'); w.writeheader(); w.writerows(out)
st={r['name_en'] for r in out}; print('pages',len(glob.glob(src+'/pages/*.html')),'styles',len(st),'products',len(out),'| no price',sum(not r['price_krw'] for r in out),'no photo',sum(not r['image'] for r in out),'no color',sum(not r['color'] for r in out),'already ours',sum(r['already_ours'] for r in out))
print('chosen styles with nothing',sorted({r[1] for r in ROWS.values()}-st)); print('pages with nothing',empty)
def ok(e): return (10-sum(int(c)*(3 if i%2 else 1) for i,c in enumerate(e[:12]))%10)%10==int(e[12])
print('bad barcode check digit',[r['ean'] for r in out if not ok(r['ean'])] or 'none')
for r in out[:3]: print(r)
