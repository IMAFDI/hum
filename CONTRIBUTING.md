# Contributing

Thanks for helping. Bug reports, ideas and code are all welcome.

## Report a bug

Search the [open issues](https://github.com/IMAFDI/hum/issues) first, then [open a new one](https://github.com/IMAFDI/hum/issues/new/choose). A link to the song and your phone model help most.

Don't attach your Spotify file or Hum's library file. They contain personal data.

## Change the code

1. For anything bigger than a small fix, open an issue first, so we can agree on it before you spend time.
2. Fork the repository and make a branch.
3. Build and run the app as described in the [README](README.md#build-it-yourself).
4. Run the tests:
   ```bash
   cd android && ./gradlew testDebugUnitTest
   ```
   ```bash
   cd ios && xcodebuild test -scheme Hum -configuration Release ENABLE_TESTABILITY=YES -destination 'platform=iOS Simulator,name=YOUR SIMULATOR'
   ```
5. Open a pull request, with a screenshot if something looks different.

## Good to know

- **Both apps share the same rules.** Files have matching names, such as `Taste.swift` and `Taste.kt`. If you change how songs are scored, titles are cleaned or lyrics are matched, change both, or say in the pull request that the other one is still open.
- **Go easy on YouTube.** Every request goes through `Gate`, which limits and paces them. Please don't go around it. Work nobody is waiting for is marked as optional, so it stops first.
- **Nothing leaves the phone** except requests to YouTube, LRCLIB, and GitHub for new versions. No accounts, analytics or ads.
- **Few dependencies.** Use what the platform offers before adding a library.
- Rules that can go wrong quietly, such as title cleaning, lyrics matching and the Spotify import, need a test.

By contributing you agree that your work is published under the [GPL-3.0](LICENSE).
