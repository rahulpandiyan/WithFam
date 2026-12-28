"""Probe smaller random forests for possible Kotlin export. Research only."""
import numpy as np
from sklearn.ensemble import RandomForestClassifier
import train_v2 as tv

a, y5, users = tv.windows()
x = tv.features(a)
is_test = users % 5 == 0
is_val = (users % 5 == 4) & (users != -1)
is_train = ~is_test & ~is_val
for name, kw in [
    ('rf200_d12', dict(n_estimators=200, max_depth=12)),
    ('rf100_d10', dict(n_estimators=100, max_depth=10, min_samples_leaf=2)),
    ('rf60_d8_leaf5', dict(n_estimators=60, max_depth=8, min_samples_leaf=5)),
    ('rf40_d8_leaf10', dict(n_estimators=40, max_depth=8, min_samples_leaf=10)),
]:
    rf = RandomForestClassifier(class_weight='balanced', random_state=7,
                                n_jobs=-1, **kw)
    rf.fit(x[is_train], y5[is_train])
    nodes = sum(t.tree_.node_count for t in rf.estimators_)
    print(f"\n{name} total_nodes={nodes}")
    tv.evaluate(name + ' VAL', rf.predict_proba(x[is_val]), y5[is_val],
                users[is_val], 5)
    tv.evaluate(name + ' TEST', rf.predict_proba(x[is_test]), y5[is_test],
                users[is_test], 5)
