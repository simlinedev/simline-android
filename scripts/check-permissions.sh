#!/usr/bin/env bash
# Fails if a built APK requests a permission that isn't in PERMISSIONS.md. It reads the merged
# manifest inside the APK (aapt2 dump permissions), so permissions added by libraries count too.
#
# Usage: scripts/check-permissions.sh [path/to/app.apk]   (default: the debug APK)
# Env: AAPT2=/path/to/aapt2, or ANDROID_HOME / ANDROID_SDK_ROOT / local.properties.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
die() { echo "check-permissions: $*" >&2; exit 2; }

apk="${1:-$root/app/build/outputs/apk/debug/app-debug.apk}"
[[ -f "$apk" ]] || die "APK not found: $apk (build it first: ./gradlew :app:assembleDebug)"
aapt2="${AAPT2:-}"
if [[ -z "$aapt2" ]]; then
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [[ -z "$sdk" && -f "$root/local.properties" ]] && sdk="$(sed -n 's/^sdk\.dir=//p' "$root/local.properties")"
  [[ -n "$sdk" ]] || die "set ANDROID_HOME (or AAPT2)"
  aapt2="$(ls -d "$sdk"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1 || true)"
  [[ -n "$aapt2" ]] || die "no aapt2 under $sdk/build-tools"
fi

# Every `android.permission.X` / `com.example.Y` in PERMISSIONS.md's "Allowed" table.
allow="$(awk '/^## Allowed/{on=1;next} /^## /{on=0} on' "$root/PERMISSIONS.md" | grep -o '`[A-Za-z0-9_.]*`' | tr -d '`' \
  | while read -r p; do if [[ "$p" == *.* ]]; then echo "$p"; else echo "android.permission.$p"; fi; done | sort -u)"
[[ -n "$allow" ]] || die "no allowlist in PERMISSIONS.md"
never="android.permission.READ_SMS android.permission.WRITE_SMS android.permission.RECEIVE_MMS android.permission.RECEIVE_WAP_PUSH android.permission.READ_CALL_LOG android.permission.WRITE_CALL_LOG android.permission.PROCESS_OUTGOING_CALLS android.permission.QUERY_ALL_PACKAGES android.permission.BIND_ACCESSIBILITY_SERVICE android.permission.CAMERA"

dump="$("$aapt2" dump permissions "$apk")"
own="$(sed -n 's/^permission: //p' <<<"$dump" | sort -u)"
requested="$(sed -n "s/^uses-permission[a-z0-9-]*: name='\([^']*\)'.*/\1/p" <<<"$dump" | sort -u)"
[[ -n "$requested" ]] || die "no uses-permission entries in $apk"

fail=0
while read -r p; do
  if [[ " $never " == *" $p "* ]]; then echo "  FORBIDDEN    $p"; fail=1
  elif grep -qxF "$p" <<<"$allow"; then echo "  ok           $p"
  elif [[ -n "$own" ]] && grep -qxF "$p" <<<"$own"; then echo "  ok (own)     $p"
  else echo "  NOT ALLOWED  $p"; fail=1
  fi
done <<<"$requested"
[[ $fail -eq 0 ]] || { echo "Permission check FAILED: see PERMISSIONS.md" >&2; exit 1; }
echo "Permission check passed."
