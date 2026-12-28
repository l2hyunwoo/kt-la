# Release

A GitHub release starts `.github/workflows/publish.yml`, which tests the library and publishes it to Maven Central. A published version cannot be changed or removed.

1. Check that the repository has these secrets: `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `GPG_KEY_CONTENTS`, `SIGNING_KEY_ID`, `SIGNING_PASSWORD`. The workflow stops at the start if one is missing.
2. Set `version` in `kt-la/build.gradle.kts` and in the install code of the readme.
3. For 0.1.0 only: remove the whole paragraph at the top of the readme that starts with "This library is not published yet."
4. Push to `main` and wait until CI passes.
5. Create a release with a new tag on that commit. The tag is the version, for example `0.1.0`. The workflow stops if the tag and the version differ. Do not mark it as a pre-release, or the workflow does not start.
6. When the version is on Maven Central, run a test in a new project that uses the install code of the readme.

Publish only from the workflow. Files built on your own computer contain the paths of your folders.
