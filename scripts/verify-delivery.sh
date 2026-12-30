#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge delivery verification
#
# Runs scripts/release-images.sh, the steps of the delivery workflow,
# against a registry of its own on 127.0.0.1 instead of the GitHub
# Container Registry: the images are built from the packaged jars and
# the built dashboard,
# published by digest, refused when published again, removed and
# pulled back by digest for scripts/verify-release.sh, and tagged
# with a version that must name the same digests and never move; the
# downloaded jars and dashboard must match their checksums. GitHub and
# git answers of the tag and download steps are simulated; the
# registry operations are real.
#
# Prerequisites:
# - ./mvnw -B clean package -DskipTests (or verify) has been run.
# - The dashboard has been built: cd frontend && npm ci && npm run build.
# - Docker Engine with Compose v2 and buildx on Linux.
#
# The verification removes only its own registry, images and work
# folder.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

REGISTRY_IMAGE="registry:3@sha256:b16f50434f3fc0f545c4b340b166b0d80f229c027859729bff1407396d006586"
REGISTRY_PORT="${VERIFY_DELIVERY_REGISTRY_PORT:-15000}"
REGISTRY_NAME="cloudforge-delivery-verify-registry"
PREFIX="localhost:$REGISTRY_PORT/cloudforge"
SERVICES=(control-plane gateway message-broker dashboard)
SCRIPT="$ROOT_DIR/scripts/release-images.sh"

echo "============================================================"
echo "CLOUDFORGE DELIVERY VERIFICATION"
echo "============================================================"

for tool in docker curl git openssl python3 sha256sum ss; do
    command -v "$tool" > /dev/null || { echo "ERROR: $tool is required."; exit 1; }
done
docker buildx version > /dev/null || { echo "ERROR: docker buildx is required."; exit 1; }

for module in control-plane gateway message-broker node-agent; do
    compgen -G "$ROOT_DIR/$module/target/$module-*.jar" > /dev/null || {
        echo "ERROR: $module jar missing; run ./mvnw -B clean package -DskipTests first."
        exit 1
    }
done
[[ -f "$ROOT_DIR/frontend/dist/index.html" ]] || {
    echo "ERROR: dashboard build missing; run npm ci and npm run build in frontend first."
    exit 1
}

[[ -z "$(ss -ltnH "sport = :$REGISTRY_PORT")" ]] || {
    echo "ERROR: port $REGISTRY_PORT is in use; set VERIFY_DELIVERY_REGISTRY_PORT."
    exit 1
}

VERSION="$(python3 - "$ROOT_DIR/pom.xml" << 'EOF'
import sys
import xml.etree.ElementTree as ElementTree
root = ElementTree.parse(sys.argv[1]).getroot()
print(root.find('{http://maven.apache.org/POM/4.0.0}version').text.strip())
EOF
)"
COMMIT="$(git rev-parse HEAD 2> /dev/null || openssl rand -hex 20)"
WORK_DIR="$(mktemp -d -t cloudforge-verify-delivery-XXXXXX)"
CONTAINERS_BEFORE="$(docker ps --all --quiet --no-trunc | sort)"
VOLUMES_BEFORE="$(docker volume ls --quiet | sort)"

PASSED=0
FAILED=0

check() {
    local description="$1" actual="$2" expected="$3"
    if [[ "$actual" == "$expected" ]]; then
        PASSED=$((PASSED + 1))
        echo "PASS $description: $actual"
    else
        FAILED=$((FAILED + 1))
        echo "FAIL $description: got $actual, expected $expected"
    fi
}

finish() {
    local module
    for module in "${SERVICES[@]}"; do
        docker image rm "$PREFIX-$module:sha-$COMMIT" > /dev/null 2>&1 || true
    done
    docker rm --force --volumes "$REGISTRY_NAME" > /dev/null 2>&1 || true
    rm -rf "$WORK_DIR" "$ROOT_DIR/image-digests.txt"
}

trap finish EXIT

# The steps run as in the workflow, with this registry and commit.
images() {
    IMAGE_PREFIX="$PREFIX" COMMIT="$COMMIT" GITHUB_OUTPUT="$WORK_DIR/output" \
        GITHUB_STEP_SUMMARY="$WORK_DIR/summary" "$@"
}

