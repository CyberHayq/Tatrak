#!/usr/bin/env python3
"""Writes dev.tsv and heldout.tsv: set name, log10 of the true number of guesses, password.

    python3 -I make_testsets.py CORPUS_DIR OUT_DIR ZXCVBN_JAR NBVCXZ_JAR LISTS_DIR

The truth is the size of the generator (what an attacker who knows the recipe has to try) or the rank
in a public leak list. The words come from sources that are not used for lists/ (Faker names,
Hunspell dictionaries, the EFF list). Words are split between the two files by hash, so no word is in
both; sets marked H are in the held-out file only, so they show patterns nobody tuned for.
"""
import hashlib
import math
import random
import re
import string
import sys
import zipfile

corpus, out, zxcvbn_jar, nbvcxz_jar, lists = sys.argv[1:]
N = 400


def read(name):
    with open(f"{corpus}/{name}", encoding="utf-8", errors="replace") as f:
        return f.read()


def half(items, dev):
    return sorted(w for w in set(items) if (hashlib.sha256(w.encode()).digest()[0] < 128) == dev)


def faker_names(locale):
    text = read(f"names_{locale}.py")
    first = {m for block in re.findall(r"first_names_(?:fe)?male = (?:OrderedDict)?\((.*?)\n    \)", text, re.S)
             for m in re.findall(r'"(\w+)"', block)}
    last = {m for block in re.findall(r"last_names(?:_male)? = (?:OrderedDict)?\((.*?)\n    \)", text, re.S)
            for m in re.findall(r'"(\w+)"', block)}
    return first, last


def hunspell(lang, pattern):
    stems = (line.split("/")[0] for line in read(f"{lang}.dic").splitlines()[1:])
    return [w for w in stems if re.fullmatch(pattern, w)]


NAMES = {l: faker_names(loc) for l, loc in (("ru", "ru_RU"), ("hy", "hy_AM"), ("en", "en_US"))}
WORDS = {"ru": hunspell("ru", "[а-яё]{4,10}"), "hy": hunspell("hy", "[ա-ֆև]{4,10}"), "en": hunspell("en", "[a-z]{4,10}")}
EFF = [line.split("\t")[1] for line in read("eff.txt").splitlines()]

QWERTY = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
LAYOUT = {"ru": dict(zip("йцукенгшщзхъфывапролджэячсмитьбюё", QWERTY + "`")),
          "hy": dict(zip("քոեռտըւիօպխծշասդֆգհյկլզղցվբնմէթփձջևրչճժ", "qwertyuiop[]\\asdfghjklzxcvbnm123457890="))}
TRANSLIT = {"ru": dict(zip("абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
            "a b v g d e e|yo zh|j z i y|i|j k l m n o p r s t u f h|kh|x c|ts ch|4 sh|w sch|sh _ y|i _|' e yu|u ya|ia|ja".split())),
            "hy": dict(zip("աբգդեզէըթժիլխծկհձղճմյնշոչպջռսվտրցւփքօֆև",
            "a b g d e|ye z e y|@ t zh i l kh|x ts|c k h dz gh|x ch m y n sh|w o|vo ch p j r s v t r c|ts v p q|k o f ev".split()))}
YEARS = [str(y) for y in range(1950, 2016)]
KB_ROWS = {"en": ["1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"],
           "ru": ["йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"],
           "hy": ["էթփձջրչճժծ", "քոեռտըւիօպ", "ասդֆգհյկլ", "զղցվբնմ"]}


def l2(x):
    return math.log10(x)


def translit(rnd, word, lang):
    word = word.replace("ու", "u")  # one sound, written with two letters
    return "".join(rnd.choice(TRANSLIT[lang].get(c, c).split("|")) for c in word).replace("_", "")


def translit_variants(lang):
    return 2  # typical number of spellings per word; the exact number differs from word to word


def walks(rows):
    """Straight runs of 4 to 10 keys in either direction."""
    found = set()
    for row in rows:
        for r in (row, row[::-1]):
            for i in range(len(r)):
                found.update(r[i:i + n] for n in range(4, 11) if i + n <= len(r))
    return sorted(found)


