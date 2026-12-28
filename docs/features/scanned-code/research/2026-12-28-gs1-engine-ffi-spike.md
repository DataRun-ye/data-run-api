# Spike 05: GS1 Barcode Syntax Engine through dart:ffi

> **Origin:** a throwaway feasibility spike run by an agent on the development laptop; the probe code was not committed, every result below is copied from its output, 2026-12-28. Research is evidence, not authority ([AGENTS.md](../../../../AGENTS.md)); the design that uses it is [spec.md](../spec.md).

Date: 2026-12-28. Question: can a Flutter app (Android and Linux desktop) call GS1's
official Barcode Syntax Engine (C, Apache-2.0) through `dart:ffi` to parse and validate
GS1 scans? The other option is a Dart validator driven by GS1's dictionary file. This
note gives measurements only. It makes no decision.

Labels: **[M]** measured in this spike. **[S]** read in the engine's source or docs.
**[R]** reasoned, not run.

## Result in one paragraph

It works on Linux [M]. The engine built cleanly. A pure-Dart program with hand-written
bindings ran every test input below. A Dart build hook compiled the engine from source
and called it with `@Native` bindings, with no `.so` path in the code. The NDK built
both Android ABIs, and the arm64 build is 16 KB page-aligned [M]. Nothing has run on an
Android device or emulator; that part is reasoned. I found no hard blocker. There are
rules a wrapper must follow: copy every result out at once (one shared output buffer),
read errors before any other call, and give each isolate its own instance.

## 1. What was built

- Engine: `https://github.com/gs1/gs1-syntax-engine`, tag **1.4.1**, commit
  `ec595ff68364dd0056abd3b89d087ff5fbc9bf8e` (2026-05-28). It embeds Syntax
  Dictionary release 2026-01-27 [S]. Upstream `HEAD` (`495f1db`) is newer than the tag
  and was not used.
- The probe code and logs stayed in the local working folder and were not committed:
  - `engine/`: the clone. Linux build output is in `engine/src/c-lib/build/`.
  - `dart_probe/`: a pure-Dart program. `lib/gs1.dart` holds the bindings and a small
    wrapper. `bin/probe.dart` runs the inputs. `bin/extras.dart`, `dict.dart`,
    `locks.dart` and `ean.dart` hold the extra checks.
  - `hook_probe/`: a Dart package whose `hook/build.dart` compiles the engine with
    `native_toolchain_c`. `bin/main.dart` calls it through `@Native`.
  - `android-cmake/CMakeLists.txt`: the NDK cross-compile.
  - Outputs: `probe-linux-output.txt` (all inputs, verbatim), `probe-linux-extras.txt`,
    `probe-linux-dict.txt`, `probe-linux-locks.txt`, `probe-linux-ean.txt`,
    `hook-probe-output.txt`, `engine-make-test.log` and the build logs.
- Toolchain: gcc 13.3.0, Dart 3.12.2, Flutter 3.44.8, NDK 28.2.13676358, SDK
  cmake 3.22.1. Every build and run was capped with `systemd-run --user --scope -p
  MemoryMax=3G -p CPUQuota=300%` and run one at a time. Peak memory was 69 MB for a
  build and 184 MB for the hook run [M].

## 2. Build facts

| Target | How | Clean build time | `.so` size (stripped) | Warnings |
| --- | --- | --- | --- | --- |
| Linux x86_64 | engine `Makefile`, `make libshared`, gcc, `-Werror` and the engine's full warning set | 1.77 s wall with -j1; 0.74 s with -j3 | 281,392 B | 0 [M] |
| Android arm64-v8a | NDK toolchain + CMake/Ninja, `android-24`, Release, `-O2 -fvisibility=hidden` | 1.22 s with -j1 | 258,656 B | 2 [M] |
| Android armeabi-v7a | same | 1.21 s with -j1 | 160,320 B | 2 [M] |
| Linux x86_64 through a Dart build hook | `CBuilder.library` in `hook/build.dart`, run by `dart run` | 3.24 s wall for hook, compile and run together | 280,408 B | 0 [M] |

- The engine's own C unit tests pass: `make test` printed "SUCCESS: All unit tests have
  passed." for both suites, 96 tests [M].
