# Security Policy

## Reporting a vulnerability

Please report vulnerabilities privately via GitHub's **Security → Report a vulnerability** feature on this repository (available once the repository is public or for collaborators while private), or by opening a maintainer conversation. Do **not** open public issues for vulnerabilities.

Include: affected version, steps to reproduce, impact, and whether you'd like credit.

## Scope notes

- The app talks to Cloudflare's WARP registration API and MASQUE endpoints. Vulnerabilities in those services belong to Cloudflare — report via https://www.cloudflare.com/disclosure/ .
- Keys and tokens are stored under the Android Keystore; reports about key material leakage are treated as critical.
- The tunnel engine (`devcop-masque-engine`) is security-critical; keep reports private until a fix ships.

## Supported versions

Only the latest tagged release receives fixes.
