# Shipping REPULSE

Production uses application ID app.repulse on both phone and watch. Configure a GitHub environment called production with tag restrictions and a reviewer where supported. Generate a dedicated key offline, retain an encrypted backup, and store its Base64 keystore and passwords as REPULSE_KEYSTORE_B64, REPULSE_STORE_PASSWORD and REPULSE_KEY_PASSWORD environment secrets. Set REPULSE_KEY_ALIAS and REPULSE_CERT_SHA256 as environment variables. Keep the same signing key for future upgrades.

Merge the release changes into the release source, increase repulse.versionCode and set repulse.versionName to the intended version in gradle.properties. After testing, push the matching vMAJOR.MINOR.PATCH tag. The release workflow builds and checks both apps, signs them with the production key, and publishes them and their checksums together.

Existing debug installs use a different application ID. Export and restore the workout history across the two installs before removing the debug app. Re-pair the production phone and watch apps.