remote_digest() {
    docker buildx imagetools inspect "$1" --format '{{json .Manifest}}' 2> /dev/null \
        | python3 -c 'import json, sys; print(json.load(sys.stdin)["digest"])'
}

# ============================================================
# 1. Registry
# ============================================================

docker run --detach --name "$REGISTRY_NAME" --publish "127.0.0.1:$REGISTRY_PORT:5000" \
    "$REGISTRY_IMAGE" > /dev/null
for _ in $(seq 1 30); do
    curl --silent --fail --max-time 2 "http://127.0.0.1:$REGISTRY_PORT/v2/" > /dev/null && break
    sleep 1
done
check "registry answers" \
    "$(curl --silent --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:$REGISTRY_PORT/v2/")" 200

# ============================================================
# 2. Build and publish
# ============================================================

images bash "$SCRIPT" build > "$WORK_DIR/build.out" 2>&1 || { cat "$WORK_DIR/build.out"; exit 1; }
for module in "${SERVICES[@]}"; do
    image="$PREFIX-$module:sha-$COMMIT"
    check "$module image revision" \
        "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")" \
        "$COMMIT"
    check "$module image version" \
        "$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$image")" \
        "$VERSION"
done

images bash "$SCRIPT" publish > "$WORK_DIR/publish.out" 2>&1 || { cat "$WORK_DIR/publish.out"; exit 1; }
check "digests recorded" "$(grep -c -E '^[a-z-]+ localhost:[0-9]+/cloudforge-[a-z-]+@sha256:[0-9a-f]{64}$' \
    image-digests.txt || true)" "${#SERVICES[@]}"
DIGESTS="$(grep '^digests=' "$WORK_DIR/output" | cut -d= -f2-)"
check "digests in the step output" "$(wc -w <<< "$DIGESTS" | tr -d ' ')" "${#SERVICES[@]}"
for module in "${SERVICES[@]}"; do
    recorded="$(awk -v module="$module" '$1 == module {print $2}' image-digests.txt)"
    check "$module digest is the registry's" \
        "$PREFIX-$module@$(remote_digest "$PREFIX-$module:sha-$COMMIT")" "$recorded"
    check "$module digest is the local image's" \
        "$(docker image inspect --format '{{range .RepoDigests}}{{println .}}{{end}}' "$PREFIX-$module:sha-$COMMIT" \
            | grep -c -x -F -e "$recorded" || true)" 1
done
cp image-digests.txt "$WORK_DIR/candidates.txt"

set +e
images bash "$SCRIPT" publish > "$WORK_DIR/again.out" 2>&1
AGAIN=$?
set -e
check "publishing a candidate again refused" "$AGAIN" 1
check "refusal names the candidate" "$(grep -c 'never replaced' "$WORK_DIR/again.out" || true)" 1
check "candidates unchanged after the refusal" \
    "$(for module in "${SERVICES[@]}"; do echo "$module $PREFIX-$module@$(remote_digest "$PREFIX-$module:sha-$COMMIT")"; done \
        | diff - "$WORK_DIR/candidates.txt" > /dev/null && echo yes || echo no)" yes

# ============================================================
# 3. Smoke test by digest
# ============================================================

for module in "${SERVICES[@]}"; do
    docker image rm "$PREFIX-$module:sha-$COMMIT" > /dev/null
done
check "local candidate images removed" \
    "$(docker image ls --quiet "$PREFIX-*" | wc -l)" 0

set +e
images env IMAGE_VERSION="$VERSION" IMAGE_DIGESTS="$DIGESTS" bash "$SCRIPT" smoke > "$WORK_DIR/smoke.out" 2>&1
SMOKE=$?
set -e
grep -E '^(PASS|FAIL) [a-z-]+ image (pulled by digest|revision label|version label)|release stack checks' \
    "$WORK_DIR/smoke.out" || true
check "release verification of the pulled images, exit code" "$SMOKE" 0
check "images pulled by digest" "$(grep -c '^PASS [a-z-]* image pulled by digest: 1$' "$WORK_DIR/smoke.out" || true)" \
    "${#SERVICES[@]}"
check "pulled images left" "$(docker image ls --quiet "$PREFIX-*" | wc -l)" 0
(( SMOKE == 0 )) || tail -40 "$WORK_DIR/smoke.out"

