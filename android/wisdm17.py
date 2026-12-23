"""Convert the watch streams of UCI WISDM 507 to synchronized three-second samples.
Usage: python wisdm17.py build/wisdm17.zip. No study recordings are bundled."""
import numpy as np,zipfile,sys,io,struct,collections,hashlib
from pathlib import Path
p=Path(sys.argv[1] if len(sys.argv)>1 else 'build/wisdm17.zip')
with zipfile.ZipFile(p) as outer:inner=zipfile.ZipFile(io.BytesIO(outer.read("wisdm-dataset.zip")))
print(hashlib.sha256(p.read_bytes()).hexdigest())
def read(path):
    values=collections.defaultdict(list)
    for row in inner.read(path).decode().splitlines():
        a=row.strip().rstrip(';').split(',')
        if len(a)!=6 or a[1] not in ('D','E','F','G','K','Q'):continue
        try:values[a[1]].append([int(a[2])]+list(map(float,a[3:])))
        except ValueError:continue
    return {k:np.array(v) for k,v in values.items()}
counts=collections.Counter();seen=set();people=set()
with open('build/wisdm17.bin','wb') as out:
    for f in sorted(inner.namelist()):
        if 'raw/watch/accel/data_' not in f:continue
        who=int(f.split('_')[-3]);acc=read(f);gyro=read(f.replace('accel','gyro'))
        for key in sorted(acc.keys()&gyro.keys()):
            a,g=acc[key],gyro[key]
            if any((np.diff(s[:,0])<=0).any() or not np.isfinite(s).all() for s in (a,g)):continue
            start=max(a[0,0],g[0,0]);end=min(a[-1,0],g[-1,0])
            for t in np.arange(start,end-2.98e9,3e9):
                grid=t+np.arange(150)*2e7
                cols=[]
                for s in (a,g):
                    lo=max(0,np.searchsorted(s[:,0],t,side='right')-1);hi=np.searchsorted(s[:,0],grid[-1])
                    u=s[lo:hi+1]
                    if len(u)<2 or np.diff(u[:,0]).max()>1.6e8:break
                    for j in range(1,4):cols.append(np.interp(grid,u[:,0],u[:,j]))
                if len(cols)!=6:continue
                x=np.array(cols).T;x[:,:3]/=9.80665;x[:,3:]=np.rad2deg(x[:,3:])
                blob=x.astype('>f4').tobytes()
                digest=hashlib.sha256(blob).digest()
                if digest in seen:continue
                seen.add(digest);people.add(who)
                out.write(struct.pack('>ii',who,ord(key))+blob);counts[key]+=1
print(len(people),counts)
