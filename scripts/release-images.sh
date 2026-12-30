#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# CloudForge release images
#
# The steps of .github/workflows/cd.yml (ADR-239), kept in one
# script so that they can be run and tested outside GitHub Actions:
#
#   jars     download the jars and the built dashboard of the
#            successful CI run of the commit on main and check their
#            SHA-256
#   build    build the four images from those jars and the dashboard,
#            labelled with the Maven version and the commit
#   publish  push the images tagged sha-<commit> and record their
#            digests in image-digests.txt; a candidate is never
#            replaced
#   tag      for the tag v<version>, add the tag <version> to the
#            digests of the candidates of the tagged commit, without
#            a rebuild
#   smoke    pull the images by digest and run
#            scripts/verify-release.sh against them
#
# Settings, from the environment:
#   IMAGE_PREFIX    repository prefix, default
#                   ghcr.io/goutham-n-17/cloudforge
#   COMMIT          default GITHUB_SHA, else git rev-parse HEAD
#   CI_RUN          the CI run whose jars are used; found when empty
#   REGISTRY_TOKEN  logs in to the registry when set; GITHUB_ACTOR
#                   names the user
#   IMAGE_VERSION, IMAGE_DIGESTS
#                   for smoke: the version label and the digests, as
#                   written by publish or tag
#
# The script removes only the images it built or pulled.
# ============================================================

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

IMAGE_PREFIX="${IMAGE_PREFIX:-ghcr.io/goutham-n-17/cloudforge}"
COMMIT="${COMMIT:-${GITHUB_SHA:-$(git rev-parse HEAD)}}"
REPOSITORY="${GITHUB_REPOSITORY:-Goutham-N-17/CloudForge}"
SERVICES=(control-plane gateway message-broker dashboard)
DIGESTS_FILE="$ROOT_DIR/image-digests.txt"

[[ "$COMMIT" =~ ^[0-9a-f]{40}$ ]] || { echo "ERROR: COMMIT must be a full commit SHA."; exit 1; }

project_version() {
    python3 - "$ROOT_DIR/pom.xml" << 'EOF'
import sys
import xml.etree.ElementTree as ElementTree
root = ElementTree.parse(sys.argv[1]).getroot()
print(root.find('{http://maven.apache.org/POM/4.0.0}version').text.strip())
EOF
}

output() {
    if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
        printf '%s=%s\n' "$1" "$2" >> "$GITHUB_OUTPUT"
    fi
}

summary() {
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
        printf '%s\n' "$@" >> "$GITHUB_STEP_SUMMARY"
    fi
}

registry_login() {
    if [[ -n "${REGISTRY_TOKEN:-}" ]]; then
        printf '%s' "$REGISTRY_TOKEN" \
            | docker login "${IMAGE_PREFIX%%/*}" --username "${GITHUB_ACTOR:?GITHUB_ACTOR is required}" \
                --password-stdin > /dev/null
        trap 'docker logout "${IMAGE_PREFIX%%/*}" > /dev/null 2>&1 || true' EXIT
    fi
}

candidate() {
    printf '%s-%s:sha-%s' "$IMAGE_PREFIX" "$1" "$COMMIT"
}

# The digest of a manifest in the registry, without pulling it.
remote_digest() {
    docker buildx imagetools inspect "$1" --format '{{json .Manifest}}' \
        | python3 -c 'import json, sys; print(json.load(sys.stdin)["digest"])'
}

find_ci_run() {
    if [[ -z "${CI_RUN:-}" ]]; then
        CI_RUN="$(gh run list --repo "$REPOSITORY" --workflow ci.yml --branch main --event push \
            --commit "$COMMIT" --status success --limit 1 --json databaseId --jq '.[0].databaseId // empty')"
    fi
    [[ -n "$CI_RUN" ]] || {
        echo "ERROR: no successful CI run of $COMMIT on main; run CloudForge CI on main first."
        exit 1
    }
    local run
    run="$(gh run view "$CI_RUN" --repo "$REPOSITORY" --json headSha,headBranch,conclusion \
        --jq '[.headSha, .headBranch, .conclusion] | join(" ")')"
    [[ "$run" == "$COMMIT main success" ]] || {
        echo "ERROR: CI run $CI_RUN is not a successful run of $COMMIT on main: $run"
        exit 1
    }
}

download_jars() {
    find_ci_run
    rm -f jar-checksums.txt
    gh run download "$CI_RUN" --repo "$REPOSITORY" --name cloudforge-jars --dir "$ROOT_DIR"
    sha256sum --check --strict jar-checksums.txt
    local version
    version="$(project_version)"
    for module in control-plane gateway message-broker node-agent; do
        [[ -f "$module/target/$module-$version.jar" ]] || {
            echo "ERROR: $module/target/$module-$version.jar is not in the jars of CI run $CI_RUN."
            exit 1
        }
    done
    # The dashboard exactly as CI built it: no file more, none less.
    rm -rf frontend/dist frontend/dashboard-checksums.txt
    gh run download "$CI_RUN" --repo "$REPOSITORY" --name cloudforge-dashboard --dir "$ROOT_DIR/frontend"
    (
        cd frontend
        sha256sum --check --strict --quiet dashboard-checksums.txt
        [[ "$(find dist -type f | sort)" == "$(awk '{print $2}' dashboard-checksums.txt | sort)" ]] || {
            echo "ERROR: the dashboard of CI run $CI_RUN does not match its checksums."
            exit 1
        }
    )
}

# The build context of an image: the module, or frontend for the dashboard.
context_of() {
    if [[ "$1" == dashboard ]]; then
        echo frontend
    else
        echo "$1"
    fi
}

