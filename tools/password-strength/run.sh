#!/usr/bin/env bash
# Compiles the estimator, runs the self-check and compares it with zxcvbn4j and nbvcxz.
#   tools/password-strength/run.sh check            self-check only (no downloads)
#   tools/password-strength/run.sh dev|heldout      self-check and comparison on that test set
#   tools/password-strength/run.sh lists            rebuilds lists/ from the sources in README.md
# Downloads and results go to $WORK (default: ~/.cache/tatrak-password-strength), never to the repository.
# Run it through tools/run-heavy.sh --mem 2000 --timeout 15m -- tools/password-strength/run.sh dev
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
umask 077  # jars from this directory are run: nobody else may write there
work=${WORK:-${XDG_CACHE_HOME:-$HOME/.cache}/tatrak-password-strength}
java=${JAVA_HOME:?run it through tools/run-heavy.sh, which sets JAVA_HOME}/bin/java
mkdir -p "$work"/{jars,dl,test,sets,out}

seclists=https://raw.githubusercontent.com/danielmiessler/SecLists/da69f339c9e22edb813a35046ef0a72f6e046638/Passwords/Common-Credentials
frequency=https://raw.githubusercontent.com/hermitdave/FrequencyWords/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018
keyman=https://raw.githubusercontent.com/dotland/lexical-model-hy/c98cca61563044e4607164ba9ee3d36774dc87ca/dotland.hy.armenian/source
hunspell=https://raw.githubusercontent.com/wooorm/dictionaries/8cfea406b505e4d7df52d5a19bce525df98c54ab/dictionaries
faker=https://raw.githubusercontent.com/joke2k/faker/a96131c9f9cec3be92b137505c0a7fc70bc06fb7/faker/providers/person
maven=https://repo1.maven.org/maven2

fetch() { # file url sha256
  [ -s "$work/$1" ] || timeout 300 curl -sSfL -o "$work/$1" "$2"
  echo "$3  $work/$1" | sha256sum -c --quiet
}

