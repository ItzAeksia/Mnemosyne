# Gathers labelled public photos, brand logos and made-up screenshots for MeasureTest.
import json,os,random,re,sys,urllib.request,zipfile,io,subprocess,concurrent.futures as f
from PIL import Image,ImageDraw,ImageFont
out=sys.argv[1];os.makedirs(out,exist_ok=True);r=random.Random(5)
urllib.request.urlretrieve('http://images.cocodataset.org/annotations/annotations_trainval2017.zip','/tmp/a.zip')
d=json.load(zipfile.ZipFile('/tmp/a.zip').open('annotations/instances_val2017.json'))
cat={c['id']:c['name'] for c in d['categories']};has={}
for a in d['annotations']:
    im=has.setdefault(a['image_id'],{});im[a['category_id']]=im.get(a['category_id'],0)+a['area']
size={i['id']:i['width']*i['height'] for i in d['images']}
ids=r.sample(sorted(size),500);rows=[]
def get(i):
    urllib.request.urlretrieve(f'http://images.cocodataset.org/val2017/{i:012d}.jpg',f'{out}/{i}.jpg')
with f.ThreadPoolExecutor(16) as p:list(p.map(get,ids))
for i in ids:
    # Only things big enough that a person would search for them.
    rows.append((f'{i}.jpg',[cat[c] for c,a in has.get(i,{}).items() if a>.04*size[i]]))
subprocess.run('npm pack simple-icons@13 --silent && tar xzf simple-icons-13*.tgz',shell=True,check=True,cwd='/tmp')
import cairosvg
for n in['spotify','youtube','whatsapp','instagram','facebook','netflix','paypal','ebay','nike','adidas','mcdonalds','starbucks','samsung','apple','toyota','bmw','playstation','discord','reddit','visa']:
    p=f'/tmp/package/icons/{n}.svg'
    if not os.path.exists(p):print('no logo',n);continue
    c='#%06x'%r.choice([0x1d8954,0xc81e1e,0x1f4fb0,0x222222]);cairosvg.svg2png(url=p,write_to='/tmp/l.png',output_width=300)
    m=Image.open('/tmp/l.png').getchannel('A');im=Image.new('RGB',(640,640),'white');im.paste(Image.new('RGB',m.size,c),(170,170),m);im.save(f'{out}/{n}.png')
    rows.append((f'{n}.png',['logo '+n]))
F=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',38)
W='your order has been confirmed delivery tomorrow meeting moved please reply thanks account settings balance update password code friday book table see you later train platform'.split()
for k in range(120):
    im=Image.new('RGB',(1080,2340),r.choice(['white','#111118','#f2f2f7']));dr=ImageDraw.Draw(im);y=120;c='#ddd' if im.getpixel((0,0))[0]<60 else '#222'
    dr.rectangle((0,0,1080,90),fill=r.choice(['#1d8954','#c81e1e','#1f4fb0','#333']))
    while y<2250:
        dr.text((50,y),' '.join(r.choices(W,k=r.randint(2,8))),fill=c,font=F);y+=r.choice([60,60,120])
    im.save(f'{out}/shot{k}.png');rows.append((f'shot{k}.png',[]))
seen={}
for _,c in rows:
    for x in c:seen[x]=seen.get(x,0)+1
open(f'{out}/truth.tsv','w').write('\n'.join(n+'\t'+','.join(x for x in c if x.startswith('logo') or seen[x]>=3) for n,c in rows)+'\n')
print(len(rows),'pictures',sum(v>=3 for v in seen.values()),'things')
