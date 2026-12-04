# Security policy

If you find a security issue in Simline Community for Android, please email
**security@simline.dev** instead of opening a public issue. Include steps to reproduce, the app
version and the phone's Android version.

We reply within 3 working days, keep you updated while we fix it, and credit you in the release
notes if you'd like.

Supported versions: the latest release. Update when a release notes a security fix.

What the app protects: the device token it gets when pairing is encrypted with a key in the
Android Keystore and only ever sent to the server it paired with, over `https://` (plain
`http://` only in debug builds, to a local or private-network address). The app has no
backup of its data (`allowBackup="false"`).
