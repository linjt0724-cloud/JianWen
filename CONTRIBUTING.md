# Contributing to JianWen

Thanks for considering a contribution. JianWen is deliberately small in scope,
and keeping it that way is part of the design. This document explains what is
welcome and what is not.

## What is welcome

- **Bug fixes** — anything that is broken, crashes, or behaves inconsistently.
- **RSS compatibility fixes** — feeds that fail to parse, timezones, encodings,
  paywalled or odd-shaped XML. Real-world feed tolerance is a feature here.
- **Translation** — the UI ships in 简体中文 and English. Both language files
  must stay in sync; a change to one must be mirrored in the other.
- **Documentation** — README, PRIVACY, build instructions, this document.
- **Focused pull requests** — one topic per PR.

## Principles

- **Small scope.** A PR that fixes one thing is merged faster than a PR that
  fixes five. If you find yourself touching many unrelated files, split it.
- **Add tests where appropriate.** Parser fixes, normalisation logic, codec
  behaviour and anything with edge cases should come with a unit test
  (`app/src/test`).
- **No hardcoded API key.** Never. AI access is strictly BYOK: the user enters
  their own key in Settings. A PR that introduces any built-in, shared or
  fallback key will be rejected outright.
- **Preserve the local-first design.** JianWen-managed application state stays
  local by default. There is no JianWen account, no backend and no cloud sync,
  and PRs should not move the project in that direction. External network
  requests should remain limited to the network model the project already
  documents: feed fetching, hot lists, article-related network access (images,
  opening articles), and the user-configured AI provider.
- **Avoid unnecessary server dependencies.** If a feature can be computed
  locally, it should be computed locally. New network endpoints beyond feed
  fetching, article images, the existing hot lists and the user-configured AI
  provider need a strong justification.

## Out of scope

To keep expectations clear, these are not accepted as pull requests:

- New AI providers beyond the OpenAI-compatible protocol
- Cloud sync, social features, or accounts
- Replacing the local database with a remote service
- Large-scale refactors with no behavioural fix attached

## How to submit

1. Fork the repository and create a branch from `main`.
2. Make your change with a clear, focused commit history.
3. Verify locally before opening the PR:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:lintDebug
   ./gradlew :app:assembleDebug
   ```
4. Open a pull request that describes: what was wrong, what you changed, and
   how you verified it.

## Reporting bugs

Open an issue and include, where relevant:

- Device model and Android version
- The feed URL involved (for RSS issues)
- Steps to reproduce, and what you expected vs. what happened

Please do not paste your API key into an issue — not even a "harmless" one.

## Licence

By contributing, you agree that your contributions are licensed under the
Apache License 2.0, the same licence as the rest of the project
(see [LICENSE](./LICENSE)).