- Both Android warnings are `-Wunused-but-set-variable` (`gs1encoders.c:492 len` and
  `dl.c:1087 more2`) [M]. They are probably variables used only in `assert()`, which a
  Release build removes with `NDEBUG` [R]. They are harmless.
- Every build exports the same 35 `gs1_encoder_*` symbols. Each Android build needs
  only `libc.so` [M].
- 16 KB pages: the arm64 LOAD segments are aligned `0x4000` (16 KB). armv7 is `0x1000`,
  and the 16 KB rule applies only to 64-bit [M]. This meets Google Play's 16 KB
  page-size requirement for arm64 [R: requirement known, not re-checked today].
- The table of all GS1 AIs is compiled into the `.so`, so the app ships no extra file
  [S]. A newer dictionary file can also be loaded at run time through
  `gs1_encoder_init_ex` options. This worked with the repo's dictionary file. A missing
  file gave `status=-3 msg=Cannot read file …` [M].

## 3. Inputs and verbatim results

Each input went through `gs1_encoder_setScanData` (scans) or `gs1_encoder_setAIdataStr`
(bracketed text). Each result then went through `getHRI`, `getAIdataStr` and `getDLuri`.
`{GS}` is byte 0x1D. The results below are copied verbatim from the probe's output [M].

**Net, DataMatrix with symbology id:** `]d201069733253918771125120010YE522545{GS}21032561AD7`

```text
ok: true  sym: DM
AI str: (01)06973325391877(11)251200(10)YE522545(21)032561AD7
HRI:    (01) 06973325391877 | (11) 251200 | (10) YE522545 | (21) 032561AD7
DL URI: https://id.gs1.org/01/06973325391877/10/YE522545/21/032561AD7?11=251200
```

**Net as ML Kit returns DataMatrix:** `{GS}01069733253918771125120010YE522545{GS}21032561AD7`

```text
2a  as-is to setScanData                    -> ok: false  error: Missing symbology identifier
2b  "]d2" + raw (leading GS kept)           -> ok: false  error: No known AI is a prefix of: ^010...
2c  "]d2" + raw without its leading GS      -> ok: true   AI str: (01)06973325391877(11)251200(10)YE522545(21)032561AD7
2d  setDataStr("^" + rest, each GS -> "^")  -> ok: true   same AI str as 2c
2e  as-is to setDataStr                     -> ok: true   AI str: null   (accepted as plain text, not GS1: a silent trap)
```

**Bale content, GS1-128:** `]C102069733253918771125120010YE522545{GS}3750`

```text
requisite check on:  ok: false  error: Required AIs for AI (37) are not satisfied: 00
requisite check off: ok: true   AI str: (02)06973325391877(11)251200(10)YE522545(37)50   DL URI: null
```

**Bale SSCC, GS1-128:** `]C100069733253918768274`

```text
ok: true  sym: GS1_128_CCA
AI str: (00)069733253918768274
DL URI: https://id.gs1.org/00/069733253918768274
```

**Bale label merged into one message (bracketed):**
`(00)069733253918768274(02)06973325391877(37)50(10)YE522545(11)251200`

```text
ok: true (requisite on)
AI str: (00)069733253918768274(02)06973325391877(37)50(10)YE522545(11)251200
HRI:    (00) 069733253918768274 | (02) 06973325391877 | (37) 50 | (10) YE522545 | (11) 251200
DL URI: https://id.gs1.org/00/069733253918768274?02=06973325391877&11=251200&37=50&10=YE522545
```

**Content symbol alone, requisite check on, then off:**
`(02)06973325391877(11)251200(10)YE522545(37)50`

```text
on:  ok: false  error: Required AIs for AI (37) are not satisfied: 00
off: ok: true   AI str: (02)06973325391877(11)251200(10)YE522545(37)50
```

As expected, the check fails without (00). The dictionary gives (37) two rules,
`req=00 req=02,8026`, and (02) has `req=37` [S]. The switch is
`gs1_encoder_setValidationEnabled(ctx, gs1_encoder_vREQUISITE_AIS, false)`. The header
says the switch covers only `setAIdataStr`/`setDataStr`, but it also changes
`setScanData` results (6c and 6d) [M].

**Typed bracketed net:** `(01)06973325391877(21)032561AD7(10)YE522545(11)251200`

