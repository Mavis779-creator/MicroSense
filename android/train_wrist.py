"""Train a grouped wrist-only research baseline from ADAM-Sense v1 (CC BY 4.0).
Khan, Ghani & Anjum, https://doi.org/10.17632/6g6pxwjj48.1
No pocket signals, identifiers, timestamps or labels are used as predictors.
"""
import hashlib,json,struct,sys
from pathlib import Path
import numpy as np
import pandas as pd
import sklearn
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import StandardScaler
from sklearn.metrics import confusion_matrix,precision_recall_fscore_support
from sklearn.model_selection import GroupKFold

ROOT=Path(__file__).resolve().parent
CSV=Path(sys.argv[1]) if len(sys.argv)>1 else ROOT.parents[1]/'.tools/anxiety_dataset.csv'
digest=hashlib.sha256(CSV.read_bytes()).hexdigest()
assert digest=="9ae99022d4f95da8371900ee866684686f908664f451139def27ed60439872e5"
channels=['Ax_w','Ay_w','Az_w','Gx_w','Gy_w','Gz_w']
d=pd.read_csv(CSV,usecols=channels+['User','Activity','Time_w'])
raw=d[channels].to_numpy(dtype=np.float32)
# Respect trial boundaries and large gaps. Avoid overlap in evaluation and training.
cuts=(d.User!=d.User.shift())|(d.Activity!=d.Activity.shift())|(d.Time_w.diff()<0)|(d.Time_w.diff()>200)
bounds=np.r_[np.flatnonzero(cuts),len(d)]
starts=np.array([i for a,b in zip(bounds,bounds[1:]) for i in range(a,b-149,150)
                 if 2400<=d.Time_w.iat[i+149]-d.Time_w.iat[i]<=3600])
w=raw[starts[:,None]+np.arange(150)]
groups=d.User.to_numpy()[starts]
names=d.Activity.to_numpy()[starts]
y=(names=='nail_biting').astype('int32')
def features(windows):
    x=windows.astype(np.float64)
    x=np.concatenate([x,np.linalg.norm(x[:,:,:3],axis=2,keepdims=True),
                      np.linalg.norm(x[:,:,3:],axis=2,keepdims=True)],axis=2)
    diffs=[np.abs(x[:,k:]-x[:,:-k]).mean(1) for k in (1,5,15,35)]
    sd=x.std(1)
    return np.concatenate([x.mean(1),sd,np.ptp(x,axis=1),*diffs,
        *[v/(sd+1e-5) for v in diffs],
        np.abs(x-x.mean(1,keepdims=True)).max(1)/(sd+1e-5),
        np.abs(np.diff(x,axis=1)).max(1)/(diffs[0]+1e-5),
        np.abs(np.diff(x,n=2,axis=1)).mean(1)/(diffs[0]+1e-5)],axis=1).astype(np.float32)
# Average features causally. No labels used to decide how many prior windows to use.
F=features(w).astype(np.float64)
times=d.Time_w.to_numpy()
gaps=times[starts[1:]]-times[starts[:-1]+149]
reset=np.r_[True,(groups[1:]!=groups[:-1])|(np.diff(starts)!=150)|(gaps<0)|(gaps>200)]
depth=np.minimum(4,np.arange(len(F))-np.maximum.accumulate(np.where(reset,np.arange(len(F)),0))+1)
X=np.stack([F[i+1-k:i+1].mean(0) for i,k in enumerate(depth)])
cut=.25
def fit(train,test):
    scale=StandardScaler().fit(X[train])
    z=scale.transform(X).clip(-5,5)
    model=LogisticRegression(C=.1,max_iter=1000).fit(z[train],names[train])
    target=list(model.classes_).index("nail_biting")
    return model.predict_proba(z[test])[:,target],scale,model,target
def score(y,p):
    prec,rec,f,_=precision_recall_fscore_support(y,p,average='binary',zero_division=0)
    tn,fp,fn,tp=confusion_matrix(y,p,labels=[0,1]).ravel().tolist()
    return dict(tn=tn,fp=fp,fn=fn,tp=tp,precision=round(float(prec),5),recall=round(float(rec),5),f1=round(float(f),5))
def main():
    report=dict(dataset='ADAM-Sense v1',doi='10.17632/6g6pxwjj48.1',sha256=digest,
        sklearn=sklearn.__version__,numpy=np.__version__,rows=len(d),windows=len(y),users=len(set(groups)),
        channels=channels,threshold=cut,positive='nail_biting',window=150,stride=150,folds=[])
    pred=np.zeros(len(y),int)
    for train,test in GroupKFold(n_splits=5).split(X,y,groups):
        assert not set(groups[train]) & set(groups[test])
        pred[test]=fit(train,test)[0]>=cut
        report['folds'].append(dict(test_users=np.unique(groups[test]).tolist(),cut=cut,**score(y[test],pred[test])))
        print(report['folds'][-1],flush=True)
    report['pooled']=score(y,pred)
    report['by_activity']={k:dict(n=int(sum(names==k)),positive=int(pred[names==k].sum())) for k in sorted(set(names))}
    print(report['pooled'],report['by_activity'],flush=True)
    # Full refit for deployment. Only aggregate metrics are packaged.
    prob,scale,model,target=fit(slice(None),slice(None))
    report.update(kind='LR',threshold=cut,context=4,classes=model.classes_.tolist(),
                  context_counts=np.bincount(depth)[1:].tolist())
    with (ROOT/'assets/wrist.bin').open('wb') as f:
        f.write(b'MSW2')
        f.write(struct.pack('>HH',len(model.classes_),target))
        for arr in (scale.mean_,scale.scale_,model.intercept_,model.coef_):
            f.write(arr.astype('>f8').tobytes())
    report['bytes']=(ROOT/'assets/wrist.bin').stat().st_size
    (ROOT/'assets/wrist.json').write_text(json.dumps(report,indent=2),encoding='utf8')
    # Data-independent validation inputs only, never bundle raw participant traces.
    rng=np.random.default_rng(7)
    v=rng.normal(size=(32,150,6)).astype(np.float32)
    v[:,:,0:3]*=.1
    v[:,:,2]-=.95
    v[:,:,3:]*=16
    v[0]=0
    with (ROOT/'tests/wrist-reference.bin').open('wb') as f:
        for data,p in zip(v,model.predict_proba(scale.transform(features(v).astype(float)).clip(-5,5))[:,target]):
            f.write(data.astype('>f4').tobytes())
            f.write(struct.pack('>f',p))
    # Larger parity check on local windows, excluded from deliverables.
    (ROOT/'build').mkdir(exist_ok=True)
    with (ROOT/'build/wrist-local.bin').open('wb') as f:
        for data,p,k in zip(w,prob,depth):
            f.write(struct.pack(">B",k))
            f.write(data.astype('>f4').tobytes())
            f.write(struct.pack('>f',p))

if __name__=="__main__":
    main()
