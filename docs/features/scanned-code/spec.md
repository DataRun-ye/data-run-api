# Scanned-code field: design

Status: designed 2026-12-28; the server part is built (settings checked at publish, codes checked on upload behind
its switch, D10), the app part and the duplicate list are not. The owner accepted the direction on 2026-12-28 ("the direction match what i
want"), in reply to the decisions D1-D9 below as first presented, including D5 (cross-phone duplicates listed, uploads
never refused for them) and D9 (no per-net scanning at households now). The details under each decision are
engineering's working choices. Names in `code` that are not live in the code yet are working names, settled in
[CONTEXT.md](CONTEXT.md) before code.

Labels: **[S]** a source says it (in the research files), **[M]** measured, **[R]** reasoning.

Evidence: [GS1 practice](research/2026-12-28-gs1-barcode-practice.md),
[ITN campaign logistics](research/2026-12-28-itn-campaign-logistics.md),
[GS1 engine spike](research/2026-12-28-gs1-engine-ffi-spike.md),
[what the field does today](research/2026-12-28-current-state.md).

## The question

A team scans what it receives. What is a scan's value, how is it checked, how is it configured, and what does it give
the record? It was asked from practice first, and only then compared with today's code.

## What practice settles

1. **Each code names one physical thing.** A net is a trade item, GTIN + serial `(01)(21)`; a bale is a logistic unit,
   SSCC `(00)`. A record of such codes is a list of distinct identities, and a second read of the same identity is a
   duplicate, never another item [S: EPCIS; Odoo and D365 serial control; TraceNet]. A shop till is different: one
   code per product, so repeats are counted.
2. **The bale label is one data set on two symbols.** `(02)+(37)` is valid only with the `(00)` of the same unit [S;
   M: GS1 Syntax Dictionary `02 req=37`, `37 req=00+02`]. The content symbol repeats on every bale of a batch, so only
   the SSCC can catch a bale read twice. Both are read, merged into one label, and checked as a whole.
3. **Nets are counted; a bale is packaging.** `(37)` is the count as packed. An opened or short bale is counted and
   the difference shows [S: AMP "the unit is never the bale"; EPCIS disaggregation].
4. **Full GS1 checks, in order:** syntax and check digits, then associations per label, then the form's own rules
   [S: GS1 General Specifications §7.2-7.4]. Day `00` means the last day of the month [S].
5. **A damaged label is typed from its printed text** and parsed like a scan [S: GS1 "back-up key entry"].
6. **Duplicates are blocked campaign-wide, not per form** [S: Nigeria pilot code reuse; DIGIT duplicate block]. An
   offline phone can only check its own data; the server sees across phones [R].

## Decisions

