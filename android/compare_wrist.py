"""Recheck both algorithms on the same participants with two split strategies.
Pass the same CSV path as train_wrist.py. Does not change the shipped model.
"""
import json
import numpy as np
from sklearn.ensemble import ExtraTreesClassifier,RandomForestClassifier
from sklearn.model_selection import GroupKFold, LeaveOneGroupOut
from train_wrist import ROOT,F,X,names,y,groups,score,cut,fit as new_fit,digest

# The 0.5 nested procedure, unchanged.
def fit(a,b,kind):
    cls=ExtraTreesClassifier if kind=='ET' else RandomForestClassifier
    return cls(n_estimators=64,max_depth=11,min_samples_leaf=4,
        class_weight='balanced',random_state=42,n_jobs=4).fit(a,b)
def tune(a,b,g):
    # Nested subject-grouped folds: do not look at the held-out participants.
    candidates=[]
    for kind in ('ET','RF'):
        scores=np.zeros(len(b))
        for tr,va in GroupKFold(n_splits=3).split(a,b,g):
            scores[va]=fit(a[tr],b[tr],kind).predict_proba(a[va])[:,1]
        for threshold in (.35,.45,.5,.55,.6,.65,.7,.75):
            v=scores>=threshold
            tp=int(b[v].sum())
            candidates.append((1.25*tp/(.25*b.sum()+v.sum()),kind,threshold))
    return max(candidates)[1:]

summary=dict(sha256=digest)
base=json.loads((ROOT/'tests/baseline-05.json').read_text())
current=json.loads((ROOT/'assets/wrist.json').read_text())
for label,split in [('group5',GroupKFold(n_splits=5)),('leave_one_out',LeaveOneGroupOut())]:
    old=np.zeros_like(y)
    prob=np.zeros(len(y))
    folds=[]
    for train,test in split.split(X,y,groups):
        assert set(groups[train]).isdisjoint(groups[test])
        raw=F.astype('float32')
        kind,threshold=tune(raw[train],y[train],groups[train])
        old[test]=fit(raw[train],y[train],kind).predict_proba(raw[test])[:,1]>=threshold
        prob[test]=new_fit(train,test)[0]
        folds.append(dict(users=np.unique(groups[test]).tolist(),old=score(y[test],old[test]),
                          new=score(y[test],prob[test]>=cut)))
        print(label,folds[-1]['users'],flush=True)
    pooled=dict(old=score(y,old),new=score(y,prob>=cut))
    if label=='group5':
        assert pooled['old']==base['pooled'] and pooled['new']==current['pooled']
        assert [f['users'] for f in folds]==[f['test_users'] for f in base['folds']]
    print(pooled,flush=True)
    summary[label]=dict(pooled=pooled,folds=folds)
(ROOT/'tests/comparison-06.json').write_text(json.dumps(summary,indent=2))
