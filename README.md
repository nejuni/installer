# installer

A tiny, dependency-free Android app (pure Java, no AndroidX/Kotlin runtime) that installs an `.apk`
through the system package installer (the normal Install prompt and "Installing..." window). It has no visible UI of its own.

- package: `com.nejuni.installer`
- minSdk 30, targetSdk 36
- permissions: `REQUEST_INSTALL_PACKAGES`, `MANAGE_EXTERNAL_STORAGE` (grant both once)

Open an `.apk` with it (`ACTION_VIEW`, `file://` or `content://`) and the system "Install" prompt appears.
