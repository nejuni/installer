# Installer (com.nejuni.installer)

Tiny Gruvbox-dark file manager that does one thing: browse folders, show APK
thumbnails, and install the APK you tap. No libraries, no cut/copy/paste.

First launch asks for: 1) all-files storage access, 2) permission to install apps.
Files are listed by modified date, newest first (sort button in the header).

## Build
Push to GitHub. The workflow in `.github/workflows/build.yml` builds the APK
(Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, JDK 17) and uploads it as an artifact.
Push a tag like `v1.0.0` to publish a GitHub Release.

## Optional release signing (repo secrets)
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Without them, non-tag builds are signed with the debug key; tag builds fail.
