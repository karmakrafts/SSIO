## [Unreleased]

### Changed

- Fixed broken Maven Central publication, due to mismatched staging repositories

### Fixed

- Linux tests and file IO on hosts without io_uring support
- Native file EOF handling, partial writes, overwrite behavior and IO error reporting
- Linux io_uring completion batches and sequential file offsets

## [1.3.0]

### Changed

- Updated to Kotlin 2.5.0-RC2
- Updated to kotlinx.io 0.9.3
- Updated to kotlinx.benchmark 0.6.0-RC2
- Updated to Gradle 9.9.3
- Updated to Android Gradle 9.5.3
- Updated to Karma Conventions 1.23.0.329-SNAPSHOT
- Updated to Filament 2.4.0.111-SNAPSHOT
- Updated to Dokka 2.3.0
- Updated to Kotlin Wrappers 2026.11.4
- Switched to NMCP based KAR publishing
- Switched from OSHI to kPlatform for host detection

### Added

- `AsyncRawSource.asInputStream` for JVM & Android
- `AsyncRawSource.asByteChannel` for JVM & Android
- `AsyncRawSink.asOutputStream` for JVM & Android
- `AsyncRawSink.asByteChannel` for JVM & Android
- `AsyncRawSource.asBlocking` for all targets except web
- `AsyncRawSink.asBlocking` for all targets except web

### Fixed

- `RawSource.asAsync` not chunking work onto platform IO dispatcher
- `RawSink.asAsync` not chunking work onto platform IO dispatcher
- Default internal buffer size being 8192 bytes in some places instead of 4096 bytes

## [1.2.0]

### Changed

- Updated to Karma Conventions 1.12.1
- Updated to Kotlin 2.3.20-RC

## [1.1.0]

### Added

- Added automatic changelog & releases
- Added NoOp module
- Added VFS module
- Added pipeline module
- Added `ExperimentalSsioApi` annotation for incubating APIs
- Added RandomAsyncSource
- Added DiscardingAsyncSink

### Changed

- Updated to Karma Conventions 1.11.4
- Split IO APIs into separate module