```text
ok: true
AI str: (01)06973325391877(21)032561AD7(10)YE522545(11)251200
DL URI: https://id.gs1.org/01/06973325391877/10/YE522545/21/032561AD7?11=251200
```

**Invalid inputs:**

```text
GTIN wrong check digit (bracketed)  error: AI (01): The numeric check digit is incorrect.   markup: (01)0697332539187|8|
GTIN wrong check digit (]d2 scan)   same error and markup
SSCC wrong check digit (]C1 scan)   error: AI (00): The numeric check digit is incorrect.   markup: (00)06973325391876827|5|
month 13 in (11)                    error: AI (11): The date contains an illegal month of the year.   markup: (11)25|13|00
(01) with (37)                      error: It is invalid to pair AI (01) with AI (37)
(01) with (37), (00) present        error: It is invalid to pair AI (01) with AI (37)
unknown AI (89)                     error: Unrecognised AI: 89
unknown AI (89), permitUnknownAIs   ok: true  AI str: (01)06973325391877(89)123
```

Only two checks can be switched off: the requisite check and `UNKNOWN_AI_NOT_DL_ATTR`.
Switching off MUTEX_AIS, REPEATED_AIS or DIGSIG_SERIAL_KEY returns "This validation
cannot be amended" [M].

**Other carriers a phone may meet [M]:**

- EAN-13 `]E06973325391877`: ok. `getDataStr` gives `6973325391877` and `getAIdataStr`
  gives null. The engine does not turn an EAN-13 into (01), so the app must pad it to
  14 digits itself [R].
- A wrong EAN-13 check digit fails with "Primary message check digit is incorrect".
- A DataMatrix holding a Digital Link URI (`]d1https://id.gs1.org/01/…`) parses to the
  same AIs as the net.
- Non-GS1 DataMatrix text (`]d1HELLO-123`): ok, but `getAIdataStr` gives null.
- A GS1-128 scan whose GS after (10) was lost, `]C1…10YE52254521032561AD7`, is
  **accepted** as `(10)YE52254521032561AD7`. The dropped separator cannot be detected
  while the merged text still fits the 20-character lot field [M]. This is a property
  of the GS1 format, not an engine bug [R].

**Speed [M]:** a full parse plus HRI, AI string and DL URI took about 2.1 µs on this
laptop (20,000 runs under the Dart JIT). Four isolates, each with its own instance, ran
20,000 parses each at the same time with 0 wrong results.

## 4. Day 00 in (11)251200

The engine accepts it and changes nothing [M]. The `yymmd0` linter (used by (11), (13),
(15), (16), (17) and others) allows `YYMM00` to mean "day not given" [S]. The value
stays `251200` in the AI string, the HRI and the DL URI (`?11=251200`). The engine never
turns it into a calendar date. Month 00 fails, and so do day 32, 29 Feb 2025 and 31 Nov.
29 Feb 2024 passes [M]. Turning the date into something to show or compare is the app's
job [R]. The engine fixes the century guess at `CURRENT_YEAR 21`. It uses that guess
only to check leap years [S].

## 5. How ML Kit-style DataMatrix must be prepared

Measured with the engine (2a–2e). ML Kit's own output was **not** measured; it comes
from GS1's Android example, `src/android/.../GS1BarcodeImageAnalyzer.kt` [S].

- DataMatrix whose raw value starts with GS (FNC1 in first position): send
  `"]d2" + raw.substring(1)`. Do not keep the leading GS, because 2b fails. Keep the GS
  bytes inside the message as they are.
- DataMatrix that starts with `http://` or `https://`: send `"]d1" + raw` (GS1 Digital
  Link).
- Any other DataMatrix is not GS1. With `]d1` the engine accepts it as plain text and
  gives no AI data.
- Never pass a raw value to `setDataStr`. It "succeeds" with no AI data (2e).
- Other formats in GS1's example: Code 128 is already returned with `]C1` (pass it
  through; without `]C1` it is not GS1). EAN-13 and UPC get `]E0`, and EAN-8 gets
  `]E4`. QR gets `]Q1` for URLs, otherwise `]Q3`, which GS1's own comment calls a guess
  [S].
- This is about 20 lines of Dart keyed on mobile_scanner's `format` and `rawValue` [R].

## 6. Normalised form to store

