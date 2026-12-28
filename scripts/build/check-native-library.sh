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

export LC_ALL=C

header=$(readelf --file-header "$library")
class=$(printf '%s\n' "$header" | sed -n 's/^ *Class: *//p')
machine=$(printf '%s\n' "$header" | sed -n 's/^ *Machine: *//p')
if [ "$class" != "ELF64" ] || [ "$machine" != "Advanced Micro Devices X86-64" ]; then
    echo "$library is $class, $machine: the production image runs x86-64 (ELF64) only" >&2
    exit 1
fi

# The only shared library it may need is glibc's libc, which the image has.
dynamic=$(readelf --dynamic --wide "$library")
needed=$(printf '%s\n' "$dynamic" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | sort -u | tr '\n' ' ')
if [ "$needed" != "libc.so.6 " ]; then
    echo "$library needs [${needed% }]: only libc.so.6 is allowed" >&2
    exit 1
fi

# A library linked against glibc names at least one GLIBC_ version; none means it was not (musl, or a failed read).
versions=$(readelf --version-info --wide "$library")
newest_needed=$(printf '%s\n' "$versions" | grep -o 'GLIBC_[0-9][0-9.]*' | sed 's/^GLIBC_//' | sort -u -V \
    | tail -n 1)
if [ -z "$newest_needed" ]; then
    echo "$library names no glibc symbol version: it was not linked against glibc" >&2
    exit 1
fi
newest=$(printf '%s\n%s\n' "$newest_needed" "$newest_allowed" | sort -V | tail -n 1)
if [ "$newest" != "$newest_allowed" ]; then
    echo "$library needs glibc $newest_needed, newer than the production image's $newest_allowed" >&2
    exit 1
fi
echo "$library: x86-64, needs libc.so.6 with glibc $newest_needed, the production image has $newest_allowed"
