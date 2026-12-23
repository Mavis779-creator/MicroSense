"""ADAM-Sense v1 CC BY 4.0. Fit an auxiliary classifier on within-person deviations.
Features and labels for the reference recordings are never part of the query set.
"""
from train_wrist import *
from sklearn.model_selection import LeaveOneGroupOut
from threadpoolctl import threadpool_limits
threadpool_limits(1)
labels=['nail_biting','ear_rubbing','forehead_rubbing','hair_pulling','sitting','nape_rubbing','hand_tapping']
ids=np.array([hashlib.sha256(a.tobytes()).digest() for a in w],dtype='V32')
unique=np.sort(np.unique(ids,return_index=True)[1])
assert len(unique)==4138
refs=np.zeros((len(y),7),int)
allowed=np.zeros(len(y),bool);allowed[unique]=True
for u in np.unique(groups):
    idx=unique[groups[unique]==u]
    for j,k in enumerate(labels):
        a=idx[names[idx]==k][:4]
        assert len(a)==4 and depth[a[-1]]==4
        refs[idx,j]=a[-1]
        allowed[a[0]:a[-1]+4]=False
query=np.flatnonzero(allowed&(depth==4))
assert not set(refs[query].ravel()).intersection(query)
def train(tr,te):
    f=StandardScaler().fit(X[tr])
    z=f.transform(X).clip(-5,5)
    delta=np.abs(z-z[refs[:,0]])
    def fit_lr(a,rows,C):
        model=LogisticRegression(C=C,max_iter=1000).fit(a[rows],names[rows])
        return model,model.predict_proba(a[te])[:,list(model.classes_).index(labels[0])]
    base,p=fit_lr(z,tr,.1)
    model,r=fit_lr(delta,np.intersect1d(tr,query),.01)
    d=(abs(z[te,None]-z[refs[te]])*np.r_[np.ones(3)*10,np.ones(109)]).mean(2)
    boost=(6*np.log((d[:,1:].min(1)+.02)/(d[:,0]+.02))).clip(-3,3)
    a=1/(1+(1-p)/np.maximum(1e-12,p)*np.exp(-boost))
    return f,base,model,np.column_stack([a,r,d[:,0],d[:,1:].min(1),d[:,1:4].min(1)]),z
def evaluate(split,name):
    pred=np.zeros((len(y),5))
    for tr,te in split.split(X,y,groups):
        tr=np.intersect1d(tr,unique);te=np.intersect1d(te,query)
        pred[te]=train(tr,te)[3]
    np.save(ROOT/('build/'+name+'.npy'),pred)
    with (ROOT/('build/'+name+'.bin')).open('wb') as f:
        for i in query:
            f.write(struct.pack('>ii?5d',int(i),int(groups[i]),bool(y[i]),*pred[i]))
            f.write(w[i].astype('>f4').tobytes())
    print(name,len(query),flush=True)
if __name__=='__main__':
    (ROOT/'build').mkdir(exist_ok=True)
    evaluate(GroupKFold(5),'fold9')
    evaluate(LeaveOneGroupOut(),'loo9')
    f,base,model,_,z=train(unique,query)
    with (ROOT/'assets/pair.bin').open('wb') as out:
        out.write(b'MSP1')
        for a in [f.mean_,f.scale_,base.intercept_,base.coef_,model.intercept_,model.coef_]:
            out.write(a.astype('>f8').tobytes())
    assert base.classes_[6]==model.classes_[6]=='nail_biting'
    with (ROOT/'build/parity9.bin').open('wb') as test:
        probs=model.predict_proba(np.abs(z[query]-z[refs[query,0]]))[:,6]
        for i,prob in zip(query,probs):
            test.write(z[i].astype('>f8').tobytes());test.write(z[refs[i,0]].astype('>f8').tobytes())
            test.write(struct.pack('>d',prob))
    print('unique' ,len(unique),'queries',len(query))
