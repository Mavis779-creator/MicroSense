"""Run after train09.py with the same ADAM-Sense v1 CSV. No reference windows in query."""
from train09 import *
from sklearn.ensemble import ExtraTreesClassifier

def fit(rows):
    f=StandardScaler().fit(F[np.intersect1d(rows,unique)])
    z=f.transform(F).clip(-5,5)
    delta=np.abs(z-z[refs[:,0]])
    idx=np.intersect1d(rows,query)
    lr=LogisticRegression(C=.05,max_iter=500).fit(delta[idx],y[idx])
    et=ExtraTreesClassifier(n_estimators=64,min_samples_leaf=3,max_depth=12,n_jobs=4,random_state=42).fit(delta[idx],y[idx])
    return lr,et,delta,f

def evaluate_new(split,name):
    prob=np.zeros(len(y))
    for tr,te in split.split(X,y,groups):
        lr,et,d,_=fit(tr)
        selected=np.intersect1d(te,query)
        prob[selected]=(lr.predict_proba(d[selected])[:,1]+et.predict_proba(d[selected])[:,1])/2
    prob[query].astype('>f8').tofile(ROOT/('build/'+name+'12.bin'))
    np.save(ROOT/('build/'+name+'12.npy'),prob)
    print(name,len(query),flush=True)

if __name__=='__main__':
    lr,et,d,f=fit(unique)

    with (ROOT/'assets/contrast.bin').open('wb') as out:
        out.write(b'ZWC2')
        out.write(np.r_[f.mean_,f.scale_].astype('>f8').tobytes())
        out.write(np.r_[lr.intercept_,lr.coef_[0]].astype('>f8').tobytes())
        out.write(struct.pack('>i',len(et.estimators_)))
        for tree in et.estimators_:
            t=tree.tree_
            out.write(struct.pack('>i',t.node_count))
            for i in range(t.node_count):
                out.write(struct.pack('>hhhd',t.feature[i],t.children_left[i],t.children_right[i],
                  t.threshold[i] if t.children_left[i]>=0 else t.value[i,0,1]/t.value[i].sum()))
    expected=(lr.predict_proba(d[query])[:,1]+et.predict_proba(d[query])[:,1])/2
    np.c_[d[query],expected].astype('>f8').tofile(ROOT/'build/check12.bin')
    evaluate_new(GroupKFold(5),'fold')
    evaluate_new(LeaveOneGroupOut(),'loo')