| # | Decision | Options | Choice |
| --- | --- | --- | --- |
| D1 | The stored value | raw scan; normalized GS1 string; parsed parts only; an object | The label's normalized element string, elements sorted by AI so a scanned and a typed code are identical [M: spike], e.g. `(00)069733253918768274(02)06973325391877(10)YE522545(11)251200(37)50`. Lossless, standard, readable, re-checkable; scanner quirks (`]C1`, a leading GS) never reach the data. |
| D2 | Where the counted quantity lives | derived from the code each time; a number field in the row | A number field in the row, filled from the scan (`(37)` for a bale, 1 for a net), changed only for an opened or short bale. The label's count stays in the code, so a difference is visible. |
| D3 | How a scan fills other fields | nothing; a fixed quantity setting; a part-to-field map (Odoo, D365) | A part-to-field map, limited to what is needed now: the count, and how the code was entered. |
| D4 | Record scanned or typed | not recorded (DIGIT); recorded | Recorded, in a read-only field: typed codes are where reuse hides (Nigeria). |
| D5 | Duplicate scope | the record; the phone; the activity | The activity, per movement kind (a net received may later be returned). The phone blocks within the record and against its own records. Across phones, a server-side check lists duplicates for the operations room; the upload is never refused for it, since a refusal strands field work and V1 has no supervisor tool ([tracker item 32](https://github.com/DataRun-ye/datarun-work/issues/32), private). |
| D6 | What a field accepts | a free regex (DIGIT); an AI list (today); levels and products | Levels (bale, net) and an optional product list (GTINs), typed and checked when the form is published, sent to phones. Unknown AIs are refused with a reason. These replace the server's `ScannedCodeProperties`, `gs1Enabled` and the `BAR_CODE`/`GS1_DATAMATRIX` rendering, which no app reads [M]; `GS1_DATAMATRIX` is gone, and `BAR_CODE` stays readable, since three stored versions hold it [M]. |
| D7 | Parser | GS1 Syntax Engine through FFI; a Dart validator driven by GS1's dictionary; patch `gs1_barcode_parser` | The GS1 Syntax Engine (Apache-2.0): feasible by the spike (Linux run; Android arm64 and armv7 built, not yet run on a device; a Dart build hook compiles it). The Dart validator is the fallback (600-900 lines for these labels' subset). The patch is out: no check digits, no associations, the day-00 error [M]. **Server:** the same engine, release 1.4.1, through its own JNI binding, so both sides accept exactly the same element strings; DataRun's rules (normalized, one thing, levels, `gtins`) stay in Java on top. See [the server's engine](#the-servers-engine). |
| D8 | Camera | defaults (today); configured | Formats limited to what the field accepts (Code 128, DataMatrix); 1920×1080 analysis set explicitly; every code of a frame considered; no window a long code cannot fit inside; continuous scanning; torch. Settled by a bench on real labels and low-end phones. |
| D9 | Tracing to households | not now; a serial per net at hand-out | Not now (Nigeria: 74% of nets scanned, small hem labels, low light). V1 keeps the SSCC and batch at team receipt, and serials for loose nets. |
| D10 | When uploads start refusing codes | at deploy; behind an activation switch | Behind the switch `scanned-code-check` (`DATARUN_ACTIVATION_SCANNED_CODE_CHECK`), off unless set to true, as every switch is ([api-v2.md](../../agent-context/api-v2.md#activation-switches)). The check refuses the raw codes app 6.1.x stores (`RAW_SCAN`), since D1 stores normalized codes. The owner set no compatibility constraint for this redesign when the work began, so that break is allowed; the switch decides when it happens. Off, uploads keep scanned values as sent and no native code loads or runs: no engine, no startup self-check. Publishing checks the field's settings either way: none of its checks needs the engine. The switch goes on, on the owner's go, once the new app is out as a forced update and 6.1.x uploads that hold scanned codes have stopped arriving. A forced update does not empty a phone's unsent records, and a raw code still stored on a phone after the update is new to the server. The new app asks for that label to be scanned again before a record still being edited can be made final; a value that a record already sent holds is not judged, as the server does not judge it, unless the record's last send was refused with E4130: then every code it holds is judged until a send succeeds, since the server names only the first code it refuses, by field and row. A record already marked final under 6.1.x is sent as it is: with the switch on, the upload is refused with E4130, the field shows why, and the label is scanned again. The phone's check before sending is a convenience; the server's check decides. Exposure measured on 2026-12-29: two production forms have a scanned-code field, holding 3 submissions in all, the last on 2026-12-08. It is also the incident switch for the native path: set back to false, the container recreated, no native code runs. |

D10 came from the independent review of the server part, 2026-12-29 (its finding A). It is the coordinating agent's
decision, put to the owner for the go at release. What the owner set at the start, no compatibility constraint, is as the
coordinating agent recorded it.

## Engine wrapper rules (from the spike)

- A DataMatrix from ML Kit is passed as `]d2` + the raw value without its leading GS; the raw value as it comes is
  refused, and `setDataStr(raw)` silently returns no data. To be confirmed on a device.
- Each result is copied before the next call; the error is read first; options are set on every call; one engine
  instance per isolate; builds keep the engine's asserts on (no `-DNDEBUG`), as upstream builds, tests and fuzzes it.
- The engine keeps day `00` as text; showing it ("Dec 2025") and comparing dates are the app's job.
- A GS1-128 scan that lost a separator can merge `(10)` and `(21)` into one long lot. No parser catches it; the
  accepted levels do for nets (a net without `(21)` is refused).

## The server's engine

Decided 2026-12-29 after measuring (step 0 of the review's finding 2); the fallback, a Java validator driven by GS1's
dictionary, was not needed. Measured [M] on the build laptop (gcc 13.3, JDK 17.0.14) and in the production base image
(`eclipse-temurin:17-jre-focal`, Ubuntu 20.04, glibc 2.31, Java 17.0.15, uid 1000):

- **Binding:** the tag's `src/java` holds the JNI binding (`GS1Encoder`, 26 native methods, `AutoCloseable`, no
  finalizer) and its 19 tests; no Maven artifact exists, so it is vendored with the engine
  ([third_party/gs1-syntax-engine](../../../third_party/gs1-syntax-engine/README.md)), as the app vendors its copy.
- **Build:** one `cc` run over 47 C files, about 1.5 s and 52 MB, in `process-classes`, only when a source changed:
  a 298 KB stripped library, libc only, GLIBC_2.14 at most. The engine's asserts stay on (no `-DNDEBUG`), as upstream
  builds, tests and fuzzes it. The build fails unless it is x86-64 and needs no glibc newer than the image's 2.31
  (`scripts/build/check-native-library.sh`). The image carries it in `/app/native`. The host needs `cc`, `readelf`
  and the JDK's JNI headers.
- **Runs:** the upstream binding's 19 tests passed when measured, against a build with `-DNDEBUG`; the server's engine
  tests and the shared vectors pass against the build with asserts on. The laptop's library loads in the
  production image and reads the probe codes the same.
- **Speed:** a new engine per read about 9-15 µs, one reused about 1.2-1.5 µs: an engine per value costs nothing next
  to an upload.
- **Fault risk:** a native fault stops the whole server, and so does a failed assert, which aborts the process; with
  `restart: always` a poisoned upload sent again could stop it again. Switching the check off (D10) stops every native
  call: then no upload, and no start, runs the engine. The upstream AI-data fuzzer ran 120 s with ASan and UBSan, asserts on, over 16.9 million inputs:
  no fault. The wrapper (`Gs1SyntaxEngine`) keeps to what the native code needs: printable ASCII only (control
  characters, `|` and anything outside ASCII become `^`, one per UTF-16 unit, which the engine takes for its FNC1 and
  refuses in every AI's data, so the code is refused at that AI; not `#`, which CSET 39, (8010)'s, allows), never more
  than its 8191 characters, no element's data over 90 characters, never null, one engine per value on one thread,
  closed after, never called once closed. The server does not start when the library fails to load or reads a known
  code wrongly (`Gs1SyntaxEngineStartupCheck`: a net, an SSCC, a wrong check digit, a count without the AIs it
  requires, with requisites checked and not). A broken image fails its start rather than its uploads one by one;
  since a deploy replaces the container, the API is then down until the previous image is restored or the switch is set back to false.

The engine's messages are English and carry no code; `EngineRefusals` reads the problem from the message of the
vendored release, and the vectors test runs the engine alone on every vector. A linter rule outside the usual
problems (a country code that is none, for example) is `BAD_VALUE`.

## Settings on the field

Settled in [CONTEXT.md](CONTEXT.md#settings-on-the-field): `scan` with `accepts` (levels: logistic unit, trade item),
`levelLabels` (the app's word for each level, per locale; optional), `gtins` (was `products`; optional) and `fills`
(`count` to a whole-number field that is never negative; `entryMethod` to a Text field, or to a SelectOne whose options are coded `SCANNED` and
`TYPED`, so summaries can filter typed codes); and `expectedCount` (a number field outside every repeat, such as the
waybill's count, that the app's counter shows: «603 من 607»; optional, not checked on upload). `unique` (scope: the
activity, per movement kind) waits for the duplicate research.

`gtins` judge a code only by the GTIN it carries, `(01)` or `(02)`. A code with `(00)` alone, a bale typed by hand or
read without its content symbol, passes them; its level and its check digit still apply. Its count is not in the
code, since `(37)` is valid only with `(02)`: it comes from the row's count field.

## Outside now

No setting accepts a code that is not GS1 element strings, such as a QR code's plain text or an EAN-13 read as such,
nor a class code, a GTIN alone, which names a kind of thing rather than one thing: an upload refuses them
(`NOT_ELEMENT_STRINGS`, `NO_INSTANCE`), and so does the phone. When a form needs one, the exit is a level for it in
`accepts`, with its own checks and its own duplicate rule (class codes are counted, not deduplicated), not a looser
field.

## Outside V1

The two-sided hand-over (issue and confirmed receipt linked), goods in transit, the daily balance and counterparties as
parties belong to the core's movement model ([tracker item 23](https://github.com/DataRun-ye/datarun-work/issues/23),
private). V1 can carry a delivery-note number and the expected nets as plain header fields, so a record shows counted
against expected.

## Form configuration this implies

For the ITN receipt form, the next version (accepted on 2026-12-29, published with the release):

- the header holds the movement kind (receive or return), the delivery-note number and the expected nets, which
  `expectedCount` names;
- each row holds the code, the quantity (marked for the summary) and the entry method, a choice coded `SCANNED` or
  `TYPED`;
- the hand-picked unit and the row's kind go: the code says the unit, and the kind is in the header.

**Totals per movement kind.** With the kind in the header, a summary grouped by day alone adds received and returned
nets together. The summary already filters on a header choice (app 6.1.3), so per-kind totals by day need no new code.
A table of day × kind comes with the summary's grouping by several keys. That grouping is designed for a record's own
fields and its rows alike, and its record-field part ships in the app release after the continuous scan flow. No split
by a record's choice is added.

## Walk-through (invented values)

1. A team leader receives 12 bales and 7 loose nets on delivery note 0457, which states 607 nets. They open the form
   and enter receive, 0457 and 607.
2. They tap Scan, and the camera stays open. Bale 1's label, both symbols in view, gives one beep when the label is
   complete; the list under the camera shows "Bale …8274 · batch YE522545 · 50 nets", and the counter says 50.
3. Bale 1 again gives a different buzz: "Already in this receipt (row 1)". With only the content symbol in view,
   nothing is added, and a hint says "Show the whole label".
4. Each loose net's DataMatrix adds "Net …61AD7 · 1 net".
5. Bale 9 was opened and holds 46 nets: its row's quantity goes from 50 to 46, and the row still shows "label: 50".
6. A stained label: "Type the code", then `(00)069733253918768274` typed from the print; the check digit passes, and
   the row is marked typed.
7. Done: 603 counted against 607 expected.

Stored row: code `(00)…(02)06973325391877(10)YE522545(11)251200(37)50`, quantity 46, entry typed.

The screens above only illustrate what the data design allows. The screens themselves go through the design process in
the app's design issue before they are built.
