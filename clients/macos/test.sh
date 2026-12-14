#!/usr/bin/env bash
# Run the Mac app's unit tests (Tests/GrouseTests, Swift Testing).
#
# With only the Command Line Tools (no Xcode), Swift Testing lives outside the default
# search path, so the framework and its interop library are named explicitly. Needs a
# prior ./build.sh (it writes Package.swift and the core library the app links).
set -euo pipefail
cd "$(dirname "$0")"
export MACOSX_DEPLOYMENT_TARGET=15.0
CLT=/Library/Developer/CommandLineTools/Library/Developer
F="$CLT/Frameworks"
L="$CLT/usr/lib"
exec swift test \
    -Xswiftc -F -Xswiftc "$F" \
    -Xlinker -F -Xlinker "$F" \
    -Xlinker -rpath -Xlinker "$F" \
    -Xlinker -rpath -Xlinker "$L" "$@"
