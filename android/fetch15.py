import json,pathlib,urllib.request,concurrent.futures,csv
root=pathlib.Path('build/hold15')
repo='datasets/TemryL/hand-face-interactions'
def get(user):
    path='manual/user'+str(user)
    dest=root/str(user)
    dest.mkdir(exist_ok=True,parents=True)
    try:
        items=json.load(urllib.request.urlopen('https://huggingface.co/api/'+repo+'/tree/main/'+path,timeout=25))
        selected=[i['path'] for tag in ['ER','ET','GR'] for i in [s for s in items if s['path'].endswith(tag+'.csv')][:4]]
        for name in selected:
            f=dest/pathlib.Path(name).name
            if f.exists():continue
            try:
                data=urllib.request.urlopen('https://huggingface.co/'+repo+'/resolve/main/'+name,timeout=22).read()
                if len(data)>5000 and len(list(csv.reader(data.decode().splitlines())))==151:f.write_bytes(data)
            except Exception as ex:print(user,str(ex)[:45])
        print(user,len(selected),len(list(dest.glob('*.csv'))),flush=True)
    except Exception as ex:print(user,str(ex)[:120])
if __name__=='__main__':
    with concurrent.futures.ThreadPoolExecutor(5) as p:list(p.map(get,range(51,62)))
