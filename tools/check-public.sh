#!/bin/bash
# This repository is public, and what was public once stays public. Looks at every commit about to leave for what must not:
# words from a list kept outside of the repository, addresses of machines, keys, pictures without a reason, other authors.
# What GitHub has already is public and not read again (`git fetch origin` first).
# As the hook `pre-push` it reads git's own lines; by hand: tools/check-public.sh [<from>..<to>]
# Red: a private word, a foreign host, a key, an attribution line, an author with a real address, a missing or empty list.
set -uo pipefail
export LC_ALL=C.UTF-8
root=$(git rev-parse --show-toplevel) || exit 2
words=${SAVY_PRIVATE_WORDS:-$root/../work/private-words.txt}
n=$(grep -cvE '^\s*(#|$)' "$words" 2>/dev/null || true)
[ "${n:-0}" -ge 10 ] || { echo "check-public: the list of private words is missing or too short: $words"; exit 1; }
list=$(mktemp); trap 'rm -f "$list"' EXIT; grep -vE '^\s*(#|$)' "$words" > "$list"
zero='^0+$'; red=0
say() { echo "check-public: $1"; sed 's/^/    /' <<<"$2" | cut -c1-200 | head -8; red=1; }

look() { # look <revisions…>: the messages, the authors, the names of files and every line a commit adds, merges too
  local g=(git -c core.quotepath=false -c log.showSignature=false) new said got
  said=$("${g[@]}" log --format='%an <%ae>%n%cn <%ce>%n%B' "$@") && new=$("${g[@]}" log -m --format= --no-color --no-ext-diff --no-renames -p "$@") || { say "git cannot read this" "$*"; return; }
  new=$said$'\n'$(grep -a '^+' <<<"$new")$'\n'$("${g[@]}" log -m --format= --no-renames --name-only "$@")
  check "$new"
  got=$(git log --format='%ae%n%ce' "$@" | sort -u | grep -vE '@users\.noreply\.github\.com$'); [ -z "$got" ] || say "an author's real address" "$got"
  got=$(git log -m --format= --no-renames --numstat "$@" | awk -F'\t' '$1=="-"{print $3}' | sort -u | grep -vE '^(gradle/wrapper/gradle-wrapper\.jar|androidApp/debug\.p12|androidApp/src/main/res/.*\.(png|webp)|iosApp/App/Assets\.xcassets/.*\.png)$'); [ -z "$got" ] || say "a file nobody can read here" "$got"
}

check() { # check <text>
  local new=$1 got
  got=$(grep -aiEn -f "$list" <<<"$new"); [ -z "$got" ] || say "a private word" "$got"
  got=$(grep -aE -- '-----BEGI[N] [A-Z ]*PRIVATE KEY|gh[pousr]_[A-Za-z0-9]{30}|github_pa[t]_|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30}|xox[bp]-|sk-an[t]-' <<<"$new"); [ -z "$got" ] || say "a key" "$got"
  got=$(grep -aiE '^(Co-Authored-By|Claude-Session|.*Generated with \[?Claude)' <<<"$new"); [ -z "$got" ] || say "an attribution line" "$got"
  # Hosts of ours and of others: only the ones named here may stand in the code.
  got=$(grep -aoiE '\b([a-z0-9-]+\.)+(cz|im|sk|ai)\b' <<<"$new" | sort -u | grep -viE '^((www\.)?savy\.im|im\.savy|demo(-cs)?\.savy\.im)$'); [ -z "$got" ] || say "a host that is not on the list" "$got"
  got=$(grep -aoE '^\+.*\b(([0-9]{1,3}\.){3}[0-9]{1,3})\b' <<<"$new" | grep -vE '127\.0\.0\.1|0\.0\.0\.0|10\.0\.2\.2|192\.168\.1\.1'); [ -z "$got" ] || say "an address of a machine" "$got"
}

if [ $# -gt 0 ]; then look "$@"
elif [ -t 0 ]; then look HEAD
else
  while read -r ref sha there_ref there; do
    [[ $sha =~ $zero ]] && continue
    check "$ref $there_ref"; [ "$(git cat-file -t "$sha")" != tag ] || check "$(git cat-file tag "$sha" | sed '/^tagger /d')"
    if [[ $there =~ $zero ]] || ! git cat-file -e "$there" 2>/dev/null; then look "$sha" --not --remotes=origin; else look "$there..$sha" --not --remotes=origin; fi
  done
fi
[ $red = 0 ] && echo "check-public: nothing private"; exit $red