# ============================================================
# 4. Version tag
# ============================================================

# A copy of the script with a release version in its POM; gh and git
# answer as GitHub would for a successful CI run of a commit on main.
TAG_ROOT="$WORK_DIR/tag"
mkdir -p "$TAG_ROOT/scripts"
cp "$SCRIPT" "$TAG_ROOT/scripts/"

# The version of the project itself, not that of its parent.
set_version() {
    python3 - "$ROOT_DIR/pom.xml" "$TAG_ROOT/pom.xml" "$1" << 'EOF'
import re
import sys
source = open(sys.argv[1], encoding='utf-8').read()
parent_end = source.index('</parent>')
head, tail = source[:parent_end], source[parent_end:]
tail = re.sub(r'<version>[^<]*</version>', '<version>' + sys.argv[3] + '</version>', tail, count=1)
open(sys.argv[2], 'w', encoding='utf-8').write(head + tail)
EOF
}

set_version 9.8.7

gh() {
    case "$1 $2" in
        "run view") echo "${SIMULATED_RUN:-$COMMIT main success}" ;;
        "run download")
            local name="" dir=""
            shift 2
            while (( $# > 0 )); do
                case "$1" in
                    --name) name="$2"; shift 2 ;;
                    --dir) dir="$2"; shift 2 ;;
                    *) shift ;;
                esac
            done
            mkdir -p "$dir" && cp -R "$SIMULATED_ARTIFACTS/$name/." "$dir/"
            ;;
        *) echo "unexpected gh $*" >&2; return 1 ;;
    esac
}
git() {
    case "$1" in
        merge-base) return "${SIMULATED_ANCESTOR:-0}" ;;
        *) command git "$@" ;;
    esac
}
export -f gh git
export COMMIT

tag() {
    IMAGE_PREFIX="$PREFIX" CI_RUN=1 GITHUB_OUTPUT="$WORK_DIR/tag-output" GITHUB_STEP_SUMMARY="$WORK_DIR/summary" \
        "$@" bash "$TAG_ROOT/scripts/release-images.sh" tag
}

expect_refused() {
    local description="$1" message="$2"
    shift 2
    set +e
    tag "$@" > "$WORK_DIR/refused.out" 2>&1
    local code=$?
    set -e
    check "$description refused" "$code" 1
    check "$description refusal message" "$(grep -c -F -e "$message" "$WORK_DIR/refused.out" || true)" 1
}

expect_refused "tag of another version" "does not name the Maven version" env GITHUB_REF_NAME=v9.8.8
expect_refused "commit not on main" "is not on main" env GITHUB_REF_NAME=v9.8.7 SIMULATED_ANCESTOR=1
expect_refused "commit without a successful CI run" "is not a successful run" \
    env GITHUB_REF_NAME=v9.8.7 SIMULATED_RUN="$COMMIT main failure"

tag env GITHUB_REF_NAME=v9.8.7 > "$WORK_DIR/tag.out" 2>&1 || { cat "$WORK_DIR/tag.out"; exit 1; }
for module in "${SERVICES[@]}"; do
    check "$module version tag names the candidate digest" \
        "$module $PREFIX-$module@$(remote_digest "$PREFIX-$module:9.8.7")" \
        "$(grep "^$module " "$WORK_DIR/candidates.txt")"
done
check "tag step digests" "$(diff "$TAG_ROOT/image-digests.txt" "$WORK_DIR/candidates.txt" > /dev/null && echo same || echo different)" same

set +e
tag env GITHUB_REF_NAME=v9.8.7 > "$WORK_DIR/tag2.out" 2>&1
AGAIN=$?
set -e
check "tagging again, exit code" "$AGAIN" 0
check "tagging again keeps the digests" \
    "$(diff "$TAG_ROOT/image-digests.txt" "$WORK_DIR/candidates.txt" > /dev/null && echo same || echo different)" same

# A version tag that already names other images is never moved.
set_version 9.8.6
docker buildx imagetools create --prefer-index=false --tag "$PREFIX-control-plane:9.8.6" \
    "$(awk '$1 == "gateway" {print $2}' "$WORK_DIR/candidates.txt")" > /dev/null
