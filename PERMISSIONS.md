# Permissions

Simline Community asks for these Android permissions and nothing else.
`scripts/check-permissions.sh` checks a built APK against the table below (CI runs it).

## Allowed

| Permission | Why |
|---|---|
| `SEND_SMS` | Send the texts your server asks this phone to send (asked at runtime, after the in-app explanation) |
| `RECEIVE_SMS` | Forward new incoming texts to your server (asked at runtime, after the in-app explanation) |
| `INTERNET` | Talk to your server |
| `POST_NOTIFICATIONS` | The ongoing "Simline is running" notification (Android 13+, asked at runtime) |
| `FOREGROUND_SERVICE` | Keep the connection open in a foreground service |
| `FOREGROUND_SERVICE_REMOTE_MESSAGING` | The foreground service's type: texts for your other devices |
| `RECEIVE_BOOT_COMPLETED` | Reconnect after a reboot, only while paired |
| `ACCESS_NETWORK_STATE` | Reconnect as soon as the network comes back |
| `WAKE_LOCK` | Background catch-up jobs (WorkManager) |

`dev.simline.community.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` is a private permission the app
defines for itself (AndroidX); it gives nothing to other apps.

## Never

`READ_SMS`, `WRITE_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH`, any call log permission,
`QUERY_ALL_PACKAGES`, accessibility services, `CAMERA`. The app never reads the texts already on
the phone: only new ones, as they arrive.

Package visibility (not a permission): the manifest names one package,
`com.transsion.phonemaster` (Tecno, Infinix, itel), so the health screen can open its auto-start
settings.
