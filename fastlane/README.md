fastlane documentation
----

# Installation

Make sure you have the latest version of the Xcode command line tools installed:

```sh
xcode-select --install
```

For _fastlane_ installation instructions, see [Installing _fastlane_](https://docs.fastlane.tools/#installing-fastlane)

# Available Actions

## Android

### android internal

```sh
[bundle exec] fastlane android internal
```

Deploy to Play Store Internal Testing (what the release workflow runs)

### android closed

```sh
[bundle exec] fastlane android closed
```

Deploy to Play Store Closed Testing (MANUAL ONLY: no workflow runs this lane)

### android production

```sh
[bundle exec] fastlane android production
```

Deploy to Play Store Production (MANUAL ONLY: no workflow runs this lane; promote on purpose)

----

This README.md is auto-generated and will be re-generated every time [_fastlane_](https://fastlane.tools) is run.

More information about _fastlane_ can be found on [fastlane.tools](https://fastlane.tools).

The documentation of _fastlane_ can be found on [docs.fastlane.tools](https://docs.fastlane.tools).