def generate(dev):
    rnd = random.Random(1 if dev else 2)
    sets = {}

    def add(name, make, size=None, count=N):
        rows = {}
        for _ in range(count * 3):
            made = make()
            password, truth = made if size is None else (made, l2(size))
            rows[password] = truth
            if len(rows) == count:
                break
        sets[name] = rows

    def case(w):
        return w.capitalize() if rnd.random() < 0.5 else w

    for lang in ("ru", "hy", "en"):
        first, last = half(NAMES[lang][0], dev), half(NAMES[lang][1], dev)
        words = half(WORDS[lang], dev)
        pick, r3 = rnd.choice, lambda: str(rnd.randrange(1000))
        add(f"name+year {lang}", lambda: case(pick(first)) + pick(YEARS), len(first) * 2 * len(YEARS))
        add(f"word+number {lang}", lambda: case(pick(words)) + r3(), len(words) * 2 * 1000)
        w = walks(KB_ROWS[lang])
        add(f"walk+digits {lang}", lambda: pick(w) + str(rnd.randrange(100)), len(w) * 100)
        phrase = lambda n: " ".join(pick(words) for _ in range(n))
        for n in (2, 3, 4):
            add(f"{n} random words {lang}", lambda: phrase(n), len(words) ** n)
        alphabet = {"ru": "абвгдежзийклмнопрстуфхцчшщъыьэюя", "hy": "աբգդեզէըթժիլխծկհձղճմյնշոչպջռսվտրցւփքօֆ",
                    "en": string.ascii_lowercase}[lang]
        for n in (6, 9, 12):
            add(f"random letters {n} {lang}", lambda: "".join(pick(alphabet) for _ in range(n)), len(alphabet) ** n)
        if lang != "en":
            both = first + rnd.sample(words, len(first))
            layout = LAYOUT[lang]
            add(f"wrong layout+digits {lang}",
                lambda: "".join(layout.get(c, c) for c in pick(both).lower()) + str(rnd.randrange(100)), len(both) * 100)
            add(f"translit+year {lang}", lambda: case(translit(rnd, pick(both).lower(), lang)) + pick(YEARS),
                len(both) * translit_variants(lang) * 2 * len(YEARS))
        if not dev:
            add(f"H name+surname {lang}", lambda: pick(first) + pick(["", " ", ".", "_"]) + pick(last),
                len(first) * len(last) * 4)
            add(f"H two names {lang}", lambda: pick(first).lower() + pick(["", "+", "и", "&"]) + pick(first).lower(),
                len(first) ** 2 * 4)
            add(f"H name+date {lang}", lambda: case(pick(first)) + "%02d%s%02d%s%s" % (
                rnd.randint(1, 28), (s := pick(["", "."])), rnd.randint(1, 12), s, pick(YEARS)),
                len(first) * 2 * 2 * 28 * 12 * len(YEARS))
            add(f"H name twice+digit {lang}", lambda: pick(first) * 2 + str(rnd.randrange(10)), len(first) * 10)
            add(f"H word+symbol+year {lang}", lambda: case(pick(words)) + pick("!@#$%&*-_.") + pick(YEARS),
                len(words) * 2 * 10 * len(YEARS))
    for n in (4, 5, 6, 8, 12):
        add(f"random ASCII {n}", lambda: "".join(chr(rnd.randint(33, 126)) for _ in range(n)), 94 ** n)
    for n in (8, 12):
        add(f"random letters+digits {n}",
            lambda: "".join(rnd.choice(string.ascii_letters + string.digits) for _ in range(n)), 62 ** n)
    for n in (8, 12):
        add(f"random digits {n}", lambda: "".join(rnd.choice(string.digits) for _ in range(n)), 10 ** n)
    eff = half(EFF, dev)
    for n in (2, 4, 5):
        add(f"{n} EFF words", lambda: " ".join(rnd.choice(eff) for _ in range(n)), len(eff) ** n)
    if not dev:
        leet = str.maketrans("aeios", "@3!0$")
        def leet_word():
            w = rnd.choice(half(WORDS["en"], dev))
            return "".join(c.translate(leet) if rnd.random() < 0.5 else c for c in w).capitalize() + str(rnd.randrange(100)) + "!"
        words = half(WORDS["en"], dev)
        add("H l33t word+digits+!", leet_word, len(words) * 2 ** 3 * 100)
        add("H phone number ru", lambda: rnd.choice(["8", "7", "+7"]) + "9" + "%09d" % rnd.randrange(10 ** 9), 3 * 10 ** 9)
        add("H phone number hy", lambda: rnd.choice(["0", "374", "+374"]) + rnd.choice(["91", "93", "94", "77", "98", "55", "99", "95"])
            + "%06d" % rnd.randrange(10 ** 6), 24 * 10 ** 6)

    known = known_words()
    leaks = {"xato rank 100k-1M": ("xato1m.txt", 100_000, 1_000_000), "Pwdb rank 1M-10M": ("pwdb10m.txt", 1_000_000, 10_000_000)}
    seen = set()
    for name, (file, lo, hi) in leaks.items():
        rows = [w for w in read(file).split("\n")][:hi]
        pool = [(rank, w) for rank, w in enumerate(rows, 1)
                if rank > lo and re.fullmatch("[!-~]{6,40}", w) and w.lower() not in known and w not in seen]
        seen.update(rows)
        wanted = set(half([w for _, w in rnd.sample(pool, 20000)], dev))
        chosen = [(rank, w) for rank, w in pool if w in wanted]
        sets[name] = {w: l2(rank) for rank, w in rnd.sample(chosen, 5 * N)}
    return sets


def known_words():
    """Words in any dictionary of the compared estimators: their rank there would decide the result."""
    known = set()
    for jar in (zxcvbn_jar, nbvcxz_jar):
        with zipfile.ZipFile(jar) as z:
            for name in z.namelist():
                if "dictionaries/" in name and name.endswith(".txt"):
                    known.update(line.split()[0].lower() for line in z.read(name).decode().splitlines() if line.split())
    for name in ("passwords", "en", "ru", "hy", "names"):
        with open(f"{lists}/{name}.txt", encoding="utf-8") as f:
            known.update(f.read().split("\n"))
    return known


ours = set()
for name in ("passwords", "en", "ru", "hy", "names"):
    with open(f"{lists}/{name}.txt", encoding="utf-8") as f:
        ours.update(f.read().split("\n"))
for label, words in [(f"names {l}", NAMES[l][0]) for l in NAMES] + [(f"words {l}", WORDS[l]) for l in WORDS] + [("EFF", EFF)]:
    test = half([w.lower() for w in words], False)
    print(f"held-out source {label}: {len(test)} words, {sum(w in ours for w in test) / len(test):.0%} are in our lists")
for dev, file in ((True, "dev"), (False, "heldout")):
    sets = generate(dev)
    with open(f"{out}/{file}.tsv", "w", encoding="utf-8") as f:
        for name, rows in sets.items():
            for password, truth in rows.items():
                f.write(f"{name}\t{truth:.3f}\t{password}\n")
    print(file, len(sets), "sets,", sum(map(len, sets.values())), "passwords")
