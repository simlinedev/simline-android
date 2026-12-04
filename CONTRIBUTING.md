# Contributing

Thanks for wanting to help with Simline.

**Issues are the best way to contribute right now.** We build Simline ourselves with an
agent-driven workflow, so we usually turn a clear issue into a change faster than we can review
an outside pull request. Pull requests are welcome, but please open an issue first so we can
agree on the change before you spend time on it.

- **Bugs:** open an issue with the app version (the APK's name, or the top of a shared
  diagnostics file), the phone's maker, model and Android version, what you expected and what
  happened. **Share diagnostics** (Keep Simline running → Diagnostics) helps a lot: it never
  contains message text, and phone numbers are masked.
- **Ideas and feature requests:** open an issue and describe the problem you want solved.
- **Server issues** (dashboard, API, pairing codes): open them in [simlinedev/simline](https://github.com/simlinedev/simline).
- **Questions:** ask in our Discord: https://discord.gg/NNa99jE488
- **Security issues:** email security@simline.dev instead of opening an issue (see
  [SECURITY.md](SECURITY.md)).

Changes must keep `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` and
`scripts/check-permissions.sh` passing. A change that needs a new Android permission has to
update [PERMISSIONS.md](PERMISSIONS.md) and explain why in the issue first.
