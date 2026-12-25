"""Offline vehicle simulation and phone transport baselines. See RIDE.md."""
from train_ride import fit,score,fetch
import numpy as np
import csv, io
import pyarrow.csv as pc
from zipfile import ZipFile

def report(name,x,y,train,n):
    w=fit(x[train],y[train],n)
    p=score(x[~train],w)
    cm=np.eye(n,dtype=int)[y[~train]].T@np.eye(n,dtype=int)[p.argmax(1)]
    print(name,"train",np.bincount(y[train]),"test",np.bincount(y[~train]),"confusion",cm)
    np.savetxt("research/"+name+"-offline.csv",w,delimiter=",")
    return w

def simulations(key,number):
    path=fetch(key+".tab","https://darus.uni-stuttgart.de/api/access/datafile/"+str(number))
    cols=["Time","MotoBody_linaccRes","MotoBody_angvelRes","CrashLabelML"]
    f=pc.read_csv(str(path),parse_options=pc.ParseOptions(delimiter="\t"),convert_options=pc.ConvertOptions(include_columns=cols))
    t,a,g,y=(f[c].to_numpy() for c in cols)
    cuts=np.r_[0,1+np.where(np.diff(t)<=0)[0],len(t)]
    rows=[]
    for i,j in zip(cuts,cuts[1:]):
        if j-i<40: continue
        # Summarize one simulated run, clipping bursts before taking peaks.
        acc=np.clip(a[i:j],0,150)
        gyro=np.clip(g[i:j],0,30)
        def peak(values):
            return np.max(np.convolve(values,np.ones(40)/40,mode="valid"))
        rows.append([acc.max(),gyro.max(),peak(acc),peak(gyro),int(y[i:j].max())])
    return np.array(rows)

def crash():
    a=simulations("train",172600)
    b=simulations("test",172636)
    data=np.vstack([a,b])
    report("simulation",np.log1p(data[:,:4]),data[:,4].astype(int),np.arange(len(data))<len(a),2)

def occ():
    z=ZipFile(fetch("occ.zip","https://zenodo.org/api/records/7386788/files/OCC-TM.zip/content"))
    def read(name):
        return csv.DictReader(io.TextIOWrapper(z.open("OCC-TM/raw_data/"+name+".csv")))
    # Ignore coordinates. No inferred ground truth from speed.
    labels=list(read("label"))
    rows=[]
    for r in read("location"):
        t=float(r["timestamp"])
        s=float(r["location_speed"])
        if float(r["location_accuracy"])>30 or float(r["location_speed_accuracy"])>3:continue
        matches=[(i,l["mode"]) for i,l in enumerate(labels)
                 if l["start"] and l["end"] and float(l["start"])<t<float(l["end"])]
        if len(matches)!=1 or not 0<=s<=75:continue
        i,mode=matches[0]
        rows.append([s,{"still":0,"walk":1,"bike":2}.get(mode,3),i])
    s,y,i=np.array(rows).T
    report("occ-speed",np.column_stack([np.log1p(s),s,s*s]),y.astype(int),i<65,4)

if __name__=="__main__":
    occ()
    crash()
