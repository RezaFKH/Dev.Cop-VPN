# POCO X5 Pro device acceptance checklist

This checklist is required before describing Dev.Cop VPN as working or release-ready. CI builds the app and native binding but cannot validate Android's real VPN routing or the Cloudflare MASQUE path.

## Install

1. Open the successful CI run for the commit under test and download the `devcop-vpn-debug` artifact.
2. Install the APK on the POCO X5 Pro (Android 13/14), launch it, accept the Cloudflare terms, and register one anonymous WARP device.
3. Confirm the device appears as registered after force-stopping and reopening the app. Do not copy private keys or access tokens into logs or issue reports.

## Tunnel and recovery

- Grant Android VPN consent and connect over Wi-Fi; confirm the foreground notification and `Connected` state.
- Check ordinary HTTPS, IPv4 and IPv6 reachability, and DNS resolution. Compare the visible egress address before and after connecting.
- Run the endpoint scanner with the default IP list; verify bounded completion, responsive UI, and that a reachable candidate is selected only after a real MASQUE handshake.
- Disconnect from both the app and notification. Confirm the notification disappears and ordinary traffic returns.
- Repeat over mobile data. Exercise a network handoff, airplane mode, a bad endpoint override, screen-off/Doze, and Android's VPN revoke flow.
- During failures, verify the UI reports reconnecting/blocked and that traffic does not silently fall back outside the VPN. Confirm explicit disconnect restores ordinary connectivity.
- Reboot with Android always-on VPN disabled; verify no unexpected service loop or stale notification.

## Report

Record app version/commit, Android version, network type, exact step, expected vs actual, and redacted `adb logcat` around the event. Never attach the registration JSON, private key, access token, or unredacted device config. A successful run of this checklist is still a test result for that device/OS combination, not a claim of universal Android support.
