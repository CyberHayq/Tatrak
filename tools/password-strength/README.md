# Password strength estimator: prototype and comparison

A standalone prototype for the optional database password: how many guesses a password needs, and how
long that takes. It is not part of the app and no build file refers to it. The dangerous error is calling
a weak password strong, so every simplification goes towards too few guesses.

- `PasswordStrength.kt`: the estimator, Kotlin stdlib and `java.text.Normalizer` only
- `lists/`: word lists (146,463 words, 1.86 MB; 0.63 MB as `tar | gzip -9`)
- `SelfCheck.kt`: every pattern, edge cases, time calculation; no framework
- `Compare.kt`, `make_testsets.py`: comparison with zxcvbn4j 1.8.2 and nbvcxz 1.5.1
- `build_lists.py`: makes `lists/` from the sources below

```sh
tools/run-heavy.sh --mem 2000 --timeout 15m -- tools/password-strength/run.sh check   # self-check
tools/run-heavy.sh --mem 2000 --timeout 15m -- tools/password-strength/run.sh dev     # or heldout
```

`run.sh` needs the Kotlin compiler from the Gradle cache. It downloads the two libraries and the test
corpora to `~/.cache/tatrak-password-strength` (or `$WORK`) and checks their SHA-256.

## Design

The password is cut into parts in every possible way and the cheapest way counts (dynamic programming over
code points). Costs are log10 of guesses, so the costs of the parts add up. Parts:

- a listed word costs its rank; plus something for capitals, l33t, reversal, the wrong keyboard layout
  (English/Russian and English/Armenian, both ways) and Latin transliteration
- **an unlisted word**: a letter-triple model learned from the lists tells words from random letters; a word-like
  run costs at most 10^5.5, one entry of a larger dictionary. zxcvbn has nothing like it: there an unlisted
  word is brute force, which fits the high share of word + number passwords it accepts below
- sequences, keyboard walks (English, Russian, two Armenian layouts, phone keypad), years, dates, repeats of
  earlier text, phone prefixes, and context words from the caller
- anything else is brute force with the size of its character class

Input is NFC-normalised, the Russian letter yo counts as ye, and only the first 128 code points are judged, which bounds the time.

The Armenian layout comes from two sources that agree on the letter rows: xkeyboard-config
`am(phonetic-alt)` and AOSP LatinIME `armenian_phonetic`. Their top rows differ, so walks know both and the
wrong-layout check knows only the first.

### Time to crack

`CrackTime.of(guessesLog10, secondsPerGuess)` returns seconds, a unit (seconds to centuries) and an amount.

1. **The attacker has the phone.** `secondsPerGuess` must be the measured time of the Keystore HMAC, *not* of
   Argon2id. The salt is readable to whoever has full access, so Argon2id can be computed on other
   hardware and only its result sent to the phone. Swapping the order (HMAC first) does not help. The slower
   of the two steps sets the rate. The HMAC time has not been measured on any phone.