wikidata() { # file language property countries
  [ -s "$work/dl/$1" ] || timeout 100 curl -sSfL -G -H 'Accept: text/csv' -o "$work/dl/$1" https://qlever.dev/api/wikidata \
    --data-urlencode "query=PREFIX wdt: <http://www.wikidata.org/prop/direct/>
PREFIX wd: <http://www.wikidata.org/entity/>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
SELECT ?l (COUNT(DISTINCT ?p) AS ?n) WHERE { VALUES ?c {$4} ?p wdt:P27 ?c . ?p wdt:$3 ?i . ?i rdfs:label ?l .
FILTER(LANG(?l)=\"$2\") } GROUP BY ?l ORDER BY DESC(?n) ?l"
}

xato() { fetch dl/xato1m.txt $seclists/xato-net-10-million-passwords-1000000.txt 424a3e03a17df0a2bc2b3ca749d81b04e79d59cb7aeec8876a5a3f308d0caf51; }

if [ "${1:-}" = lists ]; then
  xato
  fetch dl/en_50k.txt $frequency/en/en_50k.txt 5351ff405b1126ef555791dd4d9798a48e3e9a501a9fc481a9da957752cfb458
  fetch dl/ru_50k.txt $frequency/ru/ru_50k.txt 6095f507cc167488ec66ada5a85ac50433503a08ad24a07c6eabdf54352c4e7f
  fetch dl/hy_keyman.tsv $keyman/wordlist.tsv 4d67a365c4cc32a2e61e5051812bd745c693bb2a9917fcdc693c3b23365f476e
  # Wikidata changes daily, so these five cannot be pinned
  ru="wd:Q159 wd:Q15180 wd:Q34266 wd:Q184 wd:Q212" hy="wd:Q399 wd:Q132856"
  wikidata names_ru.csv ru P735 "$ru"; wikidata sur_ru.csv ru P734 "$ru"
  wikidata names_hy.csv hy P735 "$hy"; wikidata sur_hy.csv hy P734 "$hy"
  wikidata names_en.csv en P735 "wd:Q30 wd:Q145"
  exec timeout 120 python3 -I "$here/build_lists.py" "$work/dl" "$here/lists"
fi

jar() { find ~/.gradle/caches/modules-2/files-2.1 -name "$1" | sort -V | tail -1; }
stdlib=$(jar kotlin-stdlib-2.4.21.jar)
compiler=$(for j in kotlin-compiler-embeddable-2.4.21 kotlin-script-runtime-2.4.21 kotlin-daemon-embeddable-2.4.21 \
  'kotlin-reflect-*' 'kotlinx-coroutines-core-jvm-*' annotations-13.0; do printf '%s:' "$(jar "$j.jar")"; done)$stdlib
compile() { # output classpath files...
  local out=$1 cp=$2; shift 2
  timeout 300 "$java" --enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow -Xmx1500m -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -jvm-target 17 -cp "$cp" -d "$out" "$@"
}

ours=$work/out/ours.jar
compile "$ours" "$stdlib" "$here/PasswordStrength.kt" "$here/SelfCheck.kt"
timeout 60 "$java" -cp "$ours:$stdlib" am.cyberhayq.chat.password.SelfCheckKt "$here/lists"
[ "${1:-check}" = check ] && exit

fetch jars/zxcvbn-1.8.2.jar $maven/com/nulab-inc/zxcvbn/1.8.2/zxcvbn-1.8.2.jar 72df1a5bc58fa054e6f8aaf312c41d4eff17f7a66bbc7c94c3138fcd770b9a0c
fetch jars/nbvcxz-1.5.1.jar $maven/me/gosimple/nbvcxz/1.5.1/nbvcxz-1.5.1.jar e640b177c1fcc709a01afef8036061e04eac54b6f9024e4b457cc12f973fc93d
xato
ln -sf ../dl/xato1m.txt "$work/test/xato1m.txt"
fetch test/pwdb10m.txt $seclists/Pwdb_top-10000000.txt 18dc49ca32b62455a61e3398f4ab9f93eb700ff142fa0d4b9fd11a727f3b80e4
fetch test/ru.dic $hunspell/ru/index.dic f6047416a0204adbecf3a451b874ec8a97ee37e2cbc714466ef04d8dbcc0d6fc
fetch test/hy.dic $hunspell/hy/index.dic 53530792b4937e4b8cd387e28ff45884e42742c8218d8ba4510804efcfb81084
fetch test/en.dic $hunspell/en/index.dic f0b1a234bd178bdd01875b2a392a9647f888b8fe879f79c52aae62c2759b3647
for l in ru_RU:94e8ce062bf1eb619935ca88d4d45c7d8f1d7c70d778e3e7b503817e942006c3 hy_AM:d9294e6d86f00b7d93e4eb7afc66615192394f2c804e04afa8ef452df8fab864 en_US:6f8e0ea280dd8875f06c804c1855c7da01df8db04d51f16be1877aa11c3bfe58; do
  fetch "test/names_${l%:*}.py" "$faker/${l%:*}/__init__.py" "${l#*:}"
done
fetch test/eff.txt https://www.eff.org/files/2016/07/18/eff_large_wordlist.txt addd35536511597a02fa0a9ff1e5284677b8883b83e986e43f15a3db996b903e
libraries=$work/jars/zxcvbn-1.8.2.jar:$work/jars/nbvcxz-1.5.1.jar
timeout 300 python3 -I "$here/make_testsets.py" "$work/test" "$work/sets" ${libraries/:/ } "$here/lists"
compile "$work/out/compare.jar" "$stdlib:$ours:$libraries" "$here/Compare.kt"
timeout 800 "$java" -Xmx1500m -cp "$work/out/compare.jar:$ours:$stdlib:$libraries" am.cyberhayq.chat.password.CompareKt \
  "$here/lists" "$work/sets/$1.tsv" | tee "$work/out/$1.log"