expect_refused "moving a version tag" "already names" env GITHUB_REF_NAME=v9.8.6
check "moved version tag left in place" \
    "$PREFIX-gateway@$(remote_digest "$PREFIX-control-plane:9.8.6")" \
    "$(awk '$1 == "gateway" {print $2}' "$WORK_DIR/candidates.txt")"

set_version 9.8.5-SNAPSHOT
expect_refused "snapshot version" "is not a release version" env GITHUB_REF_NAME=v9.8.5-SNAPSHOT

# ============================================================
# 5. Downloaded jars and dashboard
# ============================================================

# The two artifacts of a CI run, made as CI makes them, downloaded by
# the jars step into a copy of the project.
ARTIFACTS="$WORK_DIR/artifacts"
for module in control-plane gateway message-broker node-agent; do
    mkdir -p "$ARTIFACTS/cloudforge-jars/$module/target"
    cp "$ROOT_DIR/$module/target/$module-$VERSION.jar" "$ARTIFACTS/cloudforge-jars/$module/target/"
done
(cd "$ARTIFACTS/cloudforge-jars" && sha256sum ./*/target/*.jar | sed 's#  \./#  #' > jar-checksums.txt)
mkdir -p "$ARTIFACTS/cloudforge-dashboard"
cp -R "$ROOT_DIR/frontend/dist" "$ARTIFACTS/cloudforge-dashboard/"
(cd "$ARTIFACTS/cloudforge-dashboard" && find dist -type f | sort | xargs sha256sum > dashboard-checksums.txt)
export SIMULATED_ARTIFACTS="$ARTIFACTS"

JARS_ROOT="$WORK_DIR/jars"
mkdir -p "$JARS_ROOT/scripts"
cp "$SCRIPT" "$JARS_ROOT/scripts/"
cp "$ROOT_DIR/pom.xml" "$JARS_ROOT/"

jars() {
    IMAGE_PREFIX="$PREFIX" CI_RUN=1 GITHUB_OUTPUT="$WORK_DIR/jars-output" GITHUB_STEP_SUMMARY="$WORK_DIR/summary" \
        bash "$JARS_ROOT/scripts/release-images.sh" jars
}

dist_digest() {
    (cd "$1" && find dist -type f | sort | xargs sha256sum | sha256sum | cut -c1-64)
}

set +e
jars > "$WORK_DIR/jars.out" 2>&1
JARS=$?
set -e
check "jars step, exit code" "$JARS" 0
check "downloaded dashboard is the build" "$(dist_digest "$JARS_ROOT/frontend")" "$(dist_digest "$ROOT_DIR/frontend")"
check "downloaded jars checked" "$(grep -c ': OK$' "$WORK_DIR/jars.out" || true)" 4

expect_jars_refused() {
    local description="$1" message="$2"
    set +e
    jars > "$WORK_DIR/jars.out" 2>&1
    local code=$?
    set -e
    check "$description refused" "$code" 1
    check "$description refusal message" "$(grep -c -F -e "$message" "$WORK_DIR/jars.out" || true)" 1
}

printf 'changed' >> "$ARTIFACTS/cloudforge-dashboard/dist/index.html"
expect_jars_refused "dashboard file changed after the build" "dist/index.html: FAILED"
cp "$ROOT_DIR/frontend/dist/index.html" "$ARTIFACTS/cloudforge-dashboard/dist/index.html"
printf 'extra' > "$ARTIFACTS/cloudforge-dashboard/dist/extra.js"
expect_jars_refused "dashboard file added after the build" "does not match its checksums"

# ============================================================
# 6. Cleanup
# ============================================================

trap - EXIT
finish

check "registry removed" "$(docker ps --all --quiet --filter "name=^$REGISTRY_NAME$" | wc -l)" 0
check "other containers unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$CONTAINERS_BEFORE") <(docker ps --all --quiet --no-trunc | sort) | wc -l)" 0
check "other volumes unchanged" \
    "$(comm -3 <(sed '/^$/d' <<< "$VOLUMES_BEFORE") <(docker volume ls --quiet | sort) | wc -l)" 0

echo "delivery checks: $PASSED passed, $FAILED failed"

if (( FAILED > 0 )); then
    echo "DELIVERY VERIFICATION FAILED"
    exit 1
fi

echo "============================================================"
echo "DELIVERY VERIFICATION PASSED"
echo "============================================================"
