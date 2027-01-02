# Security

## Reporting a vulnerability

Please do not describe a vulnerability in a public issue, pull request or discussion.

1. If the repository's **Security** tab shows **Report a vulnerability**, use it. Only the maintainers can read the report.
2. If it does not, open an issue that says only that you have a security report and asks for a private way to send it. Leave out every detail.

Tell us what is affected, how to reproduce it, and the version code from the release notes. Remove API keys, chats and other personal data.

## Which versions get fixes

Only the latest [release](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) and the gateway that serves it. Fixes come in a new release.

## What was examined

[docs/AKSARA_SENTINEL.md](docs/AKSARA_SENTINEL.md) holds the last audit: threats, repairs with their evidence, where data is stored, what each provider says about it, and the limits.

## What this covers

- The Android app, its Cortex workstation and the gateway in this repository.
- A provider, connector or upstream project has its own process. Report a flaw there to its owner, and tell us if Aksara makes it worse.

Please test only with your own device, accounts and data, and do not load or drain the shared gateway.
