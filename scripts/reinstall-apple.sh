#!/usr/bin/env bash
# Keeps REPULSE on iPhone and Apple Watch Ultra 2 from expiring. Apps signed with a free Apple account
# stop opening after 7 days, so this re-signs and reinstalls when either device's installed build has
# under 2 days left. Your workout data stays: installing over the app preserves its local database.
# Run it by hand, or let launchd run it every few hours (see app.repulse.ios.reinstall.plist next to it).
#   scripts/reinstall-apple.sh          reinstall only when needed
#   scripts/reinstall-apple.sh --force  reinstall both now
set -euo pipefail
export PATH="/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"
export LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
cd "$(dirname "$0")/.."

IPHONE_UDID="${IPHONE_UDID:-00008150-00022D122644401C}"
WATCH_UDID="${WATCH_UDID:-00008310-000708612241A01E}"
BUNDLE_PREFIX="app.repulse.ios"
DD="ios/build-device"
IOS_APP="$DD/Build/Products/Debug-iphoneos/REPULSE.app"
WATCH_APP="$DD/Build/Products/Debug-watchos/RepulseWatch.app"
IPHONE_STAMP="$DD/.installed-iphone-expiry"
WATCH_STAMP="$DD/.installed-watch-expiry"
MIN_LEFT=$((2 * 86400))

log() { echo "$(date '+%Y-%m-%d %H:%M') $*"; }
# A Mac notification, so a failed refresh doesn't go unnoticed until the app stops opening.
notify() { osascript -e "display notification \"$1\" with title \"REPULSE refresh\"" >/dev/null 2>&1 || true; }
# Xcode needs your Apple ID (Xcode > Settings > Accounts) to make new signing profiles. With no account,
# the list prints as just its empty brackets (4 lines).
has_xcode_account() {
  (( $(defaults read com.apple.dt.Xcode DVTDeveloperAccountManagerAppleIDLists 2>/dev/null | grep -c .) > 4 ))
}
profile_expiry() { security cms -D -i "$1" 2>/dev/null | plutil -extract ExpirationDate raw - 2>/dev/null || true; }
seconds_left() {
  [[ -n "${1:-}" ]] || { echo 0; return; }
  echo $(( $(date -j -u -f '%Y-%m-%dT%H:%M:%SZ' "$1" +%s) - $(date +%s) ))
}

# Earliest expiry across an app bundle and any embedded widget/watch extensions.
min_expiry_for() {
  local earliest="" earliest_sec=999999999
  for p in "$@"; do
    [[ -f "$p" ]] || { echo ""; return; }
    local exp sec
    exp=$(profile_expiry "$p")
    [[ -n "$exp" ]] || { echo ""; return; }
    sec=$(seconds_left "$exp")
    if (( sec < earliest_sec )); then
      earliest_sec=$sec
      earliest=$exp
    fi
  done
  echo "$earliest"
}

iphone_profiles() {
  min_expiry_for \
    "$IOS_APP/embedded.mobileprovision" \
    "$IOS_APP/PlugIns/RepulseWidgets.appex/embedded.mobileprovision"
}

watch_profiles() {
  min_expiry_for \
    "$WATCH_APP/embedded.mobileprovision" \
    "$WATCH_APP/PlugIns/RepulseWatchWidgets.appex/embedded.mobileprovision"
}

needs_refresh() {
  local stamp="$1"
  [[ "${FORCE:-0}" == "1" ]] && return 0
  [[ -f "$stamp" ]] || return 0
  local exp
  exp=$(cat "$stamp" 2>/dev/null || true)
  (( $(seconds_left "$exp") <= MIN_LEFT ))
}

is_reachable() {
  xcrun devicectl list devices 2>/dev/null | grep "$1" | grep -Eq '(^|[[:space:]])(available|connected)($|[[:space:]])'
}

