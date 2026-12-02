# Installer (com.nejuni.installer)

Bare-minimum Gruvbox-dark APK installer: current path on top, folder and APK
names below (newest modified first). Tap a folder to open it, tap an APK to install.
No icons, no thumbnails, no libraries.

First launch asks for storage access, then permission to install apps.

Build: push to GitHub; `.github/workflows/build.yml` builds the APK (artifact).
Push a tag like `v1.0.0` to publish a release.

Optional signing secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
