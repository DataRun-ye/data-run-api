# GS1 Barcode Syntax Engine, vendored

GS1's Barcode Syntax Engine and its Java binding, as GS1 releases them, used to read and check scanned codes on upload
([spec, D7](../../docs/features/scanned-code/spec.md)). The phone app vendors the same files from the same release, so
both sides accept exactly the same element strings.

- **Source:** `github.com/gs1/gs1-syntax-engine`, tag `1.4.1`, commit `ec595ff68364dd0056abd3b89d087ff5fbc9bf8e`
  (2026-05-28). Its embedded AI table is GS1 Syntax Dictionary release 2026-01-27.
- **Licence:** Apache-2.0, [LICENSE](LICENSE); GS1 publishes no NOTICE file. The build copies the licence next to the
  native library in the image (`/app/native`) and into the jar (`META-INF/third-party/gs1-syntax-engine/`).
- **Files:** every file here is byte-identical to the tag; none is changed.
  - `src/c-lib/`: the engine's library sources and headers, and its linters in `syntax/`, the same 58 files the phone
    app vendors. Left out: its tests, fuzzers, example and console apps, Makefile and Visual Studio files, and the
    dictionary text file, which the embedded table (`aitable.inc`) replaces.
  - `src/java/`: the JNI binding, `gs1encoders_wrap.c` and the `org.gs1.gs1encoders` classes. Left out: its Ant build,
    example app and tests.
  - `CHANGES`, `LICENSE`.
- **Build:** `pom.xml` compiles the C files and the binding's `gs1encoders_wrap.c` with the host's `cc` into
  `target/native/libgs1encoders.so`, the name the binding loads, in `process-classes`, and compiles the binding's
  classes with the server's. Flags: `-O2` with the engine's asserts on (no `-DNDEBUG`), as upstream builds, tests and
  fuzzes it; hardening (`-D_FORTIFY_SOURCE=2`, `-fstack-protector-strong`, full RELRO), hidden symbols but the API,
  stripped. The build then fails unless the library is x86-64 and needs no glibc newer than the production image's
  (`scripts/build/check-native-library.sh`). Tests and `spring-boot:run` find the library through
  `-Djava.library.path=target/native`, as `java -jar` outside the image must; the image through `/app/native`
  (`src/main/docker/jib`).
- **Updating:** replace the files from a newer tag, the same subset, in one commit that names the tag and commit, run the
  shared test vectors, and update the phone app's copy in step.
