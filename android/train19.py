"""Small causal-window classifier. ADAM-Sense and StresSense subjects 1 through 9 train weights.
Rebuild input files using train09.py, train13.py and stress16.py first."""
import torch,numpy as np,struct
from torch import nn
from pathlib import Path
from sklearn.model_selection import GroupKFold
torch.set_num_threads(2)
torch.manual_seed(1903)
root=Path('build')
def raw(path,shape):
    return np.fromfile(path,dtype='>f4',count=int(np.prod(shape))).reshape(shape).astype(float)
def load():
    profiles={}
    with open(root/'brief_refs.bin','rb') as f:
        while k:=f.read(4):
            profiles[struct.unpack('>i',k)[0]]=raw(f,(7,4,150,6))
    with open(root/'fold9.bin','rb') as f:
        while k:=f.read(49):
            i,u,y,*scores=struct.unpack('>ii?5d',k)
            yield u,int(y),raw(f,(150,6)),profiles[u]
    with open(root/'stress16.bin','rb') as f:
        people={}
        while k:=f.read(12):
            u,j,n=struct.unpack('>iii',k)
            people.setdefault(u,{})[j]=raw(f,(n,150,6))
        for u,r in people.items():
            ref=np.array([r[k][:4] for k in range(4)])
            for j,x in r.items():
                for w in x[4 if j<4 else 0:]:yield 100+u,int(j==0),w,ref
def blocks(w):
    v=w.reshape(-1,15,10,6)
    sd=np.log(v.std(2)+np.array([.003]*3+[.4]*3))
    axis=v[:,:,:,:3].mean(2)
    axis/=np.maximum(1e-6,np.linalg.norm(axis,axis=2,keepdims=True))
    return sd,axis
def features(w,r):
    s,g=blocks(w)
    a,b=blocks(r)
    a=a.reshape(len(r),-1,6).mean(1)
    b=b.reshape(len(r),-1,3)
    b=b.mean(1);b/=np.maximum(1e-6,np.linalg.norm(b,axis=1,keepdims=True))
    delta=abs(s[:,:,None]-a)
    dist=delta.mean(3)
    angle=np.sqrt(np.maximum(0,2-2*(g@b.T)))*3
    return np.concatenate([s+np.array([4]*3+[-2]*3),delta[:,:,0],dist[:,:,:1],dist[:,:,1:].min(2,keepdims=True),angle[:,:,:1],angle[:,:,1:].min(2,keepdims=True)],2).clip(-4,4)
class Tiny(nn.Module):
    def __init__(self):
        super().__init__()
        self.net=nn.Sequential(nn.Conv1d(16,12,3),nn.ReLU(),nn.Conv1d(12,8,3,dilation=2),nn.ReLU(),nn.AdaptiveAvgPool1d(1),nn.Flatten(),nn.Linear(8,1))
    def forward(self,x):return self.net(x).flatten()
def fit(ix):
    torch.manual_seed(1903)
    m=Tiny()
    optim=torch.optim.AdamW(m.parameters(),lr=.004,weight_decay=.015)
    # Balance each participant within each class and emphasise hard negative windows.
    weights=torch.ones(len(y))
    for key in np.unique(u[ix]):
        for label in [0,1]:
            ids=ix[(u[ix]==key)&(y[ix].numpy()==label)]
            if len(ids):weights[ids]=(60 if label else 180)/len(ids)
    weights.clamp_(.35,4.)
    for epoch in range(32):
        for batch in torch.randperm(len(ix)).split(128):
            sel=ix[batch.numpy()]
            v=x[sel].clone()
            v+=.055*torch.randn_like(v)
            # Slight temporal crops inside each segment, no cross-label mixing.
            if epoch%3==1:v=v[:,:,[0]+list(range(14))]
            if epoch%3==2:v=v[:,:,list(range(1,15))+[14]]
            logits=m(v)
            difficulty=abs(logits.detach().sigmoid()-y[sel])
            loss=nn.functional.binary_cross_entropy_with_logits(logits,y[sel],weight=weights[sel]*(1+1.5*difficulty),pos_weight=torch.tensor(2.))
            optim.zero_grad();loss.backward();optim.step()
    return m.eval()
def save(m,name):
    weights=np.concatenate([p.detach().numpy().ravel() for p in m.parameters()])
    (root/name).write_bytes(b'TCN1'+weights.astype('>f4').tobytes())
if __name__=='__main__':
    u,y,w,r=zip(*load());u=np.array(u);y=torch.Tensor(y);w=np.array(w)
    data=np.empty((len(w),15,16))
    for i in np.unique(u):
        ix=np.where(u==i)[0]
        data[ix]=features(w[ix],r[ix[0]])
    x=torch.Tensor(data).transpose(1,2).contiguous()
    train=np.where(u<=109)[0];ext=np.where(u>109)[0]
    pred=np.zeros(len(w))
    for fold,(a,b) in enumerate(GroupKFold(5).split(train,groups=u[train])):
        model=fit(train[a])
        pred[train[b]]=model(x[train[b]]).sigmoid().detach().numpy()
        save(model,'mix19-'+str(fold)+'.bin')
        print('fold',fold,np.unique(u[train[b]]),flush=True)
    model=fit(train);save(model,'mix19.bin')
    pred[ext]=model(x[ext]).sigmoid().detach().numpy()
    pred.astype('>f4').tofile(root/'scores19.bin')
    for ix in [train,ext]:
        for threshold in [.5,.7,.8,.9,.95,.98]:
            m=pred[ix]>=threshold
            print(len(ix),threshold,int(y[ix][m].sum()),m.sum()-int(y[ix][m].sum()),flush=True)
