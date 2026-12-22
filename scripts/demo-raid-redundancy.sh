#!/usr/bin/env bash
#
# Demonstrates RAID 1 on disposable loop-backed test files, as ADR-230
# allows, and removes everything it created.
#
#   prepare  creates three new 256 MiB files in
#            /var/tmp/cloudforge-raid-test, attaches them as loop
#            devices, verifies each device, then detaches the devices
#            and deletes the files.
#   mirror   additionally builds a RAID 1 array from two members,
#            mounts it at /mnt/cloudforge-raid-test, writes synthetic
#            data, fails one member, rebuilds onto the third file and
#            compares checksums, then unmounts, stops, detaches and
#            deletes.
#
# Before every step that addresses a device, the device must be
# backed by one of the three test files; otherwise the script stops.
# It never uses a physical disk, a block device of WSL or an existing
# array, and refuses to start if a test path already exists.
#
# Usage, as root: bash scripts/demo-raid-redundancy.sh prepare|mirror
# Requires mdadm for mirror. Exit codes: 0 all checks passed, 1 a
# check failed or the script stopped, 2 wrong usage or environment.

set -uo pipefail

TEST_DIR=/var/tmp/cloudforge-raid-test
MOUNT_DIR=/mnt/cloudforge-raid-test
ARRAY=/dev/md/cloudforge-raid-test
SIZE=256M
FILES=("$TEST_DIR/member-a.img" "$TEST_DIR/member-b.img" "$TEST_DIR/replacement.img")

MODE="${1:-}"
passed=0
failed=0
declare -A DEVICE=()
created_dir=no
mounted=no
array=no

if [[ "$MODE" != "prepare" && "$MODE" != "mirror" ]]; then
    echo "Usage: bash scripts/demo-raid-redundancy.sh prepare|mirror" >&2
    exit 2
fi
if [[ "$(uname -s)" != "Linux" || "$(id -u)" != "0" ]]; then
    echo "ERROR: run as root on Linux" >&2
    exit 2
fi
if [[ "$MODE" == "mirror" ]] && ! command -v mdadm > /dev/null; then
    echo "ERROR: mdadm is not installed" >&2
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

# Stops unless the array consists of exactly the given test devices,
# each backed by its file.
require_members() {
    local expected="$1" found
    found="$(mdadm --detail "$ARRAY" 2>/dev/null \
        | grep -oE '/dev/loop[0-9]+$' | sort | tr '\n' ' ')"
    [[ "$found" == "$expected" ]] \
        || stop_here "the array holds $found instead of $expected"
}

# Level, health and active members of the array. The health ignores
# whether a write is pending (clean or active): optimal, degraded or
# rebuilding.
array_status() {
    mdadm --detail "$ARRAY" | awk -F' : ' '
        /Raid Level/     { gsub(/ /, "", $2); level = $2 }
        /State :/        { gsub(/ /, "", $2); state = $2 }
        /Active Devices/ { gsub(/ /, "", $2); active = $2 }
        END {
            health = "optimal"
            if (state ~ /degraded/) health = "degraded"
            if (state ~ /recovering|resyncing/) health = "rebuilding"
            print level, health, active
        }'
}

