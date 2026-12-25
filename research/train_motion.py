"""Run from project root with numpy and UCI HAR archive in build/uci-har.zip.
Anguita et al., UCI HAR, doi:10.24432/C54S4K. Official subject split.
Binary walking/stairs vs stationary postures. No vehicle labels.
"""
from io import BytesIO
from zipfile import ZipFile
import numpy as np

z = ZipFile(BytesIO(ZipFile("build/uci-har.zip").read("UCI HAR Dataset.zip")))
def dataset(split):
    def read(path):
        return np.loadtxt(z.open(f"UCI HAR Dataset/{split}/{path}_{split}.txt"))
    # Downsample from 50 Hz to 12.5 Hz. Magnitudes in g.
    m = np.sqrt(sum(read("Inertial Signals/total_acc_" + axis)[:, ::4] ** 2 for axis in "xyz"))
    x = np.column_stack([np.ones(len(m)), np.log(m.std(1)+.001),
                         np.log(abs(np.diff(m)).mean(1)+.001)])
    return x, (read("y") <= 3).astype(float)

x,y = dataset("train")
w = np.zeros(3)
def predict(x):
    return 1/(1+np.exp(-x@w))
for _ in range(25):
    p = predict(x)
    reg = np.diag([0.,1.,1.])
    w -= np.linalg.solve((x.T*(p*(1-p)))@x+reg, x.T@(p-y)+reg@w)
print(w.tolist())
x,y = dataset("test")
hit = predict(x) >= .95
print("held-out windows",len(y),"TP FP TN FN",*[int(np.sum(b)) for b in
      (hit & (y==1),hit & (y==0),~hit & (y==0),~hit & (y==1))])
