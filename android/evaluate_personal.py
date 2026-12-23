"""Development benchmark for phone-side prototype correction. Wrist data, same trial.
Run after train_wrist.py. No query sample may share readings with a prototype.
"""
from train_wrist import *
from sklearn.model_selection import LeaveOneGroupOut

labels=['nail_biting','ear_rubbing','forehead_rubbing','hair_pulling','sitting','nape_rubbing','hand_tapping']
def evaluate(split, verify):
    prob=np.zeros(len(y));adjusted=np.zeros(len(y));query=np.ones(len(y),bool)
    weight=np.ones(112);weight[:3]=10
    near=np.zeros(len(y))
    for tr,te in split.split(X,y,groups):
        assert set(groups[tr]).isdisjoint(groups[te])
        prob[te],scale,_,_=fit(tr,te)
        z=scale.transform(X).clip(-5,5)
        for user in np.unique(groups[te]):
            idx=te[groups[te]==user]
            refs=[]
            for a in labels:
                i=idx[names[idx]==a][:4]
                assert len(i)==4 and depth[i[-1]]==4 and np.all(np.diff(i)==1)
                refs.append(i[-1])
                query[i]=False
                # Exclude queries with even one reading in common.
                for j in range(i[-1]+1,min(len(y),i[-1]+4)):
                    if j-depth[j]+1<=i[-1]:query[j]=False
            d=np.mean(abs(z[idx,None]-z[refs])*weight,axis=2)
            near[idx]=d[:,1:4].min(1)
            delta=(6*np.log((d[:,1:].min(1)+.02)/(d[:,0]+.02))).clip(-3,3)
            p=prob[idx].clip(1e-8,1-1e-8)
            adjusted[idx]=1/(1+(1-p)/p*np.exp(-delta))
            if verify:
                verify.write(z[refs].astype('>f8').tobytes())
                verify.write(struct.pack('>i',len(idx)))
                for j in idx:
                    verify.write(z[j].astype('>f8').tobytes())
                    verify.write(struct.pack('>dd',prob[j],adjusted[j]))
    results={'query':int(query.sum()),'positive':int(y[query].sum()),'references':len(labels)*len(np.unique(groups))}
    for name,p in [('base',prob),('personal',adjusted)]:
        results[name]=score(y[query],p[query]>=cut)
        results[name]['by_activity']={a:int(((names==a)&query&(p>=cut)).sum()) for a in sorted(set(names))}
        results[name]['by_user']={str(u):score(y[query&(groups==u)],p[query&(groups==u)]>=cut) for u in np.unique(groups)}
        print(name,{k:v for k,v in results[name].items() if k!='by_user'},flush=True)
    if verify:
        with (ROOT/'build/replay08.bin').open('wb') as out:
            for i in np.flatnonzero(query & (depth==4)):
                out.write(struct.pack(">i?dd",i,bool(y[i]),adjusted[i],near[i]))
                out.write(w[i].astype(">f4").tobytes())
    return results
(ROOT/'build').mkdir(exist_ok=True)
with (ROOT/'build/personal-local.bin').open('wb') as test:
    report=dict(dataset=digest,labels=labels,cut=cut,group5=evaluate(GroupKFold(5),test),
                leave_one_out=evaluate(LeaveOneGroupOut(),None))
(ROOT/'tests/personal-07.json').write_text(json.dumps(report,indent=2))