cleanup() {
    local file
    if [[ "$mounted" == "yes" ]]; then
        umount "$MOUNT_DIR" && mounted=no
    fi
    if [[ "$array" == "yes" ]]; then
        mdadm --stop "$ARRAY" > /dev/null 2>&1 && array=no
    fi
    for file in "${FILES[@]}"; do
        local device="${DEVICE[$file]:-}"
        if [[ -n "$device" && "$(backing "$device")" == "$file" ]]; then
            losetup -d "$device"
        fi
        [[ -f "$file" ]] && rm -f "$file"
    done
    [[ -d "$MOUNT_DIR" && "$created_dir" == "yes" ]] && rmdir "$MOUNT_DIR"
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
# Counts active md arrays; 0 while the md driver is not loaded.
md_arrays() {
    if [[ -r /proc/mdstat ]]; then
        grep -c '^md' /proc/mdstat || true
    else
        echo 0
    fi
}
arrays_before="$(md_arrays)"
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

if [[ "$MODE" == "mirror" ]]; then

    A="${DEVICE[${FILES[0]}]}"
    B="${DEVICE[${FILES[1]}]}"
    R="${DEVICE[${FILES[2]}]}"

    # --------------------------------------------------------------
    # Array
    # --------------------------------------------------------------

    modprobe raid1 || stop_here "the raid1 module cannot be loaded"

    for pair in "$A ${FILES[0]}" "$B ${FILES[1]}"; do
        read -r device file <<< "$pair"
        require_backed "$device" "$file"
        mdadm --examine "$device" > /dev/null 2>&1 \
            && stop_here "$device already carries a RAID superblock"
    done

    mdadm --create "$ARRAY" --level=1 --raid-devices=2 \
        --metadata=1.2 --run --quiet "$A" "$B" > /dev/null 2>&1 \
        || stop_here "the array cannot be created"
    array=yes
    mdadm --wait "$ARRAY" > /dev/null 2>&1
    check "array built, level, health, active members" "$(array_status)" "raid1 optimal 2"

    require_backed "$A" "${FILES[0]}"
    require_backed "$B" "${FILES[1]}"
    require_members "$(printf '%s\n' "$A" "$B" | sort | tr '\n' ' ')"
    mkfs.ext4 -q "$ARRAY" || stop_here "the filesystem cannot be created"
    mkdir -m 700 "$MOUNT_DIR" || stop_here "cannot create $MOUNT_DIR"
    mount "$ARRAY" "$MOUNT_DIR" || stop_here "the array cannot be mounted"
    mounted=yes

    dd if=/dev/urandom of="$MOUNT_DIR/synthetic.bin" bs=1M count=64 \
        status=none conv=fsync || stop_here "cannot write test data"
    written="$(sha256sum < "$MOUNT_DIR/synthetic.bin" | cut -d' ' -f1)"
    check "synthetic data written" "$(stat -c %s "$MOUNT_DIR/synthetic.bin")" 67108864

    # --------------------------------------------------------------
    # Degraded operation
    # --------------------------------------------------------------

    require_backed "$B" "${FILES[1]}"
    mdadm --manage "$ARRAY" --fail "$B" > /dev/null 2>&1 \
        || stop_here "the member cannot be failed"
    mdadm --manage "$ARRAY" --remove "$B" > /dev/null 2>&1 \
        || stop_here "the failed member cannot be removed"
    check "member failed and removed, level, health, active members" "$(array_status)" "raid1 degraded 1"

    umount "$MOUNT_DIR" && mounted=no
    mount "$ARRAY" "$MOUNT_DIR" || stop_here "the degraded array cannot be mounted"
    mounted=yes
    check "data readable while degraded" \
        "$(sha256sum < "$MOUNT_DIR/synthetic.bin" | cut -d' ' -f1)" "$written"

    # --------------------------------------------------------------
    # Rebuild
    # --------------------------------------------------------------

    require_backed "$R" "${FILES[2]}"
    mdadm --examine "$R" > /dev/null 2>&1 \
        && stop_here "$R already carries a RAID superblock"
    mdadm --manage "$ARRAY" --add "$R" > /dev/null 2>&1 \
        || stop_here "the replacement cannot be added"
    mdadm --wait "$ARRAY" > /dev/null 2>&1
    check "array rebuilt, level, health, active members" "$(array_status)" "raid1 optimal 2"
    require_backed "$A" "${FILES[0]}"
    require_members "$(printf '%s\n' "$A" "$R" | sort | tr '\n' ' ')"
    check "replacement is a member" \
        "$(mdadm --detail "$ARRAY" | grep -c "active sync.*$R$")" 1

    umount "$MOUNT_DIR" && mounted=no
    mount "$ARRAY" "$MOUNT_DIR" || stop_here "the rebuilt array cannot be mounted"
    mounted=yes
    check "data unchanged after rebuild" \
        "$(sha256sum < "$MOUNT_DIR/synthetic.bin" | cut -d' ' -f1)" "$written"

    umount "$MOUNT_DIR" && mounted=no
    mdadm --stop "$ARRAY" > /dev/null 2>&1 && array=no
    check "array stopped" "$(md_arrays)" "$arrays_before"
fi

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
