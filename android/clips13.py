"""Replay 6 and 9 second independent clips with no previous context."""
from train09 import *
for name,split in [('fold',GroupKFold(5)),('loo',LeaveOneGroupOut())]:
    res=np.zeros((len(y),3,5))
    for tr,te in split.split(X,y,groups):
        tr=np.intersect1d(tr,unique)
        te=np.intersect1d(te,query)
        f,base,model,_,z=train(tr,te)
        for k in range(1,4):
            zz=f.transform(np.mean([F[te-j] for j in range(k)],axis=0)).clip(-5,5)
            p=base.predict_proba(zz)[:,6]
            r=model.predict_proba(abs(zz-z[refs[te,0]]))[:,6]
            dist=(abs(zz[:,None]-z[refs[te]])*np.r_[np.ones(3)*10,np.ones(109)]).mean(2)
            boost=(6*np.log((dist[:,1:].min(1)+.02)/(dist[:,0]+.02))).clip(-3,3)
            adj=1/(1+(1-p)/np.maximum(1e-12,p)*np.exp(-boost))
            res[te,k-1]=np.c_[adj,r,dist[:,0],dist[:,1:].min(1),dist[:,1:4].min(1)]
    res[query].astype('>f8').tofile(ROOT/('build/'+name+'clips.bin'))
    np.save(ROOT/('build/'+name+'clips.npy'),res)
    print(name,flush=True)
