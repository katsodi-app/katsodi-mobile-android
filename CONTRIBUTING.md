# Contributing to Katsodi

Thank you for helping! This repository holds the Katsodi app for Android (Kotlin, Jetpack Compose).

## Ideas and bugs

- Open an issue in this repository. For a bug, include your Android version, device and the steps that led to it.
- Search the existing issues first; add details to one that matches.
- Questions and discussion: [Discord](https://discord.gg/hDpZq49wCU) or [Telegram](https://t.me/katsodi).
- Security problems go privately, not in issues: see [SECURITY.md](./SECURITY.md).

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Keep each pull request to one change, with small logical commits.
3. Run the checks before opening it:

```bash
./gradlew testDebugUnitTest lintDebug detekt
./gradlew verifyRoborazziDebug
```

4. Describe what changed and how you checked it; add screenshots for interface changes.

- Interface text comes from `shared-resources/generated/strings.json`, which is generated from the website's translations: suggest wording changes in [katsodi-web](https://github.com/katsodi-app/katsodi-web).
- Do not commit secrets (`.env` files, keys, keystores) or build output.
- Katsodi syncs playback and links to licensed sources; it never hosts or rips video or music, and pull requests that bypass DRM, paywalls, ads or embed restrictions will not be accepted.

## Licence

By contributing you agree that your contribution is released under the project's licence: the [GNU AGPL-3.0](./LICENSE) with the additional terms in [NOTICE](./NOTICE), including the attribution "Based on Katsodi by Veracept".

<!-- Katsodi monorepo: android/, published as katsodi-mobile-android. Obsidian vault index: [[docs/Home]] -->