Bracketed AI strings keep the input order. The net scanned (1) and the net typed (7)
give different strings for the same item [M]. The DL URI makes the path for the net the
same in all four orders tried. For the bale, the order of the query parameters still
changed with the input order: the third order gave `?11=…&02=…&10=…&37=…` [M, extras E1].

So neither engine output is order-free. A stable form is the bracketed string with the
elements sorted by AI, built in Dart from the copied HRI list. AIs are prefix-free, so a
plain text sort is safe [R]. The form I would store for each valid input:

| Input | Stored form (bracketed, sorted by AI) |
| --- | --- |
| Net, scanned (1, 2c, 2d) and typed (7) | `(01)06973325391877(10)YE522545(11)251200(21)032561AD7` |
| Bale SSCC (4) | `(00)069733253918768274` |
| Bale label merged (5) | `(00)069733253918768274(02)06973325391877(10)YE522545(11)251200(37)50` |
| Content symbol alone, requisite off (6b, 6c) | `(02)06973325391877(10)YE522545(11)251200(37)50` |

## 7. What a Flutter plugin would need

- **C functions:** the probe binds 18. A scan field needs about 10 [R]: `init_ex`,
  `free`, `setScanData`, `setAIdataStr`, `getErrMsg`, `getErrMarkup`, `getHRI`,
  `getAIdataStr`, `setValidationEnabled`, and `getDLuri` if wanted. `getVersion` helps
  diagnostics.
- **Dart binding code [M]:** `dart_probe/lib/gs1.dart` has 216 lines (184 without
  blanks and comments). About half is bindings (one struct and 18 lookups) and half is
  the wrapper (copy-out, `NativeFinalizer`, result class). With `@Native` annotations,
  as in `hook_probe/bin/main.dart`, each function is one declaration of about 3 lines.
  `ffigen` was not tried.
- **Build files, path A: Dart build hooks.** This is what Flutter 3.44's `package_ffi`
  template uses. Native assets are on by default on stable (`features.dart`:
  `stable: enabledByDefault: true`) [M]. It needs `pubspec.yaml`, `hook/build.dart`
  (39 lines), and the vendored engine sources: 5 core `.c` files, the dictionary loader,
  40 `lint_*.c` files, the headers and `aitable.inc`. It needs no `android/` or `linux/`
  folder. This worked on the Linux host with `dart run` [M]. Running it for Android
  inside `flutter build apk` is **not measured**; `CBuilder` gets the NDK from Flutter
  [R].
- **Build files, path B: the older `plugin_ffi` template.** It needs
  `android/build.gradle` (`externalNativeBuild` pointing at `src/CMakeLists.txt`),
  `src/CMakeLists.txt`, `linux/CMakeLists.txt`, and `ffiPlugin: true` in the pubspec
  [S: template files]. `android-cmake/CMakeLists.txt` (25 lines) is in effect the
  `src/CMakeLists.txt`, and it built both ABIs [M].
- **App size:** about +259 KB (arm64) and +160 KB (armv7) of uncompressed `.so` per
  ABI [M].

## 8. Blockers and rules for a wrapper

None of these blocks the work. Each one is a rule the wrapper must follow.

- **Licence:** Apache-2.0, and the repo has no NOTICE file [M]. Ship the licence text
  and keep the copyright headers. The dictionary carries BWIPP, Zint and GS1 copyright
  under the same licence [S]. Flutter's licence page picks up the LICENSE files of
  packages [R].
- **Threading:** the header says the engine is thread-safe when each thread has its own
  instance and uses no globals [S]. Four isolates with separate instances gave no wrong
  results [M]. Never share one instance between isolates. A parse takes about 2 µs, so
  it can run on the UI isolate [M/R].
- **Memory ownership:** `getAIdataStr`, `getHRI`, `getDLuri` and
  `getDLignoredQueryParams` all write into one buffer per instance, `ctx->outStr` [S].
  A pointer taken from `getAIdataStr` read back as a DL URI after the next call [M, E3].
  **Copy each result into Dart before the next engine call, getters included.** HRI
  strings die when `getAIdataStr` is called.
- **Error messages:** a later getter clears them. A failed EAN-13 showed "Primary message
  check digit is incorrect" when read at once, and an empty string after
  `getDataStr`/`getAIdataStr` [M]. **Read the error and the markup first.**
