# Security Policy

## Supported Versions
Security fixes go to the `main` branch and reach production with the next release. Only the latest
release is supported.

## Reporting a Vulnerability
If you discover a security vulnerability in HESTIA, please DO NOT open a public issue, pull request
or discussion. Report it privately through one of these channels:

- **GitHub private vulnerability reporting** (preferred): repository tab "Security" → "Report a
  vulnerability" (<https://github.com/ls1intum/hestia/security/advisories/new>).
- **E-mail** to the AET infrastructure team, <support@aet.cit.tum.de>, with "HESTIA" in the subject.

Include the affected component, the steps to reproduce and the impact you expect. We confirm receipt
within 5 working days. Confirmed vulnerabilities are fixed within the response times of the AET
Service Development Guidelines (section 6) and reported to the service owner, the AET infrastructure
team and the chair, as section 8 of those guidelines requires.

Maintainers and contributors track known, unfixed vulnerabilities as draft security advisories
(repository tab "Security" → "Advisories"), not in issues, pull requests or documents. The people
working on a fix are added to the advisory; it is published once the fix is merged.

## Authentication
HESTIA is one server for all tools. Users log in with single sign-on (SAML 2.0) through their
institution's identity provider; every API endpoint except a few public ones (health checks, the
login flow and the service-provider metadata) requires a login and an explicit permission check.

The server has a development login that signs every request in as a fixed user (Spring profile
`local`). It is meant for local development and VPN-internal test machines only. The server refuses
to start with it on Production.
