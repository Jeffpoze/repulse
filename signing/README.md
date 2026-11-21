# Debug signing key

`debug.keystore` signs **debug builds only** (application ID `app.repulse.debug`) on CI and on any developer machine, so a newer debug APK installs over an older one without erasing data.

- It is intentionally committed. It's not a secret: it can only sign the debug app, and its passwords are the Android debug defaults (`android`).
- Certificate SHA-256: `2ffaea60b8956f2a64d889218d4992f20bc4ecc1f4eced5bf10ad382740256f0`. CI fails if an APK is signed with anything else.
- **Never use it for the beta or release channels.** Those use a separate key held in a protected GitHub environment secret, not in this repository.
