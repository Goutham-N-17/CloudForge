#!/usr/bin/env bash
#
# Reports whether a RAID 1 demonstration on loop-backed test files is
# feasible on this Linux machine. It only reads: it loads no module,
# installs nothing, attaches no loop device, creates no file or
# directory and needs no root rights.
#
# Usage: bash scripts/inspect-raid-feasibility.sh
#
# Exit codes: 0 with "Decision: feasible" or "Decision: deferred",
# 2 when it is not run on Linux.

set -uo pipefail

TEST_DIR=/var/tmp/cloudforge-raid-test
MOUNT_DIR=/mnt/cloudforge-raid-test
MEMBER_MIB=256
MEMBERS=3

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "ERROR: RAID feasibility can only be inspected on Linux" >&2
    exit 2
fi

missing=()
notes=()

report() {
    printf '%-36s %s\n' "$1:" "$2"
}

kernel="$(uname -r)"
report "Kernel" "$kernel"

if grep -qi microsoft /proc/version 2>/dev/null; then
    report "Environment" "WSL 2 virtual machine"
    notes+=("every member is a file on the same virtual disk of WSL")
else
    report "Environment" "Linux"
fi

# A module counts as available if it is loaded, built in or present
# as a file; modinfo only reads the module tree.
available() {
    local name="$1"
    if [[ -e "/sys/module/${name//-/_}" ]]; then
        echo "loaded"
    elif grep -qE "/${name}\.ko" \
            "/lib/modules/$kernel/modules.builtin" 2>/dev/null; then
        echo "built in"
    elif modinfo -n "$name" > /dev/null 2>&1; then
        echo "module, not loaded"
    else
        echo "absent"
    fi
}

md="$(available md-mod)"
raid1="$(available raid1)"
report "Multiple-device driver (md)" "$md"
report "RAID 1 personality" "$raid1"
[[ "$md" == "absent" ]] && missing+=("md driver")
[[ "$raid1" == "absent" ]] && missing+=("raid1 personality")

if [[ -e /dev/loop-control ]]; then
    report "Loop devices" "supported, $(ls /dev/loop[0-9]* 2>/dev/null | wc -l) device nodes"
else
    report "Loop devices" "absent"
    missing+=("loop devices")
fi

arrays=0
if [[ -r /proc/mdstat ]]; then
    arrays="$(grep -c '^md' /proc/mdstat)"
fi
report "Existing md arrays" "$arrays"
[[ "$arrays" -gt 0 ]] && notes+=("existing arrays are never touched")

attached="$(losetup -l -n 2>/dev/null | wc -l)"
report "Attached loop devices" "$attached"
if losetup -l -n -O BACK-FILE 2>/dev/null | grep -q "^$TEST_DIR/"; then
    missing+=("a loop device is already backed by $TEST_DIR")
fi

if command -v mdadm > /dev/null 2>&1; then
    report "mdadm" "$(mdadm --version 2>&1 | head -1)"
else
    report "mdadm" "not installed"
    notes+=("mdadm must be installed for the demonstration")
fi

if [[ "$(id -u)" == "0" ]]; then
    report "Root rights" "this shell is root"
elif sudo -n true 2> /dev/null; then
    report "Root rights" "sudo without a password"
else
    report "Root rights" "not in this shell"
    notes+=("creating the array needs root rights")
fi

for path in "$TEST_DIR" "$MOUNT_DIR"; do
    if [[ -e "$path" ]]; then
        report "Path $path" "exists"
        missing+=("$path already exists")
    else
        report "Path $path" "absent"
    fi
done

needed_kib=$(( (MEMBERS * MEMBER_MIB + 256) * 1024 ))
free_kib="$(df -Pk /var/tmp | awk 'NR == 2 {print $4}')"
# Only whether it suffices: the free space of the machine is not reported.
if [[ "$free_kib" -lt "$needed_kib" ]]; then
    report "Free space in /var/tmp" "insufficient, $(( needed_kib / 1024 )) MiB needed"
    missing+=("free space in /var/tmp")
else
    report "Free space in /var/tmp" "sufficient, $(( needed_kib / 1024 )) MiB needed"
fi

report "Filesystem of /var/tmp" "$(findmnt -n -o SOURCE,FSTYPE --target /var/tmp 2>/dev/null | head -1)"
notes+=("members on one filesystem are no independent failure domains")

echo
for note in "${notes[@]}"; do
    echo "Note: $note"
done

if [[ ${#missing[@]} -eq 0 ]]; then
    echo "Decision: feasible, after explicit approval of each step"
else
    for reason in "${missing[@]}"; do
        echo "Missing: $reason"
    done
    echo "Decision: deferred"
fi
