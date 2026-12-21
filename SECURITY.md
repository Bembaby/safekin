# Reporting a security or privacy concern

Use [GitHub private vulnerability reporting](https://github.com/Bembaby/safekin/security/advisories/new). The public issue tracker and pull requests are visible to everyone.

Describe the affected build, the access you expected and what happened. Where possible, include a short reproduction using the fictional trial accounts on a machine you control. Leave out real health information, names, account or device identifiers, instance addresses, raw logs, session cookies, passwords, unlock phrases, invitation codes and keys.

## What is ready for testing

The [local lab](TESTING.md) is for synthetic testing. There is no supported hosted release. The watch path, phone imports, reports and family service each have [separate release requirements](docs/architecture/testing.md#release-decisions). The signed-in trial uses disposable local accounts. Its identity service, HTTP loopback connections and database are development infrastructure.

Keep personal records and real accounts out of the trial. Stop it with [Stop-SafeKin.cmd](Stop-SafeKin.cmd) when finished. [The threat model](docs/architecture/SafeKin-threat-model.md) and [verification plan](docs/architecture/security-verification.md) describe the intended protection and the work still required before real enrollment.
