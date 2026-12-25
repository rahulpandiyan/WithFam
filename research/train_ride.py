"""Run from root: python research/train_ride.py. NumPy, SciPy, PyArrow.
See research/RIDE.md for source, labels, task limits and license details.
"""
from pathlib import Path
from zipfile import ZipFile
from urllib.request import urlretrieve
import os, hashlib
os.environ['OPENBLAS_NUM_THREADS']='1'
import numpy as np
import pyarrow.csv as pc
from scipy.optimize import minimize
from scipy.special import softmax

out=Path('android/src/main/kotlin/app/withfam/mobile/RideWeights.kt')
def fetch(name,url):
    path=Path('build')/name
    if not path.exists(): urlretrieve(url,path)
    print(name,hashlib.sha256(path.read_bytes()).hexdigest())
    return path

def fit(x,y,n):
    mu=x.mean(0)
    sd=np.maximum(x.std(0),1e-5)
    def design(x):
        a=(x-mu)/sd
        return np.c_[a,np.ones(len(x))]
    a=design(x)
    labels=np.eye(n)[y]
    wgt=(len(y)/n/np.bincount(y)[y])[:,None]
    def fun(w):
        mat=w.reshape(a.shape[1],n)
        p=softmax(a@mat,axis=1)
        return -(labels*wgt*np.log(p+1e-15)).sum()+.5*w@w,(a.T@((p-labels)*wgt)).ravel()+w
    res=minimize(fun,np.zeros(a.shape[1]*n),jac=True,method='L-BFGS-B')
    assert res.success,res.message
    w=res.x.reshape(a.shape[1],n)
    return np.vstack([w[:-1]/sd[:,None],w[-1]-mu@(w[:-1]/sd[:,None])])

def score(x,w):
    return softmax(np.c_[x,np.ones(len(x))]@w,axis=1)

