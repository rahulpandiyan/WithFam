"""Offline only. Verma et al., doi:10.17632/92yrxtv5gn.1 (CC BY 4.0).
Place SmartphoneSensorData_PublicBus.zip in build/india_bus.zip. Run from repo root.
Trip-level bus labels are weak. Whole-second timestamps require approximate resampling.
"""
from itertools import groupby
from math import hypot
from pathlib import Path
from zipfile import ZipFile
import numpy as np
from train_v2 import windows, features, grouped_probs, RandomForestClassifier, ABSTAIN


def samples(stream):
    for line in stream:
        try:
            x, y, z, date, *_ = line.strip().split(b',')
            h, m, s = map(int, date.split()[-1].split(b':'))
            yield h*3600+m*60+s, hypot(float(x), float(y), float(z))
        except (ValueError, IndexError):
            continue


def segments(stream):
    previous = -1
    block = []
    for second, rows in groupby(samples(stream), key=lambda pair: pair[0]):
        values = [v for _, v in rows]
        if previous + 1 != second:
            block.clear()
        previous = second
        if not 10 <= len(values) <= 250 or not all(0 < v < 50 for v in values):
            block.clear()
            continue
        block.extend(np.interp(np.arange(10)*len(values)/10, np.arange(len(values)), values))
        if len(block) == 80:
            a = np.asarray(block)
            block.clear()
            if 7 < a.mean() < 13 and .03 < a.std() < 15:
                yield a - a.mean()


def city_data():
    data = {}
    seen = set()
    with ZipFile(Path('build/india_bus.zip')) as archive:
        for item in archive.infolist():
            path = item.filename.split('/')
            if path[-1] != 'ACC.txt' or item.CRC in seen:
                continue
            seen.add(item.CRC)
            with archive.open(item) as stream:
                for i, a in enumerate(segments(stream)):
                    if i >= 24:
                        break
                    data.setdefault(path[1], []).append(a)
    return {city: features(np.array(rows)) for city, rows in data.items()}


if __name__ == '__main__':
    cities = city_data()
    print('India windows', {city: len(x) for city, x in cities.items()})
    a, y, users = windows()
    x = features(a)
    train = ~np.isin(users % 5, [0, 4]) | (users == -1)
    val = (users % 5 == 4) & (users != -1)
    bus = cities['Kolkata']
    for augment in (False, True):
        model = RandomForestClassifier(n_estimators=60, max_depth=8, min_samples_leaf=5,
                                       class_weight='balanced', random_state=7, n_jobs=3)
        tx, ty = x[train], y[train]
        if augment:
            tx, ty = np.vstack((tx, bus)), np.r_[ty, np.full(len(bus), 3)]
        model.fit(tx, ty)
        print('With Kolkata', augment)
        for name, inputs in [('validation', x[val]), ('Bhubaneswar', cities['Bhubaneswar']),
                             ('Durgapur', cities['Durgapur'])]:
            probs = model.predict_proba(inputs)
            grouped = grouped_probs(probs, 5)
            truth = np.minimum(y[val], 2) if name == 'validation' else 2
            print(name, 'group agreement', round(np.mean(grouped.argmax(1) == truth), 4),
                  'coverage', round(np.mean(grouped.max(1) >= ABSTAIN), 4),
                  'car scores >= .8', int((probs[:, 2] >= .8).sum()))
