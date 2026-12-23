"""Offline paired activity benchmarks. SmartFall Group, Texas State University and UTD-MHAD.
Never use either corpus as nail-biting positives. No motion files are distributed."""
from pathlib import Path
from collections import Counter
from datetime import datetime
import numpy as np,struct,hashlib
from sklearn.ensemble import ExtraTreesClassifier
from sklearn.metrics import accuracy_score,f1_score,confusion_matrix
from sklearn.model_selection import LeaveOneGroupOut
from utd20 import load
base=Path('build/smartRepo20/young')
def read(path):
    rows=[]
    for l in path.read_text(encoding="utf-8-sig").splitlines():
        if not l.strip():continue
        t,*v=l.split(',')
        rows.append([(datetime.fromisoformat(t)-datetime(2020,1,1)).total_seconds(),*map(float,v)])
    if len(rows)<60:raise ValueError("short stream")
    x=np.array(rows)
    if x.shape[1]!=4 or not np.isfinite(x).all():raise ValueError("malformed")
    # Keep only the longest continuous, timestamp-ordered run; never bridge gaps.
    dt=np.diff(x[:,0])
    run=max(np.split(x,1+np.flatnonzero((dt<0)|(dt>.16))),key=len)
    run=run[np.r_[True,np.diff(run[:,0])>0]]
    if len(run)<60:raise ValueError("gapped")
    return run
def interp(x,t):
    return np.array([np.interp(t,x[:,0],q) for q in x[:,1:].T]).T
def descriptor(x):
    return np.r_[x.mean(0),x.std(0),np.quantile(x,[.1,.9],axis=0).flatten(),
                 np.abs(np.diff(x,axis=0)).mean(0),np.diff(x,axis=0).std(0),
                 np.concatenate([v.mean(0) for v in np.array_split(x,3)])]
def smart():
    rows=[];reasons=Counter();seen=set()
    with open('build/negative20.bin','wb') as out:
        for line in Path('build/filter20.txt').read_text().splitlines():
            if '/skeleton/' not in line:continue
            name=Path(line).name
            try:
                a,g=[read(base/d/'watch'/name) for d in ['accelerometer','gyroscope']]
                path=base/'skeleton'/name
                if path.stat().st_size==0:raise ValueError('empty skeleton')
                z=np.loadtxt(path,delimiter=',',ndmin=2)
                if z.shape[1]!=96 or len(z)<90 or not np.isfinite(z).all():raise ValueError('bad skeleton')
                z=z.reshape(-1,32,3)
                if (np.linalg.norm(z,axis=2)<1).mean()>.02:raise ValueError('missing joints')
                first=max(a[0,0],g[0,0]);end=min(a[-1,0],g[-1,0])
                if end-first<3:raise ValueError('overlap below 3s')
                if abs((end-first)-len(z)/30)>max(2,.35*len(z)/30):raise ValueError('duration mismatch')
                t=(first+end)/2+np.arange(-75,75)*.02
                imu=np.c_[interp(a,t)/9.80665,np.rad2deg(interp(g,t))]
                mid=len(z)//2;z=z[mid-45:mid+45]
                digest=hashlib.sha256(imu.astype('>f4').tobytes()).digest()
                if digest in seen:raise ValueError('duplicate')
                seen.add(digest)
                u,k=int(name[1:3]),int(name[4:6])
                out.write(struct.pack('>ii',u,k)+imu.astype('>f4').tobytes())
                rows.append((u,k,imu,z))
            except ValueError as e:reasons[str(e)[:32]]+=1
    print('SmartFallMM filtered',reasons,flush=True)
    return rows
def bench(tag,rows):
    users,kinds,wrist,vision=zip(*rows)
    y=np.array(kinds);u=np.array(users)
    print(tag,'users',len(set(users)),'trials',len(y),'labels',Counter(kinds),flush=True)
    w=np.array([descriptor(x) for x in wrist])
    v=np.array([descriptor(((x-x[:,:1])/(1000 if x.shape[1]==32 else 1)).reshape(len(x),-1)) for x in vision])
    for name,x in [('imu',w),('skeleton',v),('fusion',np.c_[w,v])]:
        preds=np.empty_like(y)
        for fit,test in LeaveOneGroupOut().split(x,y,u):
            assert not set(u[fit]).intersection(u[test])
            model=ExtraTreesClassifier(n_estimators=96,random_state=20,n_jobs=2,class_weight='balanced',max_features=.15)
            model.fit(x[fit],y[fit]);preds[test]=model.predict(x[test])
        print(tag,name,'accuracy %.4f macroF1 %.4f'%(accuracy_score(y,preds),f1_score(y,preds,average='macro')),confusion_matrix(y,preds).tolist(),flush=True)
if __name__=='__main__':
    bench('SmartFallMM',smart())
    a=load('inertial');b=load('skeleton')
    assert len(a.keys()&b.keys())==192
    bench('UTD-MHAD',[(j,i,a[i,j,k],b[i,j,k].transpose(2,0,1)) for i,j,k in sorted(a.keys()&b.keys())])
