#!/bin/bash
# Puts files on a branch of their own, one commit that replaces the last: the way out of GitHub's machines for whoever builds.
# usage: say.sh <branch> <folder> | say.sh <branch> <file name> < content     TOKEN: a token that may write
set -euo pipefail
branch=$1; [[ $branch == ci-* ]] || { echo "only branches ci-*"; exit 2; }
at=$(mktemp -d); trap 'rm -rf "$at"' EXIT
if [ -d "$2" ]; then cp -r "$2"/. "$at"/; else cat > "$at/$2"; fi
rm -rf "$at/.git"; export GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=core.hooksPath GIT_CONFIG_VALUE_0=/dev/null
cd "$at"; git init -q; git checkout -q -b "$branch"
git -c user.name="github-actions[bot]" -c user.email="github-actions[bot]@users.noreply.github.com" add -A
git -c user.name="github-actions[bot]" -c user.email="github-actions[bot]@users.noreply.github.com" commit -q -m "$branch of ${GITHUB_SHA:-nobody}"
git push -q -f "https://x-access-token:$TOKEN@github.com/$GITHUB_REPOSITORY.git" "$branch"