- **Inputs and the context:** Dart allocates and frees the input strings. The context
  must be released with `gs1_encoder_free`. `NativeFinalizer` attaches without trouble;
  I did not watch it fire under GC [M/R].
- **State kept per instance:** the symbology, the validation switches,
  `permitUnknownAIs` and `includeDataTitles` all carry over between calls. For example,
  `setAIdataStr` results showed the symbology of an earlier scan, and the requisite
  switch carried from 6b into 6c [M]. Set every option on each call, or keep one
  instance per configuration.
- **`assert()`:** the Makefile build keeps asserts live, so a broken internal check
  would abort the app. Build release code with `-DNDEBUG`, as the CMake Release build
  does [S/R].
- **Data titles:** with `setIncludeDataTitlesInHRI`, HRI reads like `SSCC (00) … |
  CONTENT (02) … | COUNT (37) 50 | BATCH/LOT (10) … | PROD DATE (11) …`. These are
  English upper-case labels from GS1 that the UI could use [M].
- **Not measured:** a run on an Android device or emulator, and `flutter build` with the
  hook for Android. The NDK `.so` built but never ran.

## 9. Fallback: a Dart validator driven by the dictionary (estimate, nothing built)

These counts come from parsing `gs1-syntax-dictionary.txt` (release 2026-01-27,
224 entries, 60 of them AI ranges) [M, counted with a script]:

- **Character-set types:** 4. N (numeric) appears in 166 components, X (CSET 82) in
  115, Y (CSET 39) in 1 and Z (CSET 64) in 1. Each type has fixed and variable length
  forms, and some components are optional (`[...]`).
- **Linters named in the dictionary:** 34. They are couponcode, couponposoffer, csum,
  csumalpha, gcppos1, gcppos2, hasnondigit, hh, hhmi, hyphen, iban, importeridx, iso3166,
  iso3166999, iso3166alpha2, iso4217, iso5218, latitude, longitude, mediatype, mi,
  nonzero, nozeroprefix, packagetype, pcenc, pieceoftotal, posinseqslash, ss, winding,
  yesno, yymmd0, yymmdd, yyyymmdd and zero. Four more check character sets for the
  types (csetnumeric, cset82, cset39, cset64). The engine has 40 `lint_*.c` files in
  total (one is a stub file; `yyyymmd0` is unused) [M].
- **Attribute rules:** `req` (198 uses: comma means OR, `+` means AND, `n` is a
  wildcard, and two `req` keys must both hold), `ex` (84 uses, wildcards too) and
  `dlpkey` (16 uses, Digital Link only). Two flags: `*` (fixed length, no FNC1
  separator, 72 entries) and `?` (allowed as a Digital Link attribute, 208 entries).
  There are also rules held in engine code rather than in the dictionary: a repeated AI
  must keep the same value, and the digital-signature serial rule [S].
- **What the four labels use:** N18, N14, N6 and N..8; X..20. The linters csum,
  gcppos2 (which calls gcppos1), yymmd0, csetnumeric and cset82. The rules `req`
  (including the double rule on (37)) and `ex` (`01` excludes `37`; `02` excludes
  `01,03`). The `*` flag for splitting scans without separators. `dlpkey` only if DL
  URIs are wanted. gcppos2 without a lookup table only checks that the first 4 digits
  after position 1 are digits [S].
- **Size of the C code a Dart port would replace** (non-test lines, without blanks or
  comments) [M]: AI handling `ai.c` 580, scan data and symbology ids `scandata.c` 365,
  dictionary parsing `syn.c` 342, Digital Link `dl.c` 750 (optional), all linters
  1,886. The linters the labels need: csum 42, gcppos1 42, gcppos2 25, yymmd0 49,
  csetnumeric 18, cset82 27.
- **Estimate [R]:** a Dart port limited to the label subset (bracketed and scan-data
  parsing, the 5 linters, req/ex, the fixed-length table) is about 600 to 900 lines plus
  tests. Full dictionary coverage without Digital Link is about 2,500 to 3,500 lines.
  GS1's C unit tests would have to be ported to claim the same behaviour: grep finds
  610 test lines in `ai.c`, `scandata.c`, `syn.c` and `dl.c` [M]. Each new dictionary release would
  have to be checked again for new linters.