clear_expiring_profiles() {
  local dir file app_id
  for dir in "$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles" "$HOME/Library/MobileDevice/Provisioning Profiles"; do
    [[ -d "$dir" ]] || continue
    for file in "$dir"/*.mobileprovision; do
      [[ -f "$file" ]] || continue
      app_id=$(security cms -D -i "$file" 2>/dev/null | plutil -extract Entitlements.application-identifier raw - 2>/dev/null || true)
      if [[ "$app_id" =~ \.${BUNDLE_PREFIX}(\.widgets|\.watchkitapp|\.watchkitapp\.widgets)?$ ]]; then
        log "Removing expiring cached profile $(basename "$file") ($app_id)"
        rm -f -- "$file"
      fi
    done
  done
}

build_watch() {
  xcodebuild -project ios/Repulse.xcodeproj -scheme RepulseWatch \
    -destination "generic/platform=watchOS" -derivedDataPath "$DD" \
    DEVELOPMENT_TEAM="$team" -allowProvisioningUpdates build -quiet
}

build_iphone() {
  xcodebuild -project ios/Repulse.xcodeproj -scheme Repulse \
    -destination "generic/platform=iOS" -derivedDataPath "$DD" \
    DEVELOPMENT_TEAM="$team" -allowProvisioningUpdates build -quiet
}

FORCE=0
[[ "${1:-}" == "--force" ]] && FORCE=1

need_iphone=0
need_watch=0
needs_refresh "$IPHONE_STAMP" && need_iphone=1
needs_refresh "$WATCH_STAMP" && need_watch=1

if (( !need_iphone && !need_watch )); then
  log "Signatures good (iPhone until $(cat "$IPHONE_STAMP"), Watch until $(cat "$WATCH_STAMP")); nothing to do."
  exit 0
fi

iphone_ok=0
watch_ok=0
if (( need_iphone )) && is_reachable "$IPHONE_UDID"; then iphone_ok=1; fi
if (( need_watch )) && is_reachable "$WATCH_UDID"; then watch_ok=1; fi

if (( !iphone_ok && !watch_ok )); then
  log "Neither iPhone nor Apple Watch Ultra 2 is reachable (same Wi-Fi or cable needed). Will try again next run."
  if (( $(seconds_left "$(cat "$IPHONE_STAMP" 2>/dev/null)") < 86400 || $(seconds_left "$(cat "$WATCH_STAMP" 2>/dev/null)") < 86400 )); then
    notify "REPULSE expires within a day and your iPhone and Apple Watch aren't reachable. Unlock them near the Mac."
  fi
  exit 75
fi

if ! has_xcode_account; then
  log "Xcode isn't signed in to your Apple ID, so REPULSE can't be re-signed. Open Xcode > Settings > Accounts and sign in."
  notify "Can't re-sign the iPhone and Apple Watch apps: sign in to Xcode > Settings > Accounts."
  exit 78
fi

team=$(security find-certificate -c "Apple Development" -p | openssl x509 -noout -subject | sed -n 's/.*OU *= *\([A-Z0-9]*\).*/\1/p')
mkdir -p "$DD"
log "Re-signing REPULSE with team $team from $(git rev-parse --abbrev-ref HEAD) @ $(git rev-parse --short HEAD)"

# The apps link the shared Kotlin code; rebuild it so they never ship stale logic.
./gradlew -q --console=plain :shared:assembleRepulseCoreDebugXCFramework
xcodegen generate --spec ios/project.yml --quiet

# Refresh Watch first so the iPhone bundle embeds the freshest Watch provisioning profile too.
install_watch() {
  build_watch || return 1
  w_exp=$(watch_profiles)
  if (( $(seconds_left "$w_exp") < MIN_LEFT )); then
    clear_expiring_profiles
    build_watch || return 1
    w_exp=$(watch_profiles)
  fi
  xcrun devicectl device install app --device "$WATCH_UDID" "$WATCH_APP" > /dev/null || return 1
  echo "$w_exp" > "$WATCH_STAMP"
  log "Installed RepulseWatch on Apple Watch Ultra 2. Good until $w_exp."
}

# A locked or sleeping watch must not stop the iPhone install; it's retried next run.
if (( watch_ok )); then
  install_watch || { log "Apple Watch Ultra 2 install failed (it may be locked); will retry next run."; watch_failed=1; }
elif (( need_watch )); then
  log "Apple Watch Ultra 2 not reachable yet; will retry next run."
fi

install_iphone() {
  build_iphone || return 1
  i_exp=$(iphone_profiles)
  if (( $(seconds_left "$i_exp") < MIN_LEFT )); then
    clear_expiring_profiles
    build_iphone || return 1
    i_exp=$(iphone_profiles)
  fi
  xcrun devicectl device install app --device "$IPHONE_UDID" "$IOS_APP" > /dev/null || return 1
  echo "$i_exp" > "$IPHONE_STAMP"
  log "Installed REPULSE on iPhone 17 Pro Max. Good until $i_exp."
}

iphone_failed=0
if (( iphone_ok )); then
  install_iphone || { log "iPhone 17 Pro Max install failed (it may be locked); will retry next run."; iphone_failed=1; }
elif (( need_iphone )); then
  log "iPhone 17 Pro Max not reachable yet; will retry next run."
fi

# Warn once a signature has under a day left and this run couldn't renew it.
DAY=86400
if (( need_iphone && (iphone_failed || !iphone_ok) )) && (( $(seconds_left "$(cat "$IPHONE_STAMP" 2>/dev/null)") < DAY )); then
  notify "REPULSE on iPhone expires within a day. Unlock it and keep it near the Mac, or run scripts/reinstall-apple.sh."
fi
if (( need_watch && (${watch_failed:-0} || !watch_ok) )) && (( $(seconds_left "$(cat "$WATCH_STAMP" 2>/dev/null)") < DAY )); then
  notify "REPULSE on Apple Watch expires within a day. Unlock it and keep it on Wi-Fi, or run scripts/reinstall-apple.sh."
fi
(( iphone_failed || ${watch_failed:-0} )) && exit 1 || exit 0
