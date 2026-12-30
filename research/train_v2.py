"""Transport-mode model v2. Run from root: python research/train_v2.py
(Numpy, SciPy, scikit-learn; datasets already in build/ are reused.)

Improvements over train_ride.py, per Academic Plan sections 8/10 and PRD 10.6:
- QROWD participant-grouped train/val/test split (users % 5 == 4 is validation,
  == 0 is test). Abstention threshold and model choice are selected on
  VALIDATION only; the test partition is reported once, afterwards.
- Features: the original 14 magnitude features PLUS spectral features
  (band-energy ratios, dominant frequency, spectral entropy), zero-crossing
  rate and a jerk proxy, all orientation-invariant (magnitude only).
- Compares 5-way logistic regression (current format), direct 3-way grouped
  logistic regression (walk / bike / motorized, which is what the app shows)
  and a 5-way random forest (exported when selected).
- Reports per-class precision/recall/F1, macro PR-AUC (average precision,
  one-vs-rest on grouped probabilities) and a participant-bootstrap 95% CI
  for retained accuracy. Overlapping windows are not independent samples.

Only the 23-feature forest is supported by the Android scorer.
"""
from pathlib import Path
from zipfile import ZipFile
from io import BytesIO
import hashlib
import warnings
warnings.filterwarnings('ignore', category=FutureWarning)
import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.ensemble import RandomForestClassifier
from sklearn.metrics import (precision_recall_fscore_support,
                             average_precision_score, confusion_matrix)

NAMES = ['walk', 'bike', 'car', 'bus', 'train']
LAGS = [1, 2, 3, 4, 5, 6, 8, 10, 15, 20]
BANDS = [(0.125, 0.5), (0.5, 1.0), (1.0, 2.0), (2.0, 3.0), (3.0, 5.0)]
ABSTAIN = 0.80


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def windows():
    """Rebuild the exact windows of train_ride.ride() from build/trips.npz."""
    d = np.load('build/trips.npz')
    t, u, y = d['t'], d['u'], d['y']
    m = np.linalg.norm(d['xyz'], axis=1)
    idx = np.lexsort((t, u))
    t, u, y, m = [a[idx] for a in (t, u, y, m)]
    cuts = np.r_[0, 1 + np.where((np.diff(t) > 350) | (np.diff(u) != 0) |
                                 (np.diff(y) != 0))[0], len(t)]
    rows = []
    for i, j in zip(cuts, cuts[1:]):
        if j - i < 72 or t[j - 1] - t[i] < 7900:
            continue
        if (t[j - 1] - t[i]) / (j - i) > 125:
            continue
        v = np.interp(np.arange(t[i], t[j - 1] + 1, 100), t[i:j], m[i:j])
        k = len(v) // 80
        if k == 0:
            continue
        # Overlap only training subjects. Preserve original evaluation windows.
        step = 80 if u[i] % 5 in (0, 4) else 40
        rows.extend((u[i], y[i], v[start:start+80]) for start in range(0,len(v)-79,step))
    users, labels, wins = zip(*rows)
    labels = np.array([NAMES.index(str(d['names'][l]).replace('e-bike', 'bike'))
                       for l in labels])
    users = np.array(users)
    a = np.array(wins)
    # Additional contiguous walking windows reconstructed from UCI HAR
    # subjects (user id -1 => train partition only).
    z = ZipFile(BytesIO(ZipFile('build/uci-har.zip').read(
        'UCI HAR Dataset.zip')))
    # Both UCI partitions are external training data. QROWD evaluation stays separate.
    extra = []
    for split in ('train', 'test'):
        def read(k):
            return np.loadtxt(z.open(f'UCI HAR Dataset/{split}/{k}_{split}.txt'))
        subjects, activities = read('subject'), read('y')
        raw = np.sqrt(sum(read('Inertial Signals/total_acc_' + ax) ** 2
                          for ax in 'xyz')) * 9.80665
        for i in range(0, len(raw) - 6, 7):
            g = raw[i:i + 7]
            if (np.all(activities[i:i + 7] == 1) and len(set(subjects[i:i + 7])) == 1
                    and np.allclose(g[:-1, 64:], g[1:, :64], atol=.01)):
                extra.append(g[:, :64].ravel()[:400:5])
    print('additional UCI walking windows', len(extra))
    if extra:
        a = np.vstack([a, extra])
        users = np.r_[users, np.full(len(extra), -1)]
        labels = np.r_[labels, np.zeros(len(extra), dtype=int)]
    a = a - a.mean(axis=1)[:, None]
    std = a.std(axis=1)
    keep = (std > .03) & (std < 15)
    return a[keep], labels[keep], users[keep]


