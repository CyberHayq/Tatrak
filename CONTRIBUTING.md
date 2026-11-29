# Contributing to Tatrak

## Issues

The [issue tracker](https://github.com/CyberHayq/Tatrak/issues) is for bug reports and feature
requests. Questions and help with setup go to
[Discussions](https://github.com/CyberHayq/Tatrak/discussions); security problems go to a
[private report](SECURITY.md), never a public issue.

- Search the open and closed issues first. If yours exists, add what is new there (a device,
  steps, a log) instead of opening another one; a "+1" comment adds nothing, a 👍 reaction does.
- One issue, one problem or one feature.
- Use the templates and fill in every required field. A bug report without a version, a device
  and steps to reproduce may be closed until they are added.
- Check that the bug still happens on the latest release or pre-release.
- Remove personal data from logs and screenshots: account and contact addresses, phone numbers,
  message text, keys and fingerprints.
- Stay on topic and be polite; comments that are neither may be removed.

## Code and translations

- Before a substantial change, open an issue to agree on the scope.
- Tatrak keeps the protocol and encryption code of Conversations unchanged; changes there are not
  accepted.
- Run `./gradlew testConversationsFreeDebugUnitTest` before you open a pull request.
- Contributions are licensed under the [GNU GPL v3](LICENSE).

Project design and development guidance live in [`knowledge/`](knowledge/), starting with the
[project overview](knowledge/project/overview.md).
