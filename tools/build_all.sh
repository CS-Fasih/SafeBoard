#!/usr/bin/env bash
# Builds every language pack from prepared corpora. See docs/LANGUAGE_DATA.md for the data layout.
#   tools/build_all.sh <data-dir> <output-dir> [language ...]
set -euo pipefail
export LC_ALL=C.UTF-8  # the JVM decodes arguments with the locale
here=$(cd "$(dirname "$0")" && pwd)
data=$1; out=$2; shift 2
bin=${TOOLS_BIN:-tools/build/install/tools/bin/tools}
latin=abcdefghijklmnopqrstuvwxyz
arabic=ابپتٹثجچحخدڈذرڑزژسشصضطظعغفقکگلمنںوہھیے
devanagari=$(python3 -c "print(''.join(chr(c) for c in range(0x902,0x94e) if chr(c).isprintable() and c not in (0x93c,0x929,0x931,0x934)))")
bengali=$(python3 -c "import unicodedata as u; print(''.join(chr(c) for c in range(0x981,0x9d8) if u.category(chr(c))!='Cn' and c not in (0x9bc,)))")
mkdir -p "$out"

build() { # tag words bigrams trigrams alphabet frequency aosp corpora...
  local tag=$1 words=$2 bi=$3 tri=$4 alphabet=$5 freq=$6 aosp=$7; shift 7
  local args=(build --tag "$tag" --words "$words" --bigrams "$bi" --trigrams "$tri" --alphabet "$alphabet" --out "$out/$tag.sbd")
  [ "$freq" = - ] || args+=(--freq "$data/freq/$freq.tsv")
  [ "$aosp" = - ] || for a in ${aosp//,/ }; do args+=(--aosp "$data/aosp/$a.gz"); done
  for c in "$@"; do args+=(--corpus "$data/text/$c.txt"); done
  [ ! -f "$here/data/${tag}_extra.txt" ] || args+=(--extra "$here/data/${tag}_extra.txt")
  "$bin" "${args[@]}"
}

one() {
  case $1 in
    en) build en 100000 1300000 2000000 $latin en en,en_US,en_GB en.subs en.reddit ;;
    ur) build ur 45000 350000 350000 $arabic ur - ur.rup ur.web ur.subs ;;
    # Chat messages are a small corpus but show how people really spell, so they count ten times.
    ur_Latn) build ur_Latn 50000 380000 380000 $latin - - ur_Latn.rup $(yes ur_Latn.social | head -10) ;;
    hi) build hi 45000 300000 300000 "$devanagari" hi - hi.web hi.subs ;;
    bn) build bn 45000 220000 180000 "$bengali" bn - bn.web bn.subs ;;
    ar) build ar 70000 280000 220000 $arabic ar - ar.subs ar.web ;;
    fa) build fa 50000 260000 220000 $arabic fa - fa.subs fa.web ;;
    he) build he 60000 240000 180000 אבגדהוזחטיךכלםמןנסעףפץצקרשת he iw he.subs ;;
    ru) build ru 80000 280000 220000 абвгдежзийклмнопрстуфхцчшщъыьэюя ru ru ru.subs ;;
    uk) build uk 60000 220000 160000 абвгґдеєжзиіїйклмнопрстуфхцчшщьюя uk - uk.web uk.subs ;;
    el) build el 60000 240000 200000 αβγδεζηθικλμνξοπρστυφχψω el el el.subs ;;
    es) build es 65000 320000 320000 $latin es es es.subs ;;
    fr) build fr 65000 320000 320000 $latin fr fr fr.subs ;;
    de) build de 75000 300000 280000 $latin de de de.subs ;;
    it) build it 65000 280000 260000 $latin it it it.subs ;;
    pt) build pt 65000 300000 300000 $latin pt pt_BR pt_br.subs ;;
    nl) build nl 55000 260000 240000 $latin nl nl nl.subs ;;
    tr) build tr 75000 260000 200000 $latin tr tr tr.subs ;;
    pl) build pl 75000 260000 200000 $latin pl pl pl.subs ;;
    id) build id 45000 280000 240000 $latin id - id.subs id.web ;;
    ms) build ms 40000 200000 160000 $latin ms - ms.subs ms.web ;;
    tl) build tl 40000 200000 160000 $latin fil - tl.web tl.subs ;;
    sv) build sv 55000 240000 200000 $latin sv sv sv.subs ;;
    da) build da 55000 240000 200000 ${latin}æ da da da.subs ;;
    nb) build nb 55000 240000 200000 ${latin}æ nb nb no.subs ;;
    fi) build fi 75000 220000 160000 $latin fi fi fi.subs ;;
    cs) build cs 75000 240000 180000 $latin cs cs cs.subs ;;
    ro) build ro 60000 240000 200000 $latin ro ro ro.subs ;;
    hu) build hu 75000 240000 180000 $latin hu - hu.subs ;;
    *) echo "unknown language $1" >&2; return 1 ;;
  esac
}

[ $# -gt 0 ] || set -- en ur ur_Latn hi bn ar fa he ru uk el es fr de it pt nl tr pl id ms tl sv da nb fi cs ro hu
for l in "$@"; do one "$l"; done