def ride():
    f=fetch('qrowd.bz2','https://raw.githubusercontent.com/QROWD/QROWD_TMD/master/cleaned.csv.bz2')
    cache=Path('build/trips.npz')
    if not cache.exists():
        x=pc.read_csv(str(f))
        user=x['user'].combine_chunks().dictionary_encode()
        label=x['class'].combine_chunks().dictionary_encode()
        np.savez(cache,u=user.indices.to_numpy(),y=label.indices.to_numpy(),names=np.array(label.dictionary.to_pylist()),
            t=x['timestamp'].to_numpy().astype('datetime64[ms]').astype(float),xyz=np.column_stack([x[c].to_numpy() for c in 'xyz']))
    d=np.load(cache)
    t=d['t']; u=d['u']; y=d['y']; m=np.linalg.norm(d['xyz'],axis=1)
    idx=np.lexsort((t,u))
    t,u,y,m=[a[idx] for a in (t,u,y,m)]
    # Resample at 10 Hz, drop gaps, duplicates and mixed-label windows.
    cuts=np.r_[0,1+np.where((np.diff(t)>350)|(np.diff(u)!=0)|(np.diff(y)!=0))[0],len(t)]
    rows=[]
    for i,j in zip(cuts,cuts[1:]):
        if j-i<72 or t[j-1]-t[i]<7900:continue
        if (t[j-1]-t[i])/(j-i)>125:continue
        v=np.interp(np.arange(t[i],t[j-1]+1,100),t[i:j],m[i:j])
        k=len(v)//80
        if k==0:continue
        a=v[:80*k].reshape(k,80)
        rows.extend((u[i],y[i],r) for r in a)
    users,labels,windows=zip(*rows)
    names=['walk','bike','car','bus','train']
    labels=np.array([names.index(str(d['names'][l]).replace('e-bike','bike')) for l in labels])
    users=np.array(users)
    a=np.array(windows)
    # Reconstruct contiguous walking windows only from the UCI training subjects.
    # Recover the original 50 Hz stream from overlapping windows. Break on gaps.
    from io import BytesIO
    z=ZipFile(BytesIO(ZipFile(fetch("uci-har.zip","https://archive.ics.uci.edu/static/public/240/human+activity+recognition+using+smartphones.zip")).read("UCI HAR Dataset.zip")))
    def read(k):
        return np.loadtxt(z.open("UCI HAR Dataset/train/"+k+"_train.txt"))
    subjects=read("subject")
    activities=read("y")
    raw=np.sqrt(sum(read("Inertial Signals/total_acc_"+axis)**2 for axis in "xyz"))*9.80665
    extra=[]
    for i in range(0,len(raw)-6,7):
        group=raw[i:i+7]
        if np.all(activities[i:i+7]==1) and len(set(subjects[i:i+7]))==1 and np.allclose(group[:-1,64:],group[1:,:64],atol=.01):
            extra.append(group[:,:64].ravel()[:400:5])
    print("additional UCI windows",len(extra))
    if extra:
        a=np.vstack([a,extra])
        users=np.r_[users,np.full(len(extra),-1)]
        labels=np.r_[labels,np.zeros(len(extra),dtype=int)]
    a-=a.mean(axis=1)[:,None]
    std=a.std(axis=1)
    keep=(std>.03)&(std<15)
    a=a[keep];std=std[keep];users=users[keep];labels=labels[keep]
    q=np.abs(a)
    x=np.column_stack([np.log(std),np.log(np.abs(np.diff(a,axis=1)).mean(1)+.001),
        q.max(1)/std,q.mean(1)/std]+[(a[:,lag:]*a[:,:-lag]).mean(1)/(std*std) for lag in [1,2,3,4,5,6,8,10,15,20]])
    hold=users%5==0
    print('users',len(set(users)),len(set(users[hold])),np.bincount(labels[~hold]), np.bincount(labels[hold]))
    w=fit(x[~hold],labels[~hold],len(names))
    p=score(x[hold],w); y=labels[hold]; pred=p.argmax(1)
    print('held out',len(y), 'correct',sum(y==pred))
    print('confusion',np.eye(len(names),dtype=int)[y].T@np.eye(len(names),dtype=int)[pred])
    high=p.max(1)>=.8
    print('score>=.8',sum(high),sum(pred[high]==y[high]))
    print('retained confusion', np.eye(len(names),dtype=int)[y[high]].T@np.eye(len(names),dtype=int)[pred[high]])
    grouped=np.c_[p[:,:2],p[:,2:].sum(axis=1)]
    selected=grouped.max(1)>=.8
    actual=np.minimum(y,2)
    guess=grouped.argmax(1)
    print('exploratory grouped retained',sum(selected),sum(guess[selected]==actual[selected]))
    print('grouped confusion',np.eye(3,dtype=int)[actual[selected]].T@np.eye(3,dtype=int)[guess[selected]])
    return w

def incident():
    x=[];y=[]
    for k in (2,3):
        z=ZipFile(fetch('mmc%d.zip'%k,'https://pmc-oa-opendata.s3.amazonaws.com/PMC6660605.1/mmc%d.zip'%k))
        for name in z.namelist():
            if not name.endswith('.csv'):continue
            data=np.loadtxt((s for s in z.open(name) if s[:1].isdigit()),usecols=range(7),encoding='latin-1')
            data=data[::20]
            a=np.linalg.norm(data[:,1:4],axis=1)
            g=np.linalg.norm(np.deg2rad(data[:,4:7]),axis=1)
            # Whole-run features; never infer per-frame injury or crash probability.
            x.append(np.log1p([a.max(),g.max(),np.max(np.convolve(g,np.ones(50)/50,mode='valid')), np.max(np.abs(np.diff(a)))]))
            y.append(k-2)
    x=np.array(x);y=np.array(y)
    pred=[]
    for i in range(len(x)):
        mask=np.arange(len(x))!=i
        pred.append(score(x[~mask],fit(x[mask],y[mask],2))[0,1]>=.5)
    print('fall leave-one-recording-out',np.eye(2,dtype=int)[y].T@np.eye(2,dtype=int)[np.array(pred,dtype=int)])
    np.savetxt('research/fall-research-weights.csv',fit(x,y,2),delimiter=',',header='comparison,fall')

if __name__=='__main__':
    incident()
    w=ride()
    out.write_text('package app.withfam.mobile\n\n// Generated by research/train_ride.py from QROWD TMD and UCI HAR. See research/RIDE.md.\ninternal val rideWeights = arrayOf(\n'+
        ''.join('    doubleArrayOf('+', '.join(str(float(round(v,9))) for v in row)+'),\n' for row in w)+')\n')