2. **The Keystore key is extracted.** `GPU_SECONDS_PER_GUESS`: 1703 guesses per second on one RTX 4090 with
   Argon2id m=64 MiB, t=3, p=1
   ([hashcat 7.0.0 release notes](https://github.com/hashcat/hashcat/blob/fb4845e6f846370187b7fc02b6bf8850e7a0cf6e/docs/releases_notes_v7.0.0.md)).
   Tatrak uses p=4: that the rate is similar is an assumption (same memory, same passes). Attackers with
   more cards divide the time by their number.

At that rate 10^8 guesses take 16 hours, 10^10 take 68 days and 10^12 take 19 years, on one card. So 10^10
is a low limit for case 2.

### Memory

The password is never logged. `raw`, `text` and the re-read copies (l33t, layouts) are `IntArray`s that are
wiped. Not wiped: `subSequence` of a `String` argument (a `CharSequence` over a `CharArray` avoids that one),
the `String` that `Normalizer` returns when there are combining marks, hashes of parts in local variables, and
the per-prefix costs. JIT and garbage collector copies are out of reach.

## Sources and licences

| List | Source and revision | Licence |
|---|---|---|
| `passwords.txt` 34,729 | SecLists `da69f339c9e22edb813a35046ef0a72f6e046638`, `xato-net-10-million-passwords-1000000.txt`, first 40,000 | MIT |
| `en.txt` 24,527, `ru.txt` 47,285 | hermitdave/FrequencyWords `525f9b560de45753a5ea01069454e72e9aa541c6`, `content/2018`, first 30,000 and 50,000 | content CC BY-SA 4.0 (one-way compatible with GPLv3) |
| `hy.txt` 29,918 | dotland/lexical-model-hy `c98cca61563044e4607164ba9ee3d36774dc87ca` (Keyman), first 30,000 of 85,912 | MIT, (c) 2022 Dotland |
| `names.txt` 10,004 | Wikidata through `qlever.dev`, 2026-12-27: given and family names counted over people by citizenship; the queries are in `run.sh` | CC0 |

Each word stays only in the list where it ranks best. Wikidata changes, so a rebuild may differ in
`names.txt`; the other lists rebuild byte for byte. The Armenian name lists are small (277 given names, 197
family names): no larger one with a clear licence was found. Not used: Raven-SL/ru-pnames-list (no licence),
the Armenian list of FrequencyWords (6,874 words only).

If the lists move into the app, the app has to carry the MIT notices of SecLists and Dotland and the CC BY-SA
attribution (with a note that the lists were cut and filtered).

Used for test sets only, never stored here: Pwdb top 10M (SecLists), Hunspell dictionaries
(wooorm/dictionaries), names from joke2k/faker, the EFF large word list.

## Comparison

Words are split by hash into a development and a held-out half. The estimator was tuned on the development
sets only, frozen (SHA-256 `630070b0089fa4140a73423674858d37db2fc48b4922c1060c20ac3c22fa558b`), then run once
on the held-out sets; all tables below are that run. Sets marked `H` use recipes that did not exist
in the development sets; but the author knew them, and the estimator has phone prefixes, so the two phone sets
are no blind test. "+ lists" is zxcvbn4j with our word lists and a Russian keyboard.

Truth is the size of the generator, or the rank in a leak for passwords that no compared dictionary contains.
Share of the held-out source words that happen to be in our lists: names ru 71%, hy 50%, en 99%;
words ru 14%, hy 15%, en 44%; EFF 67%.

### Totals

Weak wrongly accepted, strong wrongly refused. The totals depend on the mix of sets, so compare columns, not
the absolute values.

| Limit | zxcvbn4j | zxcvbn4j + lists | nbvcxz | ours |
|---|---:|---:|---:|---:|
| 10^12, chosen for the app | **accepted 16.9%, refused 34.3%** | **accepted 10.1%, refused 34.4%** | **accepted 40.5%, refused 14.9%** | **accepted 3.4%, refused 21.4%** |
| 10^10| **accepted 31.4%, refused 31.3%** | **accepted 22.8%, refused 31.3%** | **accepted 51.2%, refused 7.3%** | **accepted 12.3%, refused 11.8%** |
| 10^8| **accepted 55.3%, refused 20.4%** | **accepted 47.0%, refused 20.4%** | **accepted 60.8%, refused 7.9%** | **accepted 29.6%, refused 14.0%** |
| 35 bits = 10^10.5, Molly's limit| **accepted 25.3%, refused 32.6%** | **accepted 17.7%, refused 32.7%** | **accepted 47.5%, refused 10.0%** | **accepted 9.8%, refused 14.8%** |

The 10^12 row comes from a second run on the same held-out sets with the unchanged estimator; the other rows
came out the same. The limit was chosen after the first results were known, so that row is no blind test.

A simple rule instead of an estimator, at least 15 characters and not in `passwords.txt`, accepts 16.4% of the
weak and refuses 57.9% of the strong passwords at 10^12.

At 10^12 ours, by set:

- refuses no phrase of four random words, and at most 0.8% of three
- refuses 67.5% of 8 random ASCII characters, 89.5% of 8 random letters and digits, 83% of 9 random Latin
  letters and every 12 random digits; of 12 random ASCII characters 0.8%
- accepts 39% of Armenian and 5.3% of Russian name + surname pairs, and 34% of Armenian, 21% of Russian and
  3.8% of English pairs of random words

The sections below are about 10^10 unless they name another limit.

### Where ours is worse

- Random passwords: at 10^10 ours refuses 26% of 9 random Latin letters (nbvcxz 6.5%), 34% of 8 random letters and
  digits (nbvcxz 14%), 14.5% of 8 random ASCII characters (nbvcxz 8.5%) and 51.5% of 12 random digits (zxcvbn4j 27%,
  nbvcxz 17%). It is also the only one that refuses some random passwords of 12 letters or
  letters and digits (up to 2%).
- English name + surname: 6.5% wrongly accepted, the others 0%.
- Two EFF words: 37% wrongly accepted, zxcvbn4j 34.5%, nbvcxz 0.3% (nbvcxz ships the EFF list).
- Leaked passwords of rank 100k to 1M: 6.9% wrongly accepted, zxcvbn4j 5.7%.
- Name + date at 10^8: English 43% wrongly accepted (zxcvbn4j 7%, nbvcxz 14%), Russian 71% (zxcvbn4j + lists 60%).

### Weak for all of them

- Two random words: 58 to 94% accepted by ours at 10^10. The truth is 10^8.4 to 10^9.2, just below the limit.
- Armenian name + surname: 67% accepted by ours (zxcvbn4j + lists 80.5%, the others 100%); the name lists are
  too small.

### Wrongly accepted and refused at 10^10, by set

| Set | truth | zxcvbn4j | zxcvbn4j+lists | nbvcxz | ours |
|---|---:|---:|---:|---:|---:|
| name+year ru | 4.4 | accepted 26.0% | accepted 4.0% | accepted 87.3% | accepted 0.5% |
| word+number ru | 7.9 | accepted 78.0% | accepted 57.8% | accepted 98.5% | accepted 6.5% |
| walk+digits ru | 4.3 | accepted 21.3% | accepted 0.0% | accepted 95.5% | accepted 0.0% |
| 2 random words ru | 9.2 | accepted 100.0% | accepted 98.0% | accepted 100.0% | accepted 94.0% |
| 3 random words ru | 13.7 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| 4 random words ru | 18.3 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| random letters 6 ru | 9.0 | accepted 0.0% | accepted 0.0% | accepted 92.8% | accepted 0.0% |
| random letters 9 ru | 13.5 | refused 100.0% | refused 100.0% | refused 0.0% | refused 6.3% |
| random letters 12 ru | 18.1 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.5% |
| wrong layout+digits ru | 4.6 | accepted 44.0% | accepted 44.0% | accepted 68.0% | accepted 5.5% |
| translit+year ru | 5.0 | accepted 39.0% | accepted 39.0% | accepted 49.3% | accepted 7.8% |
| H name+surname ru | 5.0 | accepted 98.8% | accepted 27.0% | accepted 100.0% | accepted 24.5% |
| H two names ru | 5.2 | accepted 96.0% | accepted 28.3% | accepted 100.0% | accepted 18.0% |
| H name+date ru | 7.2 | accepted 72.0% | accepted 20.8% | accepted 98.3% | accepted 21.0% |
| H name twice+digit ru | 3.3 | accepted 11.8% | accepted 2.5% | accepted 83.5% | accepted 1.5% |
| H word+symbol+year ru | 7.7 | accepted 78.8% | accepted 69.5% | accepted 100.0% | accepted 11.0% |
| name+year hy | 4.3 | accepted 15.8% | accepted 2.5% | accepted 85.5% | accepted 2.3% |
| word+number hy | 7.6 | accepted 74.8% | accepted 55.5% | accepted 97.8% | accepted 14.8% |
| walk+digits hy | 4.2 | accepted 13.0% | accepted 13.0% | accepted 94.5% | accepted 0.0% |
| 2 random words hy | 8.7 | accepted 99.8% | accepted 95.8% | accepted 100.0% | accepted 90.5% |
| 3 random words hy | 13.0 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| 4 random words hy | 17.4 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| random letters 6 hy | 9.5 | accepted 0.0% | accepted 0.0% | accepted 94.0% | accepted 0.0% |
| random letters 9 hy | 14.2 | refused 100.0% | refused 100.0% | refused 0.0% | refused 1.0% |
| random letters 12 hy | 19.0 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| wrong layout+digits hy | 4.5 | accepted 31.0% | accepted 31.0% | accepted 50.3% | accepted 3.0% |
| translit+year hy | 4.9 | accepted 36.3% | accepted 36.3% | accepted 58.5% | accepted 3.3% |
| H name+surname hy | 5.3 | accepted 100.0% | accepted 80.5% | accepted 100.0% | accepted 67.0% |
| H two names hy | 5.0 | accepted 93.0% | accepted 38.5% | accepted 99.8% | accepted 32.3% |
| H name+date hy | 7.2 | accepted 62.3% | accepted 30.8% | accepted 98.3% | accepted 31.3% |
| H name twice+digit hy | 3.2 | accepted 4.8% | accepted 0.3% | accepted 74.0% | accepted 1.8% |
| H word+symbol+year hy | 7.5 | accepted 76.8% | accepted 65.8% | accepted 99.0% | accepted 16.5% |
| name+year en | 4.7 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 0.0% |
| word+number en | 7.5 | accepted 11.5% | accepted 11.5% | accepted 28.5% | accepted 1.0% |
| walk+digits en | 4.2 | accepted 0.0% | accepted 0.0% | accepted 0.3% | accepted 0.0% |
| 2 random words en | 8.4 | accepted 60.8% | accepted 60.0% | accepted 62.8% | accepted 58.0% |
| 3 random words en | 12.6 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| 4 random words en | 16.7 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| random letters 6 en | 8.5 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 0.0% |
| random letters 9 en | 12.7 | refused 100.0% | refused 100.0% | refused 6.5% | refused 26.0% |
| random letters 12 en | 17.0 | refused 0.0% | refused 0.0% | refused 0.0% | refused 2.0% |
| H name+surname en | 5.8 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 6.5% |
| H two names en | 5.7 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 0.5% |
| H name+date en | 7.5 | accepted 0.0% | accepted 0.0% | accepted 0.8% | accepted 0.5% |
| H name twice+digit en | 3.5 | accepted 0.0% | accepted 0.0% | accepted 14.0% | accepted 0.0% |
| H word+symbol+year en | 7.3 | accepted 19.0% | accepted 19.0% | accepted 22.5% | accepted 2.5% |
| random ASCII 4 | 7.9 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 0.0% |
| random ASCII 5 | 9.9 | accepted 0.0% | accepted 0.0% | accepted 0.0% | accepted 0.0% |
| random ASCII 6 | 11.8 | refused 100.0% | refused 100.0% | refused 100.0% | refused 98.3% |
| random ASCII 8 | 15.8 | refused 100.0% | refused 100.0% | refused 8.5% | refused 14.5% |
| random ASCII 12 | 23.7 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| random letters+digits 8 | 14.3 | refused 100.0% | refused 100.0% | refused 13.8% | refused 33.8% |
| random letters+digits 12 | 21.5 | refused 0.0% | refused 0.0% | refused 0.0% | refused 1.8% |
| random digits 8 | 8.0 | accepted 0.0% | accepted 0.0% | accepted 2.8% | accepted 0.0% |
| random digits 12 | 12.0 | refused 26.8% | refused 26.8% | refused 16.8% | refused 51.5% |
| 2 EFF words | 7.2 | accepted 34.5% | accepted 33.0% | accepted 0.3% | accepted 37.3% |
| 4 EFF words | 14.3 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| 5 EFF words | 17.9 | refused 0.0% | refused 0.0% | refused 0.0% | refused 0.0% |
| H l33t word+digits+! | 7.1 | accepted 16.3% | accepted 15.8% | accepted 37.0% | accepted 0.8% |
| H phone number ru | 9.5 | accepted 57.3% | accepted 57.0% | accepted 79.3% | accepted 0.0% |
| H phone number hy | 7.4 | accepted 55.3% | accepted 55.3% | accepted 69.3% | accepted 0.0% |
| xato rank 100k-1M | 5.8 | accepted 5.7% | accepted 5.7% | accepted 15.7% | accepted 6.9% |
| Pwdb rank 1M-10M | 6.7 | accepted 8.9% | accepted 8.9% | accepted 18.2% | accepted 6.4% |
| **All sets** | | **accepted 31.4%, refused 31.3%** | **accepted 22.8%, refused 31.3%** | **accepted 51.2%, refused 7.3%** | **accepted 12.3%, refused 11.8%** |

### Error by set

Median of log10(estimate) - log10(truth), with the 10th and 90th percentile. Above zero is an overestimate.

| Set | truth | zxcvbn4j | zxcvbn4j+lists | nbvcxz | ours |
|---|---:|---:|---:|---:|---:|
| name+year ru | 4.4 | +3.7 (+1.7..+6.6) | +1.1 (+0.1..+4.6) | +8.7 (+4.7..+17.6) | +1.2 (+0.1..+3.6) |
| word+number ru | 7.9 | +3.1 (+1.1..+5.1) | +2.3 (-0.3..+4.8) | +11.1 (+6.1..+15.1) | -0.6 (-2.1..+1.5) |
| walk+digits ru | 4.3 | +3.7 (+1.7..+6.7) | +1.3 (+0.8..+1.5) | +9.7 (+5.7..+15.7) | +0.1 (-0.8..+0.4) |
| 2 random words ru | 9.2 | +8.5 (+4.8..+10.8) | +6.8 (+3.6..+10.1) | +26.4 (+18.4..+30.4) | +2.7 (+1.2..+5.8) |
| 3 random words ru | 13.7 | +12.3 (+9.2..+16.2) | +10.9 (+6.3..+14.7) | +37.3 (+31.3..+45.3) | +4.6 (+2.2..+7.8) |
| 4 random words ru | 18.3 | +16.7 (+11.7..+20.7) | +14.4 (+9.3..+18.9) | +50.2 (+40.2..+58.2) | +6.4 (+3.6..+10.0) |
| random letters 6 ru | 9.0 | -3.0 (-3.0..-3.0) | -3.0 (-3.0..-3.0) | +3.0 (+3.0..+3.0) | -0.6 (-2.2..-0.0) |
| random letters 9 ru | 13.5 | -4.5 (-4.5..-4.5) | -4.5 (-4.5..-4.5) | +4.5 (+4.5..+4.5) | -1.0 (-2.9..-0.0) |
| random letters 12 ru | 18.1 | -6.1 (-6.1..-6.1) | -6.1 (-6.1..-6.1) | +5.9 (+5.9..+5.9) | -1.6 (-3.6..-0.0) |
| wrong layout+digits ru | 4.6 | +4.4 (+1.5..+7.1) | +4.4 (+1.5..+7.1) | +7.3 (+2.2..+10.2) | +3.0 (+0.9..+3.7) |
| translit+year ru | 5.0 | +4.0 (+0.9..+7.0) | +4.0 (+0.9..+7.0) | +4.9 (+1.0..+9.3) | +1.4 (+0.1..+4.5) |
| H name+surname ru | 5.0 | +9.0 (+6.0..+12.0) | +3.5 (+1.7..+6.8) | +22.5 (+17.0..+28.5) | +3.1 (+1.5..+6.1) |
| H two names ru | 5.2 | +7.9 (+5.5..+11.8) | +3.4 (+1.6..+7.3) | +22.3 (+14.8..+28.8) | +2.4 (+0.3..+5.7) |
| H name+date ru | 7.2 | +3.8 (+1.6..+6.5) | +1.0 (-0.1..+4.8) | +10.0 (+5.4..+19.8) | +1.2 (+0.0..+3.8) |
| H name twice+digit ru | 3.3 | +4.3 (+2.4..+7.3) | +1.8 (+1.0..+5.3) | +21.7 (+0.6..+33.7) | +2.3 (+1.3..+4.7) |
| H word+symbol+year ru | 7.7 | +3.4 (+0.4..+5.3) | +3.3 (+0.4..+5.3) | +13.8 (+4.9..+17.8) | +1.2 (-1.3..+2.5) |
| name+year hy | 4.3 | +3.7 (+1.7..+5.7) | +1.7 (+0.2..+4.6) | +8.8 (+4.8..+13.7) | +1.7 (+0.2..+4.1) |
| word+number hy | 7.6 | +3.4 (+0.4..+5.4) | +2.4 (-0.4..+4.4) | +11.4 (+5.4..+15.4) | +0.6 (-1.8..+3.0) |
| walk+digits hy | 4.2 | +2.8 (+1.8..+5.8) | +2.8 (+1.8..+5.8) | +7.8 (+5.8..+13.8) | +0.3 (-0.7..+3.1) |
| 2 random words hy | 8.7 | +8.3 (+4.3..+11.3) | +6.2 (+2.4..+9.3) | +24.8 (+16.8..+30.8) | +3.2 (+1.4..+6.5) |
| 3 random words hy | 13.0 | +12.0 (+8.0..+16.0) | +10.3 (+6.0..+14.0) | +38.0 (+28.0..+44.0) | +5.3 (+3.3..+9.4) |
| 4 random words hy | 17.4 | +16.6 (+12.3..+20.6) | +14.3 (+9.3..+18.5) | +49.2 (+41.2..+57.2) | +7.3 (+4.9..+11.8) |
| random letters 6 hy | 9.5 | -3.5 (-3.5..-3.5) | -3.5 (-3.5..-3.5) | +2.5 (+2.5..+2.5) | +0.0 (-2.0..+0.0) |
| random letters 9 hy | 14.2 | -5.2 (-5.2..-5.2) | -5.2 (-5.2..-5.2) | +3.8 (+3.8..+3.8) | -0.7 (-2.6..+0.0) |
| random letters 12 hy | 19.0 | -7.0 (-7.0..-7.0) | -7.0 (-7.0..-7.0) | +5.0 (+5.0..+5.0) | -1.1 (-3.0..+0.0) |
| wrong layout+digits hy | 4.5 | +3.5 (+1.5..+6.5) | +3.5 (+1.5..+6.5) | +5.6 (+1.8..+9.5) | +1.5 (+0.4..+4.0) |
| translit+year hy | 4.9 | +4.1 (+1.1..+7.2) | +4.1 (+1.0..+7.2) | +5.6 (+0.9..+9.9) | +1.1 (+0.0..+3.3) |
| H name+surname hy | 5.3 | +10.4 (+7.7..+12.8) | +7.3 (+3.6..+10.7) | +26.2 (+20.2..+32.2) | +5.6 (+1.4..+10.4) |
| H two names hy | 5.0 | +7.0 (+5.0..+11.0) | +4.1 (+1.8..+7.5) | +19.0 (+15.0..+26.5) | +3.4 (+0.5..+7.6) |
| H name+date hy | 7.2 | +3.3 (+1.8..+5.3) | +1.2 (-0.2..+4.1) | +8.4 (+5.3..+17.9) | +1.3 (-0.1..+4.1) |
| H name twice+digit hy | 3.2 | +4.4 (+2.4..+6.4) | +2.4 (+1.1..+4.6) | +21.8 (+0.7..+29.8) | +2.6 (+1.3..+5.0) |
| H word+symbol+year hy | 7.5 | +3.5 (+0.7..+5.5) | +3.3 (+0.6..+4.9) | +14.1 (+5.2..+18.1) | +1.5 (-0.2..+3.9) |
| name+year en | 4.7 | +0.0 (-0.4..+0.5) | +0.0 (-0.4..+0.5) | -0.0 (-0.7..+0.5) | +0.6 (-0.4..+1.2) |
| word+number en | 7.5 | -0.0 (-1.1..+2.7) | -0.0 (-1.1..+2.7) | +0.5 (-1.4..+4.7) | -1.1 (-1.7..+0.6) |
| walk+digits en | 4.2 | +0.9 (-0.1..+1.5) | +0.9 (-0.1..+1.4) | +0.9 (-1.2..+2.2) | -0.1 (-1.3..+0.4) |
| 2 random words en | 8.4 | +2.4 (+0.3..+6.3) | +2.4 (+0.3..+6.3) | +2.6 (-0.1..+7.8) | +1.9 (+0.0..+3.5) |
| 3 random words en | 12.6 | +5.3 (+2.9..+8.9) | +5.3 (+2.9..+8.9) | +5.2 (+1.2..+11.0) | +3.3 (+1.2..+5.7) |
| 4 random words en | 16.7 | +7.7 (+4.6..+11.6) | +7.7 (+4.6..+11.6) | +7.0 (+2.4..+14.5) | +4.5 (+2.0..+6.8) |
| random letters 6 en | 8.5 | -2.5 (-2.5..-2.5) | -2.5 (-2.5..-2.5) | -0.0 (-1.6..-0.0) | -1.2 (-2.6..+0.0) |
| random letters 9 en | 12.7 | -3.7 (-4.1..-3.7) | -3.7 (-4.1..-3.7) | -0.0 (-2.2..-0.0) | -1.8 (-3.6..-0.3) |
| random letters 12 en | 17.0 | -5.0 (-5.5..-5.0) | -5.0 (-5.5..-5.0) | -0.0 (-2.7..-0.0) | -2.4 (-5.0..-0.7) |
| H name+surname en | 5.8 | +2.2 (-0.3..+2.3) | +2.2 (-0.3..+2.3) | +0.3 (-0.9..+1.2) | +2.2 (+0.9..+3.8) |
| H two names en | 5.7 | +2.3 (-1.0..+2.4) | +2.3 (-1.0..+2.4) | -0.5 (-1.7..+0.4) | +0.1 (-0.2..+2.9) |
| H name+date en | 7.5 | -0.3 (-1.0..+0.4) | -0.3 (-1.0..+0.4) | -0.1 (-1.1..+0.6) | +0.3 (-1.1..+1.3) |
| H name twice+digit en | 3.5 | +0.9 (+0.6..+1.2) | +0.9 (+0.6..+1.2) | +2.6 (+0.1..+6.8) | +1.7 (+0.8..+2.2) |
| H word+symbol+year en | 7.3 | +0.9 (+0.7..+3.7) | +0.9 (+0.7..+3.7) | +0.3 (-0.6..+3.7) | +0.4 (-1.3..+2.1) |
| random ASCII 4 | 7.9 | -3.9 (-3.9..-3.9) | -3.9 (-3.9..-3.9) | -2.1 (-2.9..-1.9) | -2.1 (-3.5..-1.4) |
| random ASCII 5 | 9.9 | -4.9 (-4.9..-4.9) | -4.9 (-4.9..-4.9) | -2.7 (-3.5..-2.5) | -2.5 (-4.0..-1.8) |
| random ASCII 6 | 11.8 | -5.8 (-5.8..-5.8) | -5.8 (-5.8..-5.8) | -3.5 (-4.6..-3.0) | -3.2 (-4.6..-2.2) |
| random ASCII 8 | 15.8 | -7.8 (-7.8..-7.8) | -7.8 (-7.8..-7.8) | -4.7 (-5.7..-4.1) | -4.3 (-6.2..-3.2) |
| random ASCII 12 | 23.7 | -11.7 (-11.7..-11.7) | -11.7 (-11.7..-11.7) | -6.8 (-7.9..-6.2) | -6.5 (-8.8..-4.9) |
| random letters+digits 8 | 14.3 | -6.3 (-6.3..-6.3) | -6.3 (-6.3..-6.3) | -3.4 (-4.6..-3.0) | -3.7 (-5.8..-2.3) |
| random letters+digits 12 | 21.5 | -9.5 (-9.5..-9.5) | -9.5 (-9.5..-9.5) | -5.4 (-6.8..-4.5) | -5.7 (-8.6..-3.9) |
| random digits 8 | 8.0 | -0.8 (-2.1..+0.0) | -0.8 (-2.1..+0.0) | -0.6 (-2.4..+1.4) | -1.4 (-2.2..-0.2) |
| random digits 12 | 12.0 | -1.5 (-2.7..-0.5) | -1.5 (-2.7..-0.5) | -0.5 (-2.4..+1.9) | -2.0 (-3.4..-0.8) |
| 2 EFF words | 7.2 | +2.4 (+1.2..+5.1) | +2.4 (+1.2..+5.1) | +1.0 (+0.3..+1.0) | +2.1 (+0.9..+4.2) |
| 4 EFF words | 14.3 | +8.5 (+6.0..+11.5) | +8.5 (+6.0..+11.5) | +2.9 (+1.8..+3.0) | +5.2 (+3.1..+7.8) |
| 5 EFF words | 17.9 | +11.6 (+8.8..+15.0) | +11.5 (+8.8..+15.0) | +4.0 (+2.6..+4.0) | +7.5 (+4.9..+10.3) |
| H l33t word+digits+! | 7.1 | +1.0 (-0.2..+3.8) | +0.9 (-0.2..+3.7) | +2.1 (-0.2..+5.6) | -0.7 (-1.3..+1.2) |
| H phone number ru | 9.5 | +0.7 (-0.6..+1.8) | +0.7 (-0.6..+1.8) | +1.6 (-0.6..+4.2) | -1.2 (-2.3..-0.1) |
| H phone number hy | 7.4 | +2.8 (+0.1..+4.1) | +2.8 (+0.1..+4.1) | +3.6 (+0.2..+6.1) | +0.2 (-0.8..+1.3) |
| xato rank 100k-1M | 5.8 | +0.3 (-1.3..+2.9) | +0.3 (-1.3..+2.9) | +0.5 (-1.7..+5.0) | -0.1 (-1.4..+3.4) |
| Pwdb rank 1M-10M | 6.7 | -0.0 (-1.8..+3.0) | -0.0 (-1.9..+2.9) | +0.2 (-2.2..+4.4) | -0.8 (-1.9..+2.3) |

### Single passwords, log10 of guesses

The Russian ones are described in English; `Compare.kt` has them as typed.

| Password | zxcvbn4j | zxcvbn4j+lists | nbvcxz | ours |
|---|---:|---:|---:|---:|
| `123456` | 0.3 | 0.3 | 0.0 | 0.0 |
| `Password1!` | 4.3 | 4.3 | 3.8 | 3.2 |
| `P@ssw0rd2024` | 4.2 | 4.2 | 5.4 | 3.1 |
| `anna199000` | 6.2 | 6.2 | 6.1 | 4.6 |
| `Anna1990!` | 6.0 | 6.0 | 4.9 | 5.3 |
| `aaaaaaaaaaaa` | 2.0 | 2.0 | 2.5 | 2.5 |
| `qwertyuiop12` | 4.2 | 4.2 | 3.3 | 3.6 |
| `k7#mQz2x` | 8.0 | 8.0 | 10.6 | 12.2 |
| `xK9#vTq2Lm` | 10.0 | 10.0 | 13.4 | 15.4 |
| Russian for "password" + `123` | 8.0 | 5.7 | 15.0 | 4.1 |
| first six keys of the Russian top row + `12345` | 8.0 | 5.4 | 11.8 | 2.2 |
| Russian for "hello" + `2024` | 8.0 | 4.3 | 13.1 | 3.6 |
| Natalya in Cyrillic + `1990` | 9.0 | 4.4 | 14.1 | 4.4 |
| `gfhjkm123` | 3.4 | 3.4 | 2.8 | 3.6 |
| Russian for "river lantern ticket pine" | 23.0 | 21.6 | 44.6 | 18.7 |
| `correct horse battery staple` | 20.3 | 20.3 | 5.0 | 16.4 |

### Size and speed

Desktop JVM, held-out run. Nothing was measured on a phone.

| | zxcvbn4j | zxcvbn4j + lists | nbvcxz | ours |
|---|---:|---:|---:|---:|
| Dictionaries and code | 0.50 MB jar | 0.50 MB jar + 1.86 MB | 0.76 MB jar | 1.86 MB + 478 lines |
| First load, ms | 87 | 67 | 92 | 170 |
| Heap kept, MB | 11.1 | 27.2 | 20.0 | 10.6 |
| Mean per password, ms | 0.12 | 0.19 | 5.76 | 0.03 |
| Slowest password, ms | 3.5 | 2.0 | 31.5 | 0.8 |

Our longest input (128 characters) takes 2.3 ms. First-load times depend on the order in which the four were
loaded (JVM warm-up).

## Limits

- Known phrases, quotes and song lines count as separate words, so they look stronger than they are.
- One transliteration scheme per language; Cyrillic letters that look like Latin ones are not recognised.
- The generated sets assume an attacker who knows the recipe, and the same author wrote the generators and the
  estimator. The two leak sets are the only independent ones, and they are mostly English.
- Only the first 128 code points are judged.
- It measures guessing only. A password that was reused and leaked elsewhere can still look strong.
