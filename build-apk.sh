#!/usr/bin/env bash
# Run from the repository root. Reserve only after signing has been configured.
set -euo pipefail
cd "$(dirname "$0")"
number=$(python3 .github/scripts/build_number.py)
echo "WeaveX build $number"
export WEAVEX_BUILD_NUMBER="$number"
exec bash ./gradlew :app:assembleStandardRelease "$@"
