# Security Policy

## Supported versions

| Version | Supported |
|---|---|
| v1.0.x | yes |

## Reporting a vulnerability

Please report privately through one of these channels:

- GitHub [Private vulnerability reporting](https://github.com/Linyutian742/yueshen-app/security/advisories/new) (recommended)
- A private message to the repository owner

Do not open a public issue for an exploitable vulnerability. Include affected version, reproduction steps, impact and any suggested fix. You will get an acknowledgement within 7 days.

## Scope

In scope: the Android app, the update pipeline (`update/update.json`, `functions/[[path]].js`, cron sync), and anything that could bypass the install confirmation, SHA-256 check or read-only snapshot boundary.

Out of scope: third-party mirror availability, issues that require a compromised device or an already-granted Root shell, and feature requests (use the Issue Forms instead).
