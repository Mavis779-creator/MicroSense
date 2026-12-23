"""Causal single-window evidence. Uses the disjoint calibration and grouped splits in train09."""
from train09 import *
from sklearn.ensemble import ExtraTreesClassifier
from sklearn.metrics import average_precision_score
def fit13(tr,te):
    base=np.intersect1d(tr,unique)
    sc=StandardScaler().fit(F[base])
    z=sc.transform(F).clip(-5,5)
    centers=np.stack([z[refs-k] for k in range(4)]).mean(0)
    delta=np.abs(z[:,None]-centers)
    dist=(delta*np.r_[np.ones(3)*10,np.ones(109)]).mean(2)
    pos=dist[:,0]; neg=dist[:,1:].min(1)
    diff=delta[:,0]
    block=np.stack([delta[:,:,i:i+8].mean(2) for i in range(0,112,8)],axis=2)
    bs=block[:,0];bn=block[:,1:].min(1)
    g=F[:,:3]/np.maximum(np.linalg.norm(F[:,:3],axis=1,keepdims=True),1e-8)
    angles=np.stack([np.sum(g[:,None]*g[refs-k],axis=2) for k in range(4)])
    angle=np.degrees(np.arccos(angles.max(0).clip(-1,1)))
    pa=angle[:,0];na=angle[:,1:].min(1)
    # Relative multiplicative change of movement amplitude compared to personal references
    intensity=np.log(.001+F[:,8:16])
    profile=np.stack([intensity[refs-k] for k in range(4)]).mean(0)
    amp=np.abs(intensity[:,None]-profile)
    ad=amp.mean(2)
    features=np.c_[diff,z,bs,bs-bn,pos,neg,pos-neg,pa,na,pa-na,amp[:,0],ad[:,0],ad[:,1:].min(1)]
    train=np.intersect1d(tr,query)
    model=ExtraTreesClassifier(n_estimators=96,min_samples_leaf=3,max_depth=14,random_state=132,n_jobs=4)
    model.fit(features[train],y[train])
    pred=model.predict_proba(features[te])[:,1]
    return sc,model,features,np.c_[pred,pos[te],neg[te],dist[te,1:4].min(1)]
def run13(split,tag):
    res=np.zeros((len(y),4))
    for tr,te in split.split(X,y,groups):
        te=np.intersect1d(te,query)
        res[te]=fit13(tr,te)[3]
    np.save(ROOT/('build/'+tag+'13.npy'),res)
    res[query].astype('>f8').tofile(ROOT/('build/'+tag+'13.bin'))
    print(tag,average_precision_score(y[query],res[query,0]),flush=True)
if __name__=='__main__':
    run13(GroupKFold(5),'fold')
    run13(LeaveOneGroupOut(),'loo')
    sc,model,features,res=fit13(unique,query)
    with (ROOT/'assets/brief.bin').open('wb') as out:
        out.write(b'ZWB1')
        out.write(np.r_[sc.mean_,sc.scale_].astype('>f8').tobytes())
        out.write(struct.pack('>i',len(model.estimators_)))
        for tree in model.estimators_:
            t=tree.tree_
            out.write(struct.pack('>i',t.node_count))
            for i in range(t.node_count):
                out.write(struct.pack('>hhhd',t.feature[i],t.children_left[i],t.children_right[i],
                  t.threshold[i] if t.children_left[i]>=0 else t.value[i,0,1]/t.value[i].sum()))
    np.c_[features[query],res[:,0]].astype('>f8').tofile(ROOT/'build/brief_check.bin')
    np.c_[w[query].reshape(len(query),-1),res].astype('>f8').tofile(ROOT/'build/brief_raw.bin')
    with (ROOT/'build/brief_refs.bin').open('wb') as stream:
        for u in np.unique(groups[query]):
            i=query[groups[query]==u][0]
            stream.write(struct.pack('>i',int(u)))
            for j in refs[i]:
                stream.write(w[j-3:j+1].astype('>f4').tobytes())