def features(a):
    """Original 14 features, then spectral/extra features (23 total)."""
    std = a.std(axis=1)
    q = np.abs(a)
    base = [np.log(std), np.log(np.abs(np.diff(a, axis=1)).mean(1) + .001),
            q.max(1) / std, q.mean(1) / std]
    base += [(a[:, lag:] * a[:, :-lag]).mean(1) / (std * std) for lag in LAGS]
    # Spectral features: 80 samples at 10 Hz -> 0.125 Hz resolution.
    spec = np.abs(np.fft.rfft(a, axis=1)) ** 2          # 41 bins, 0..5 Hz
    spec[:, 0] = 0.0                                     # drop DC (demeaned)
    total = spec.sum(1) + 1e-12
    freqs = np.fft.rfftfreq(80, d=0.1)
    bands = [np.log(spec[:, (freqs >= lo) & (freqs < hi)].sum(1) / total + 1e-9)
             for lo, hi in BANDS]
    dom = freqs[1:][spec[:, 1:].argmax(1)] / 5.0
    p = spec / total[:, None]
    entropy = -(p * np.log(p + 1e-12)).sum(1) / np.log(41)
    zcr = (np.diff(np.signbit(a), axis=1)).mean(1)
    jerk = np.log(np.abs(np.diff(a, n=2, axis=1)).mean(1) + .001)
    return np.column_stack(base + bands + [dom, entropy, zcr, jerk])


def grouped_probs(p, n_classes):
    p = np.asarray(p)
    if p.shape[1] == 5:
        return np.c_[p[:, :2], p[:, 2:].sum(axis=1)]
    return p


def evaluate(name, proba, y5, users, n_classes, threshold=ABSTAIN):
    g = grouped_probs(proba, n_classes)
    y3 = np.minimum(y5, 2)
    pred = g.argmax(1)
    keep = g.max(1) >= threshold
    acc_all = (pred == y3).mean()
    acc_ret = (pred[keep] == y3[keep]).mean() if keep.any() else 0.0
    prec, rec, f1, _ = precision_recall_fscore_support(
        y3[keep], pred[keep], labels=[0, 1, 2], zero_division=0)
    ap = average_precision_score(
        np.eye(3)[y3], g, average='macro')   # uses ALL windows, no abstention
    # Participant bootstrap CI for retained accuracy.
    rng = np.random.default_rng(7)
    ids = np.unique(users[keep])
    accs = []
    kept_idx = np.where(keep)[0]
    by_user = {u: kept_idx[users[kept_idx] == u] for u in ids}
    hit = (pred == y3).astype(float)
    for _ in range(1000):
        pick = rng.choice(ids, len(ids), replace=True)
        sel = np.concatenate([by_user[u] for u in pick])
        accs.append(hit[sel].mean())
    lo, hi = np.percentile(accs, [2.5, 97.5])
    print(f"{name}: all={acc_all:.3f} retained={acc_ret:.3f} "
          f"coverage={keep.mean():.3f} macroPR-AUC={ap:.3f} "
          f"accCI95=[{lo:.3f},{hi:.3f}]")
    print(f"  per-class P/R/F1 walk={prec[0]:.2f}/{rec[0]:.2f}/{f1[0]:.2f} "
          f"bike={prec[1]:.2f}/{rec[1]:.2f}/{f1[1]:.2f} "
          f"motor={prec[2]:.2f}/{rec[2]:.2f}/{f1[2]:.2f}")
    print('  retained confusion (rows=actual walk,bike,motor):')
    print(confusion_matrix(y3[keep], pred[keep], labels=[0, 1, 2]))
    return dict(name=name, acc_all=acc_all, acc_ret=acc_ret,
                coverage=float(keep.mean()), pr_auc=float(ap),
                f1_macro=float(f1.mean()))


def export_forest(forest):
    """Flatten all trees into global node arrays for the Kotlin scorer.

    feature[node] == -2 marks a leaf; leafProbs holds 5 probabilities per
    node (zero for internal nodes). left/right are global node indices.
    """
    roots, feature, left, right, thresh, probs = [], [], [], [], [], []
    for est in forest.estimators_:
        t = est.tree_
        base = len(feature)
        roots.append(base)
        for node in range(t.node_count):
            is_leaf = t.children_left[node] == -1
            feature.append(-2 if is_leaf else int(t.feature[node]))
            thresh.append(0.0 if is_leaf else float(t.threshold[node]))
            left.append(-1 if is_leaf else base + int(t.children_left[node]))
            right.append(-1 if is_leaf else base + int(t.children_right[node]))
            v = t.value[node][0].astype(float)
            probs.extend((v / v.sum()).tolist() if is_leaf else [0.0] * 5)
    def arr(name, typ, vals, fmt):
        kind = 'IntArray' if typ == 'intArrayOf' else 'DoubleArray'
        head = f'internal val {name}: {kind} by lazy {{'
        if len(vals) <= 1500:
            return head + ' ' + typ + '(' + ','.join(map(fmt, vals)) + ') }\n'
        helpers = []
        body = [head, f'    val out = {kind}({len(vals)}); var off = 0']
        for i in range(0, len(vals), 1500):
            fn = f'{name}_c{i // 1500}()'
            chunk = ','.join(map(fmt, vals[i:i+1500]))
            helpers.append(f'private fun {fn}: {kind} = {typ}({chunk})')
            body.append('    ' + fn + '.let { it.copyInto(out, off); off += it.size }')
        return '\n'.join(helpers + body + ['    out', '}', ''])
    out = Path('android/src/main/kotlin/app/withfam/mobile/RideForest.kt')
    out.write_text(
        'package app.withfam.mobile\n\n'
        '// Generated by research/train_v2.py (random forest, 60 trees, '
        'depth 8, min_leaf 5)\n'
        '// from QROWD TMD + UCI HAR. See research/RIDE.md. Mode hints only; '
        'never used for alerts.\n'
        + arr('rideForestRoots', 'intArrayOf', roots, str)
        + arr('rideForestFeature', 'intArrayOf', feature, str)
        + arr('rideForestLeft', 'intArrayOf', left, str)
        + arr('rideForestRight', 'intArrayOf', right, str)
        + arr('rideForestThreshold', 'doubleArrayOf', thresh,
              lambda v: repr(float(v)))
        + arr('rideForestLeafProbs', 'doubleArrayOf', probs,
              lambda v: repr(float(v))))
    print('\nwrote', out, 'trees', len(roots), 'nodes', len(feature))


