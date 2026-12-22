#!/usr/bin/env bash
#
# Prepares the disposable loop-backed test files of the RAID
# demonstration, as ADR-230 allows, and removes everything it created.
#
#   prepare  creates three new 256 MiB files in
#            /var/tmp/cloudforge-raid-test, attaches them as loop
#            devices, verifies each device, then detaches the devices
#            and deletes the files.
#
# Before every step that addresses a device, the device must be
# backed by one of the three test files; otherwise the script stops.
# It never uses a physical disk, a block device of WSL or an existing
# array, and refuses to start if a test path already exists.
#
# Usage, as root: bash scripts/demo-raid-redundancy.sh prepare
# Exit codes: 0 all checks passed, 1 a check failed or the script
# stopped, 2 wrong usage or environment.

set -uo pipefail

TEST_DIR=/var/tmp/cloudforge-raid-test
MOUNT_DIR=/mnt/cloudforge-raid-test
SIZE=256M
FILES=("$TEST_DIR/member-a.img" "$TEST_DIR/member-b.img" "$TEST_DIR/replacement.img")

MODE="${1:-}"
passed=0
failed=0
declare -A DEVICE=()
created_dir=no

if [[ "$MODE" != "prepare" ]]; then
    echo "Usage: bash scripts/demo-raid-redundancy.sh prepare" >&2
    exit 2
fi
if [[ "$(uname -s)" != "Linux" || "$(id -u)" != "0" ]]; then
    echo "ERROR: run as root on Linux" >&2
    exit 2
fi

check() {
    if [[ "$2" == "$3" ]]; then
        passed=$((passed + 1))
        echo "PASS $1: $2"
    else
        failed=$((failed + 1))
        echo "FAIL $1: got $2, expected $3"
    fi
}

stop_here() {
    echo "STOP: $1"
    exit 1
}

# The backing file of a loop device, or nothing.
backing() {
    losetup -n -O BACK-FILE "$1" 2>/dev/null | sed 's/[[:space:]]*$//'
}

# Stops unless the device is a loop device backed by the given file.
require_backed() {
    local device="$1" file="$2"
    [[ "$device" == /dev/loop* ]] || stop_here "$device is no loop device"
    [[ "$(backing "$device")" == "$file" ]] \
        || stop_here "$device is not backed by $file"
}

cleanup() {
    local file
    for file in "${FILES[@]}"; do
        local device="${DEVICE[$file]:-}"
        if [[ -n "$device" && "$(backing "$device")" == "$file" ]]; then
            losetup -d "$device"
        fi
        [[ -f "$file" ]] && rm -f "$file"
    done
    [[ -d "$TEST_DIR" && "$created_dir" == "yes" ]] && rmdir "$TEST_DIR"
}
trap cleanup EXIT

# ------------------------------------------------------------------
# Preconditions
# ------------------------------------------------------------------

for path in "$TEST_DIR" "$MOUNT_DIR"; do
    [[ -e "$path" ]] && stop_here "$path already exists"
done
if losetup -l -n -O BACK-FILE | grep -q "^$TEST_DIR/"; then
    stop_here "a loop device is already backed by $TEST_DIR"
fi
loops_before="$(losetup -l -n | wc -l)"

# ------------------------------------------------------------------
# Disposable members
# ------------------------------------------------------------------

mkdir -m 700 "$TEST_DIR" || stop_here "cannot create $TEST_DIR"
created_dir=yes

for file in "${FILES[@]}"; do
    fallocate -l "$SIZE" "$file" || stop_here "cannot create $file"
    device="$(losetup --find --show "$file")" \
        || stop_here "cannot attach $file"
    DEVICE[$file]="$device"
    require_backed "$device" "$file"
    mounted="$(lsblk -n -o MOUNTPOINT "$device" | tr -d ' \n')"
    check "$(basename "$file") attached, backing file, bytes, mount point" \
        "$(backing "$device") $(blockdev --getsize64 "$device") ${mounted:-none}" \
        "$file 268435456 none"
done

# ------------------------------------------------------------------
# Cleanup in reverse order, then proof that nothing is left
# ------------------------------------------------------------------

cleanup
trap - EXIT
check "loop devices detached" "$(losetup -l -n | wc -l)" "$loops_before"
check "test files deleted" "$(ls -A /var/tmp | grep -c '^cloudforge-raid-test$')" 0
check "mount point removed" "$( [[ -e "$MOUNT_DIR" ]] && echo present || echo absent)" absent

echo "RAID $MODE checks: $passed passed, $failed failed"
[[ "$failed" -eq 0 ]]
