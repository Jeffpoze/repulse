# Shipping REPULSE

Production uses application ID app.repulse on both phone and watch. Configure a GitHub environment called production with tag restrictions and a reviewer where supported. Generate a dedicated key offline, retain an encrypted backup, and store its Base64 keystore and passwords as REPULSE_KEYSTORE_B64, REPULSE_STORE_PASSWORD and REPULSE_KEY_PASSWORD environment secrets. Set REPULSE_KEY_ALIAS and REPULSE_CERT_SHA256 as environment variables. Keep the same signing key for future upgrades.

Merge the stacked pull requests into main and confirm their CI checks, increase repulse.versionCode and set repulse.versionName to the intended version in gradle.properties. After testing the integrated build, push the matching vMAJOR.MINOR.PATCH tag. The release workflow builds and checks both apps, signs them with the production key, and publishes them and their checksums together.

Existing debug installs use a different application ID. Export and restore the workout history across the two installs before removing the debug app. Re-pair the production phone and watch apps.

CI checks the unsigned production variants during ordinary branch builds. The publish job accepts only a matching version tag on a commit reachable from main. Keep temporary builds in Actions artifacts. After verifying the signed pair and confirming that existing data transfers, retire obsolete prerelease assets and tags with the repository owner's approval.
