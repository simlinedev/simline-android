# Privacy

Simline Community for Android talks only to the Simline server you pair it with. It has no
analytics, no crash reporting, no advertising and no Google Play services or Firebase, and its
developers receive nothing from it.

## What goes to your server

- **Texts you send through Simline:** the server asks the phone to send them; the phone reports
  whether each was sent and delivered.
- **New incoming texts** (sender, text, time and SIM), unless your incoming-text filters keep
  them on the phone. Texts already on the phone are never read.
- **The phone's state:** maker and model, Android and app versions, SIM slots and carriers,
  battery level, and a count of queued texts.
- **Diagnostics, only when you tap "Send to your server"** and confirm: the app's log of
  connections and message results, without message text and with phone numbers masked.

Whoever runs the server decides how long it keeps this. Connections use `https://`.

## What stays on the phone

The pairing (with the device token, encrypted with an Android Keystore key), the texts waiting
to be sent or reported, your filters, and a 7-day diagnostics log. **Share diagnostics** hands
that log to an app you choose; nothing else leaves the phone.

## Permissions

See [PERMISSIONS.md](PERMISSIONS.md). The app never reads your existing texts, contacts or call
log, and never uses the camera (QR codes are scanned by your camera app or a scanner app).
