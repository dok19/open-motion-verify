# Security

This project's supported release line is the latest 0.1 prerelease. Report suspected vulnerabilities through the repository's **Security → Report a vulnerability** private channel when available. Use the GitHub maintainer profile listed under the repository owner if private reporting is unavailable and a private contact is published. Keep unredacted evidence out of public issues.

## Trust boundaries

- A signature binds the submitted payload to a previously approved key. A modified client, compromised system, colluding device or manipulated sensors can still report incorrect evidence.
- The reference endpoint binds requests to a configured subject. Use application-owned identity, authenticated TLS, key enrollment and revocation, throttling and server-side abuse monitoring on any external service.
- An APK signature does not attest the workout. For future Play Integrity integration, verify tokens on a trusted backend, bind them to a server request, and treat the result as one additional signal.
- Reports contain motion features, timestamps and proximity to known points even without raw GPS. Set access limits and retention. The package has no telemetry or remote requester.
- A paused or interrupted session can omit data. Weak or missing signals should remain held. Fitness or location rewards are outside the reference service.

See [pre-release review](docs/AUDIT.md) and [field plan](docs/TEST-REPORT.md).
