"""Validate locally exported JSONL and compare subject-held-out learning. No video or IDs in reports."""
import sys, json, uuid, hashlib
from collections import Counter
from pathlib import Path
import numpy as np

def check(flag):
    if not flag: raise ValueError("invalid paired sample")

def parse(row):
    check(row['schema']==1 and row['side'] in ('L','R') and row['label'] in (0,4,7,8,11,15))
    subject=str(uuid.UUID(row['participant']))
    key=str(uuid.UUID(row['id']))
    check(0<=row['rttMs']<=500)
    x=np.array(row['imu'],dtype=float).reshape(150,6)
    check(np.isfinite(x).all())
    frames=row['frames']
    check(len(frames)>=6 and all(len(f) in (1,5,8) and np.isfinite(f).all() for f in frames))
    t=np.array([f[0] for f in frames])
    check(-3000<=t[0]<=-2400 and t[-1]==0 and np.all((np.diff(t)>0)&(np.diff(t)<=750)))
    faces=[v for v in frames if len(v)>=5]
    hands=[v for v in frames if len(v)==8]
    check(len(faces)*2>=len(frames) and len(faces)==row['faceFrames'] and len(hands)==row['handFrames'])
    for f in hands:
        check(f[1]>0 and abs(np.hypot(f[3]-f[5],f[4]-f[6])/f[1]-f[7])<.001)
    dist=np.array([v[-1] for v in hands] or [5.])
    vision=[len(hands)/len(frames),*(np.quantile(dist,[0,.25,.5,.75,1])),dist.std(),
            np.mean(dist<.48),np.mean(np.abs(np.diff(dist))) if len(dist)>1 else 0]
    magnitudes=np.column_stack((x,np.linalg.norm(x[:,:3],axis=1),np.linalg.norm(x[:,3:],axis=1)))
    wrist=np.r_[magnitudes.mean(0),magnitudes.std(0),np.diff(magnitudes,axis=0).std(0),
                np.quantile(magnitudes,[.1,.5,.9],axis=0).flatten(),magnitudes.reshape(6,25,8).std(1).flatten()]
    return key,subject,row['label'],wrist,vision,hashlib.sha256(x.tobytes()).digest()

def evaluate(files):
    samples=[];seen=set();signals=set();rejected=duplicates=0
    for file in files:
        with open(file,encoding="utf-8-sig") as src:
            for line in src:
                try:
                    r=parse(json.loads(line))
                except (ValueError,TypeError,KeyError,IndexError,AttributeError,OverflowError):
                    rejected+=1;continue
                if r[0] in seen or r[-1] in signals:duplicates+=1;continue
                seen.add(r[0]);signals.add(r[-1]);samples.append(r)
    print("accepted",len(samples),"invalid",rejected,"duplicates",duplicates)
    users=np.array([r[1] for r in samples]);labels=np.array([r[2] for r in samples],int)
    print("participants",len(set(users)),"labels",dict(Counter(labels.tolist())))
    if len(set(users))<3 or any(len(set(users[labels==k]))<2 for k in (0,7,8,15)):
        print("Insufficient participant coverage. No performance estimate.");return
    from sklearn.ensemble import ExtraTreesClassifier
    from sklearn.model_selection import LeaveOneGroupOut
    w=np.array([r[3] for r in samples]);v=np.array([r[4] for r in samples])
    y=labels==0
    for name,x in [('wrist',w),('paired',np.column_stack((w,v)))]:
        pred=np.zeros(len(y),bool)
        for train,test in LeaveOneGroupOut().split(x,y,users):
            check(set(users[train]).isdisjoint(users[test]))
            model=ExtraTreesClassifier(n_estimators=150,min_samples_leaf=2,random_state=1903,class_weight="balanced")
            model.fit(x[train],y[train]);pred[test]=model.predict_proba(x[test])[:,1]>=.5
        tp=int((pred&y).sum())
        print(name,"precision",tp/int(pred.sum()) if pred.any() else "undefined","recall",tp/int(y.sum()))
        for k in sorted(set(labels.tolist())):
            if k:print("negative",k,"false",int(pred[labels==k].sum()),"of",int((labels==k).sum()))

if __name__=='__main__':
    if len(sys.argv)<2:raise SystemExit("python paired19.py FILE.jsonl [FILE2.jsonl ...]")
    evaluate(sys.argv[1:])