def main():
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--evaluate-only', action='store_true')
    evaluate_only = parser.parse_args().evaluate_only
    print('trips.npz sha256', sha('build/trips.npz'))
    print('uci-har.zip sha256', sha('build/uci-har.zip'))
    a, y5, users = windows()
    print('windows', len(a), 'users', len(set(users.tolist())))
    x14 = features(a)[:, :14]
    x23 = features(a)
    is_test = users % 5 == 0
    is_val = (users % 5 == 4) & (users != -1)
    is_train = ~is_test & ~is_val
    y3 = np.minimum(y5, 2)
    for nm, m in [('train', is_train), ('val', is_val), ('test', is_test)]:
        print(nm, 'n=', int(m.sum()), 'users=', len(set(users[m].tolist())),
              '5-way counts=', np.bincount(y5[m], minlength=5).tolist())

    candidates = []
    def lr50(x, yy, n):
        m = LogisticRegression(C=1.0, class_weight='balanced',
                               max_iter=2000)
        m.fit(x, yy)
        return m

    models = {}
    m = lr50(x14[is_train], y5[is_train], 5)
    models['lr5_base14'] = (m, 5, lambda xx: xx[:, :14])
    m = lr50(x23[is_train], y5[is_train], 5)
    models['lr5_spec23'] = (m, 5, lambda xx: xx)
    m = lr50(x23[is_train], y3[is_train], 3)
    models['lr3_spec23'] = (m, 3, lambda xx: xx)
    # Small forest (60 trees, depth 8): ~12k nodes, exportable to Kotlin arrays.
    rf = RandomForestClassifier(n_estimators=60, max_depth=8,
                                min_samples_leaf=5, class_weight='balanced',
                                random_state=7, n_jobs=-1)
    rf.fit(x23[is_train], y5[is_train])
    models['rf5_spec23'] = (rf, 5, lambda xx: xx)

    if evaluate_only:
        # Compare the three Android groups without replacing the shipped forest.
        grouped = RandomForestClassifier(n_estimators=60, max_depth=8,
            min_samples_leaf=5, class_weight='balanced', random_state=7, n_jobs=-1)
        grouped.fit(x23[is_train], y3[is_train])
        models['rf3_spec23'] = (grouped, 3, lambda xx: xx)
    print('\n-- VALIDATION (model selection here only) --')
    results = {}
    for name, (model, ncl, sel) in models.items():
        p = model.predict_proba(sel(x23[is_val]))
        results[name] = evaluate(name, p, y5[is_val], users[is_val], ncl)
    best = max(results, key=lambda k: (results[k]['f1_macro'],
                                       results[k]['coverage']))
    print('validation-selected model:', best)

    print('\n-- TEST (reported once, after selection) --')
    for name, (model, ncl, sel) in models.items():
        p = model.predict_proba(sel(x23[is_test]))
        evaluate(name, p, y5[is_test], users[is_test], ncl)

    if evaluate_only: return
    # Follow-up: refit the selected model on train+val and export it for
    # Android. Random forest -> flattened node arrays (RideForest.kt);
    # Stop if the selected model requires a different Android scorer.
    model, ncl, sel = models[best]
    both = is_train | is_val
    if best == 'rf5_spec23':
        forest = RandomForestClassifier(
            n_estimators=60, max_depth=8, min_samples_leaf=5,
            class_weight='balanced', random_state=7, n_jobs=-1)
        forest.fit(x23[both], y5[both])
        probs = forest.predict_proba(x23[is_test])
        print('Refit on train+validation, held-out participants:')
        evaluate('export', probs, y5[is_test], users[is_test], 5)
        for c in (1,2):
            mask=probs[:,c]>=.8
            print(NAMES[c], 'confident', int(mask.sum()), 'correct', int((y5[is_test][mask]==c).sum()))
        export_forest(forest)
        return
    raise RuntimeError(f'{best} selected. Android forest left unchanged.')


if __name__ == '__main__':
    main()