command_jars() {
    download_jars
    output run "$CI_RUN"
    output version "$(project_version)"
    summary "Jars and dashboard of CI run $CI_RUN, commit $COMMIT, version $(project_version):" '```' \
        "$(cat jar-checksums.txt)" "$(cat frontend/dashboard-checksums.txt)" '```'
}

command_build() {
    local version module
    version="$(project_version)"
    for module in "${SERVICES[@]}"; do
        if [[ "$module" == dashboard ]]; then
            [[ -f frontend/dist/index.html ]] || {
                echo "ERROR: dashboard build missing."
                exit 1
            }
        else
            compgen -G "$module/target/$module-*.jar" > /dev/null || {
                echo "ERROR: $module jar missing."
                exit 1
            }
        fi
        docker build --quiet \
            --build-arg VERSION="$version" \
            --build-arg REVISION="$COMMIT" \
            --tag "$(candidate "$module")" \
            "$(context_of "$module")" > /dev/null
        echo "built $(candidate "$module")"
    done
}

command_publish() {
    registry_login
    local module reference digest pairs=()
    : > "$DIGESTS_FILE"
    for module in "${SERVICES[@]}"; do
        if remote_digest "$(candidate "$module")" > /dev/null 2>&1; then
            echo "ERROR: $(candidate "$module") is already published; candidates are never replaced."
            exit 1
        fi
    done
    for module in "${SERVICES[@]}"; do
        docker push --quiet "$(candidate "$module")" > /dev/null
        digest="$(remote_digest "$(candidate "$module")")"
        reference="$IMAGE_PREFIX-$module@$digest"
        printf '%s %s\n' "$module" "$reference" >> "$DIGESTS_FILE"
        pairs+=("$module=$reference")
    done
    cat "$DIGESTS_FILE"
    output digests "${pairs[*]}"
    summary "Candidate images of $COMMIT:" '```' "$(cat "$DIGESTS_FILE")" '```'
}

command_tag() {
    local version tag module source digest existing reference pairs=()
    version="$(project_version)"
    tag="${GITHUB_REF_NAME:-v$version}"
    [[ "$tag" == "v$version" ]] || { echo "ERROR: tag $tag does not name the Maven version $version."; exit 1; }
    [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "ERROR: $version is not a release version."; exit 1; }
    git merge-base --is-ancestor "$COMMIT" origin/main || {
        echo "ERROR: $COMMIT is not on main."
        exit 1
    }
    find_ci_run
    registry_login
    : > "$DIGESTS_FILE"
    for module in "${SERVICES[@]}"; do
        source="$(candidate "$module")"
        digest="$(remote_digest "$source")" || {
            echo "ERROR: no candidate $source; run the delivery workflow on main first."
            exit 1
        }
        # A published version tag is never moved to other images.
        if existing="$(remote_digest "$IMAGE_PREFIX-$module:$version" 2> /dev/null)"; then
            [[ "$existing" == "$digest" ]] || {
                echo "ERROR: $IMAGE_PREFIX-$module:$version already names $existing."
                exit 1
            }
        else
            # An exact copy of the manifest: by default imagetools would
            # wrap it in a new index with another digest.
            docker buildx imagetools create --prefer-index=false \
                --tag "$IMAGE_PREFIX-$module:$version" "$IMAGE_PREFIX-$module@$digest" > /dev/null
        fi
        [[ "$(remote_digest "$IMAGE_PREFIX-$module:$version")" == "$digest" ]] || {
            echo "ERROR: $IMAGE_PREFIX-$module:$version does not name the candidate digest $digest."
            exit 1
        }
        reference="$IMAGE_PREFIX-$module@$digest"
        printf '%s %s\n' "$module" "$reference" >> "$DIGESTS_FILE"
        pairs+=("$module=$reference")
    done
    cat "$DIGESTS_FILE"
    output run "$CI_RUN"
    output version "$version"
    output digests "${pairs[*]}"
    summary "Images of $tag, the candidates of $COMMIT:" '```' "$(cat "$DIGESTS_FILE")" '```'
}

command_smoke() {
    : "${IMAGE_VERSION:?IMAGE_VERSION is required}" "${IMAGE_DIGESTS:?IMAGE_DIGESTS is required}"
    if [[ -n "${CI_RUN:-}" ]]; then
        download_jars
    fi
    registry_login
    local pair work
    work="$(mktemp -d -t cloudforge-release-images-XXXXXX)"
    for pair in $IMAGE_DIGESTS; do
        printf '%s %s\n' "${pair%%=*}" "${pair#*=}" >> "$work/images.txt"
    done
    [[ "$(wc -l < "$work/images.txt")" == "${#SERVICES[@]}" ]] || {
        echo "ERROR: IMAGE_DIGESTS must name ${#SERVICES[@]} images."
        exit 1
    }
    local code=0
    VERIFY_RELEASE_IMAGES="$work/images.txt" \
        VERIFY_RELEASE_REVISION="$COMMIT" \
        VERIFY_RELEASE_IMAGE_VERSION="$IMAGE_VERSION" \
        bash "$ROOT_DIR/scripts/verify-release.sh" || code=$?
    rm -rf "$work"
    return "$code"
}

case "${1:-}" in
    jars) command_jars ;;
    build) command_build ;;
    publish) command_publish ;;
    tag) command_tag ;;
    smoke) command_smoke ;;
    *)
        echo "Usage: scripts/release-images.sh jars|build|publish|tag|smoke"
        exit 2
        ;;
esac
