#!/bin/bash

set -e
# set -o verbose
set -o xtrace
export SHELLOPTS
echo "SHELLOPTS=${SHELLOPTS}"

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" &> /dev/null && pwd)"
# This script tests that the CF builds using the installed JDK, so don't add the following:
# export ORG_GRADLE_PROJECT_useJdk21Compiler=true
# That means that this script cannot be run under Java 17.

source "$SCRIPT_DIR"/clone-related.sh

PLUME_SCRIPTS="$SCRIPT_DIR/.plume-scripts"

## Code style and formatting
JAVA_VER=$(java -version 2>&1 | head -1 | cut -d'"' -f2 | sed '/^1\./s///' | cut -d'.' -f1 | sed 's/-ea//')
if [ "${JAVA_VER}" != "8" ] && [ "${JAVA_VER}" != "11" ]; then
  # # Under CI (especially CircleCI) spotlessGroovy sometimes hangs and
  # # sometimes fails with:  "java.io.IOException: Failed to provision P2
  # # dependencies".
  # echo "Starting: ./gradlew spotlessGroovy"
  # ./gradlew spotlessGroovy > /dev/null 2>&1 || (echo "spotlessGroovy failed" && sleep 60 && true)
  # echo "Finished: ./gradlew spotlessGroovy"
  # ./gradlew spotlessCheck --warning-mode=all -x spotlessGroovy -x spotlessGroovyGradle
  gradle_retry spotlessCheck --warning-mode=all
fi
# `git grep` skips ignored files, such as docs/manual/manual.html, which contains example code.
# `--no-pager`, `-G`, and `--no-recurse-submodules` override user configuration that would
# make the command wait for a keypress, misinterpret the pattern, or fail.
if git --no-pager grep -G --no-recurse-submodules -n --untracked '^\(import static \|import .*\*;$\)' -- \
  ':(exclude,glob)**/examples/**' ':(exclude,glob)**/jtreg/**' ':(exclude,glob)**/tests/**' \
  ':(exclude)*.astub' ':(exclude)*.tex'; then
  echo "Don't use static import or wildcard import"
  exit 1
fi

# The rest of the code style is handled by prek, which is run as a
# pre-commit hook and in GitHub Actions.

declare -a failures=()

## Javadoc documentation
gradle_retry javadoc --warning-mode=all || failures+=("gradlew javadoc")
gradle_retry javadocPrivate --warning-mode=all || failures+=("gradlew javadocPrivate")
gradle_retry buildSrc:javadoc --warning-mode=all || failures+=("gradlew buildSrc:javadoc")
# For refactorings that touch a lot of code that you don't understand, create
# top-level file SKIP-REQUIRE-JAVADOC.  Delete it after the pull request is merged.
if [ -f SKIP-REQUIRE-JAVADOC ]; then
  echo "Skipping requireJavadoc because file SKIP-REQUIRE-JAVADOC exists."
else
  # `--continue` ensures determinism: don't stop after the first parallel task failure.
  (./gradlew requireJavadoc --continue --warning-mode=all > /tmp/warnings-requireJavadoc.txt 2>&1) || true
  "$PLUME_SCRIPTS"/ci-lint-diff /tmp/warnings-requireJavadoc.txt || failures+=("ci-lint-diff /tmp/warnings-requireJavadoc.txt")
  ./gradlew javadocDoclintAll -PjavadocDoclintAllFailOnError=false --continue --warning-mode=all > /tmp/warnings-javadocDoclintAll.txt 2>&1 \
    || failures+=("gradlew javadocDoclintAll")
  "$PLUME_SCRIPTS"/ci-lint-diff /tmp/warnings-javadocDoclintAll.txt || failures+=("ci-lint-diff /tmp/warnings-javadocDoclintAll.txt")
  # ci-lint-diff checks only changed lines, but a broken classpath yields errors in every file.
  # Report those errors wherever they are.  Leave other errors, which come from doclint and
  # differ among JDK versions, to ci-lint-diff.
  if grep -m 20 -e ": error: package .* does not exist$" -e ": error: cannot find symbol$" /tmp/warnings-javadocDoclintAll.txt; then
    failures+=("javadocDoclintAll classpath errors")
  fi
fi
if [ ${#failures[@]} -gt 0 ]; then
  echo "Failures:"
  printf '%s\n' "${failures[@]}"
  exit 1
fi

## User documentation
gradle_retry manual
git diff --exit-code docs/manual/contributors.tex \
  || (set +x && set +v \
    && echo "docs/manual/contributors.tex is not up to date." \
    && echo "If the above suggestion is appropriate, run: make -C docs/manual contributors.tex" \
    && echo "If the suggestion contains a username rather than a human name, then do all the following:" \
    && echo "* Update your git configuration by running:  git config --global user.name \"YOURFULLNAME\"" \
    && echo "* Add your name to your GitHub account profile at https://github.com/settings/profile" \
    && echo "* Make a pull request to add your GitHub ID to" \
    && echo "  https://github.com/plume-lib/git-scripts/blob/master/git-authors.sed" \
    && echo "* After that pull request is merged, run: make -C docs/manual contributors.tex" \
    && false)

## Listing tasks should succeed; this helps ensure importing Checker Framework into IDEs like IntelliJ works.
gradle_retry tasks --all --warning-mode=all
