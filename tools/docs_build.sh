#!/bin/sh
# Builds the developer site: the Retype manual (manual/ -> docs/, ignored by git) with the version and the commit in the
# label and the footer, then the Javadoc (mvn javadoc:javadoc) copied to docs/javadoc. The Docs workflow
# (.github/workflows/docs.yml) runs this and publishes docs/ to GitHub Pages. Run from anywhere.
#
#   tools/docs_build.sh               manual and Javadoc
#   tools/docs_build.sh --no-javadoc  the manual only
#   other arguments go to `retype build` (for example --key KEY)
set -e
cd "$(dirname "$0")/.."

javadoc=1
if [ "$1" = "--no-javadoc" ]; then
    javadoc=0
    shift
fi

version=$(sed -n '/<artifactId>llm-vaadin-commons<\/artifactId>/,/<\/version>/s/.*<version>\(.*\)<\/version>.*/\1/p' pom.xml | head -1)
[ -n "$version" ] || version=$(mvn -q -N help:evaluate -Dexpression=project.version -DforceStdout)
commit=$(git rev-parse --short HEAD)
override="{\"branding\":{\"label\":\"Docs $version\"},\"footer\":{\"copyright\":\"&copy; Copyright 2026. MIT License. Version $version ($commit).\"}}"

# Retype writes the pages in parallel and now and then trips over its own output tracker (a Dictionary that is not
# thread-safe: "Failed to deploy" with InvalidOperationException for random pages, seen on the Linux runners); on one
# processor that does not happen, and a failed build is tried again (it empties its output first)
retype_build() {
    for attempt in 1 2 3; do
        DOTNET_PROCESSOR_COUNT=1 retype build "$@" && return 0
        echo "retype build failed (attempt $attempt of 3)" >&2
    done
    return 1
}

# empties docs/ first
retype_build --override "$override" "$@"

if [ "$javadoc" = 1 ]; then
    # compiles nothing (only the sources are read), so target/classes of an IDE is left alone
    # the wire format of the login of clients must be in the local repository for the platform's sources to resolve
    mvn -B -q -ntp install -DskipTests -f protocol/pom.xml
    mvn -B -q -ntp javadoc:javadoc
    apidocs=target/reports/apidocs
    # not docs/api: that is the page of the HTTP API (manual/api.md)
    rm -rf docs/javadoc
    cp -R "$apidocs" docs/javadoc
fi
echo "Site in docs/ (Javadoc in docs/javadoc)"
