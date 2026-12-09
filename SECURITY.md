# Security Policy

## Supported Versions

AdFreeYT is distributed as a single APK release. Only the latest release is actively supported.

| Version | Supported |
|---------|-----------|
| Latest (v4.16.0) | ✅ |
| Older versions   | ❌ |

## Reporting a Vulnerability

AdFreeYT is a community-maintained, open-source YouTube client. There is no dedicated security team. If you discover a security vulnerability:

1. **Do not** open a public GitHub issue.
2. Contact the maintainers by opening a [private vulnerability report](https://github.com/Bit-manipulators/youtube-without-ads/security/advisories/new) on GitHub, or email the repository owner.
3. Include:
   - A clear description of the vulnerability and its impact.
   - Steps to reproduce (including APK version).
   - Any relevant logs, screenshots, or proof of concept.
   - Suggested remediation (if you have one).

## Disclosure Policy

- Reports will be acknowledged within 7 business days.
- You will be kept informed of progress toward a fix.
- Public disclosure will be coordinated with the reporter before a fix is released.
- Credit will be given upon request.

## Build & Supply Chain Security

- Release signing keys are **never committed** to this repository. Keystore passwords are injected via CI secrets or local Gradle properties (`~/.gradle/gradle.properties`) at build time.
- The `release.keystore` file and any `*.jks` / `*.keystore` files are gitignored.
- Dependencies are pinned in `gradle/libs.versions.toml` and monitored by Dependabot.
- NewPipe Extractor is fetched from JitPack; consider auditing it before building releases.

## Scope

This policy covers the AdFreeYT Android application and its build infrastructure. It does not cover third-party services (YouTube, JitPack, GitHub) or the upstream NewPipe / NewPipe Extractor projects.
