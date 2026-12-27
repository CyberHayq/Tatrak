#!/usr/bin/env python3
"""Builds lists/*.txt (one lower-case word per line, most frequent first) from the downloads.

    python3 -I build_lists.py DOWNLOAD_DIR LISTS_DIR

A word that several sources contain stays only where it ranks best. Sources, revisions and licences:
README.md.
"""
import csv
import re
import sys

src, out = sys.argv[1], sys.argv[2]
EN, RU, HY = r"[a-z]{2,24}", r"[а-яё]{2,24}", r"[ա-ֆև]{2,24}"


def words(name, sep, pattern, limit):
    with open(f"{src}/{name}", encoding="utf-8") as f:
        return unique((line.split(sep)[0].strip().lower() for line in f), pattern, limit)


def names(name, pattern, limit):
    """Wikidata labels: "Майкл / Михаэль" holds several spellings of one name."""
    with open(f"{src}/{name}", encoding="utf-8", newline="") as f:
        labels = [row[0] for row in csv.reader(f)][1:]
    return unique((p.strip().lower() for label in labels for p in label.split("/")), pattern, limit)


def unique(items, pattern, limit):
    result = dict.fromkeys(w for w in items if re.fullmatch(pattern, w))
    return list(result)[:limit]


def interleave(*lists):
    """Keeps each list's order; the n-th entry of every list lands near rank n * len(lists)."""
    longest = max(map(len, lists))
    return list(dict.fromkeys(l[i] for i in range(longest) for l in lists if i < len(l)))


lists = {
    "passwords": words("xato1m.txt", "\n", r"[!-~]{3,24}", 40000),
    "en": words("en_50k.txt", " ", EN, 30000),
    "ru": words("ru_50k.txt", " ", RU, 50000),
    "hy": words("hy_keyman.tsv", "\t", HY, 30000),
    "names": interleave(
        names("names_ru.csv", RU, 2500), names("names_hy.csv", HY, 1000), names("names_en.csv", EN, 3000),
        names("sur_ru.csv", RU, 5000), names("sur_hy.csv", HY, 1000)),
}
best = {}
for key, items in lists.items():
    for rank, word in enumerate(items):
        if word not in best or rank < best[word][0]:
            best[word] = (rank, key)
for key, items in lists.items():
    kept = [w for w in items if best[w][1] == key]
    with open(f"{out}/{key}.txt", "w", encoding="utf-8") as f:
        f.write("\n".join(kept) + "\n")
    print(key, len(kept))
