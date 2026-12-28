#!/bin/sh
# Refuses a native library the production image could not load: one that is not x86-64 (ELF64), or that needs a glibc
# symbol version newer than the image's. The build runs it on GS1's Syntax Engine once it is compiled (pom.xml,
# execution gs1-syntax-engine-native), so a library built on a newer host fails the build, not the deploy.
# Needs readelf (binutils), as the C compiler does.
#
#   scripts/build/check-native-library.sh <library> <newest glibc version allowed, such as 2.31>
set -eu

if [ "$#" -ne 2 ]; then
    echo "Usage: $0 <library> <newest glibc version allowed>" >&2
    exit 2
fi
library=$1
newest_allowed=$2

if ! command -v readelf >/dev/null 2>&1; then
    echo "$0: readelf (binutils) is needed to check $library" >&2
    exit 1
fi

header=$(readelf --file-header "$library")
class=$(printf '%s\n' "$header" | sed -n 's/^ *Class: *//p')
machine=$(printf '%s\n' "$header" | sed -n 's/^ *Machine: *//p')
if [ "$class" != "ELF64" ] || [ "$machine" != "Advanced Micro Devices X86-64" ]; then
    echo "$library is $class, $machine: the production image runs x86-64 (ELF64) only" >&2
    exit 1
fi

newest_needed=$(readelf --version-info --wide "$library" | grep -o 'GLIBC_[0-9][0-9.]*' | sed 's/^GLIBC_//' \
    | sort -u -V | tail -n 1)
newest=$(printf '%s\n%s\n' "$newest_needed" "$newest_allowed" | sort -V | tail -n 1)
if [ "$newest" != "$newest_allowed" ]; then
    echo "$library needs glibc $newest_needed, newer than the production image's $newest_allowed" >&2
    exit 1
fi
echo "$library: x86-64, needs glibc ${newest_needed:-(none)}, the production image has $newest_allowed"
