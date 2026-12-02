---
name: refresh-apple
description: Re-sign and reinstall REPULSE on the iPhone 17 Pro Max and Apple Watch Ultra 2 before the free-account signature expires (every 7 days), or fix it after it has. Use when asked to reinstall or refresh the iPhone or Apple Watch app, when REPULSE won't open on them, or to check when the signature runs out.
---

# Refresh REPULSE on iPhone and Apple Watch

The apps are signed with a free Apple account, so each install stops opening after 7 days.
`scripts/reinstall-apple.sh` re-signs and reinstalls them. The launchd job
`app.repulse.ios.reinstall` (`scripts/app.repulse.ios.reinstall.plist`) runs it at login and every
4 hours. It only rebuilds when a signature has under 2 days left. It logs to `/tmp/repulse-reinstall.log`
and shows a Mac notification when it can't renew a signature that has under a day left.

Never uninstall the app or clear its data: installing over it keeps the workouts.

## Steps

1. **When does it expire?**
   ```bash
   for f in ios/build-device/.installed-*-expiry; do echo "$f: $(cat "$f")"; done
   ```
   These dates are UTC. Also check the log for recent failures:
   ```bash
   grep -E "^20[0-9]{2}-|error:" /tmp/repulse-reinstall.log | tail -20
   ```
2. **Is the job loaded?** `launchctl list | grep app.repulse.ios.reinstall` should show it. If it's missing:
   ```bash
   cp scripts/app.repulse.ios.reinstall.plist ~/Library/LaunchAgents/ && launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/app.repulse.ios.reinstall.plist
   ```
3. **Refresh now:** `scripts/reinstall-apple.sh --force` (run it in the background: a build takes a few minutes).
4. **Confirm it's installed:**
   `xcrun devicectl device info apps --device <udid> | grep -i repulse`. The UDIDs are at the top of the script.

## Failures

- **"Xcode isn't signed in to your Apple ID" (exit 78), or `No Accounts` in the log:** Xcode has lost its
  account. Only the user can fix this, in Xcode > Settings > Accounts. Never enter their Apple ID or password.
  Once they've signed in, run step 3 again.
- **`CoreDeviceError 4000` / "could not be established", or "not reachable":** the device is locked,
  asleep or off the network. Ask the user to unlock it and keep it near the Mac (a cable helps for the
  iPhone), then retry.
- **`CoreDeviceError 3002` or `-402653181` on the watch:** the watch is locked or not on Wi-Fi.
  Retry the watch alone a few times, 20 s apart:
  `xcrun devicectl device install app --device <watch udid> ios/build-device/Build/Products/Debug-watchos/RepulseWatch.app`
- **Signature mismatch on install:** stop and tell the user. Don't uninstall to get around it.

After a manual `devicectl` install the expiry files aren't updated, so the job may run again early.
That's harmless.
