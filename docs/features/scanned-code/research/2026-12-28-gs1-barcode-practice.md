# GS1 barcodes in a mobile scan field: established practice

> **Origin:** web research by an agent that did not read DataRun code on purpose; its key GS1 rules were checked against the GS1 Barcode Syntax Dictionary and the library sources, 2026-12-28. Research is evidence, not authority ([AGENTS.md](../../../../AGENTS.md)); the design that uses it is [spec.md](../spec.md).

Research, 2026-12-28. Written without reading DataRun code, on purpose.
Labels: **S** = a source says it (link given). **I** = my inference.
Main sources: [GS1 General Specifications 26.0, Jan 2026](https://ref.gs1.org/standards/genspecs/) ("GenSpecs"), the [GS1 Barcode Syntax Dictionary](https://github.com/gs1/gs1-syntax-dictionary/blob/main/gs1-syntax-dictionary.txt) and [Syntax Engine](https://github.com/gs1/gs1-syntax-engine), and the [TraceNet LLIN specification v2.0, 2024](https://ghsupplychain.org/sites/default/files/2025-01/TraceNet_Jan25.pdf). TraceNet is the GS1 profile for bed nets, set by PMI and the Global Fund with manufacturers.

## 0. The two labels, decoded

- **Net (GS1 DataMatrix):** `(01)06973325391877(11)251200(10)YE522545(21)032561AD7`. Both check digits are valid (I, computed). (11) `251200` means **31 Dec 2025**: day `00` means "last day of the month" (S, GenSpecs §3.4.2).
- **Bale (two GS1-128 symbols):** `(02)06973325391877(11)251200(10)YE522545(37)50` and `(00)069733253918768274`. This is the bale label TraceNet recommends: (00), (02), (37), (10), (11) (S, TraceNet §3.3).
- TraceNet says the net is a trade item and the bale is a logistic unit holding "a variable number of trade item units". Every net has a random serial, and GTIN+serial stays unique for at least 5 years. An SSCC is not reused for at least 1 year (S, TraceNet §1.2, §3.1, §3.3).

## 1. What a reading is made of, and what to store

### Facts

- A scan transmits a "full string": a symbology identifier followed by element strings (S, GenSpecs §7.7). The GS1 identifiers are `]C1` GS1-128, `]e0` DataBar/Composite, `]d2` DataMatrix, `]Q3` QR, `]J1` DotCode (S, §7.8).
- Inside the symbol, FNC1 separates variable-length fields. The decoded separator "is always" `<GS>` (0x1D), and some systems turn it into something else (S, §7.8.4).
- HRI (the text printed under the code) puts AIs in parentheses and leaves out separators. Spaces may be added "to ease manual data input" (S, §4.14).
- **ML Kit quirks.** GS1's own [Android ML Kit example](https://github.com/gs1/gs1-syntax-engine/blob/main/src/android/app/src/main/java/org/gs1/gs1encodersapp/GS1BarcodeImageAnalyzer.kt) comments that ML Kit returns GS1-128 with `]C1`, DataMatrix with no identifier but a leading GS, and QR with no GS1 marker at all. The example rebuilds `]d2`/`]Q3` before parsing (S). ML Kit's `rawValue` exists only for UTF-8 data; otherwise use raw bytes (S, [ML Kit iOS ref](https://developers.google.com/ml-kit/reference/ios/mlkitbarcodescanning/api/reference/Classes/MLKBarcode)).
- **Equivalent forms.** There are four forms of the same data: bracketed `(01)…(21)…`; unbracketed, where `^` stands for FNC1; scan data such as `]d2…`; and a GS1 Digital Link URI. The Syntax Engine reads any of them and outputs the others plus HRI (S, [engine header](https://github.com/gs1/gs1-syntax-engine/blob/main/src/c-lib/gs1encoders.h)). The canonical Digital Link uses `https://id.gs1.org`, 14-digit GTINs and sorted query keys (S, [DL URI syntax](https://ref.gs1.org/standards/digital-link/uri-syntax/)). The net becomes `https://id.gs1.org/01/06973325391877/10/YE522545/21/032561AD7?11=251200` (I, built from the dictionary's `dlpkey` rules).

### What mature systems store

- D365 sends the scanned text to the server, parses it there and writes AI values into fields (S, [D365 GS1](https://learn.microsoft.com/en-us/dynamics365/supply-chain/warehousing/gs1-barcodes)).
- Odoo maps AIs to fields: (00) package, (01)/(02) product/packaging, (10) lot, (21) serial, (37) quantity for (02) containers (S, [Odoo nomenclature](https://www.odoo.com/documentation/18.0/applications/inventory_and_mrp/barcode/operations/gs1_nomenclature.html)).
- SAP EWM decodes and then splits into fields. Its barcode field holds 64 characters (S, [SAP blog](https://community.sap.com/t5/supply-chain-management-blog-posts-by-members/decode-ean-128-barcode-with-more-than-64-char-in-ewm/ba-p/13494759)).
- EPCIS records identities as EPC URNs or Digital Link URIs (S, [EPCIS 2.0](https://ref.gs1.org/standards/epcis/) §7.3.3).

### Options

| Store | Cost | Who |
| --- | --- | --- |
| Parsed fields only | Hard to re-parse after a rule fix; raw evidence is lost | Odoo, D365, SAP |
| Raw only | Every reader must parse; GS and ML Kit quirks leak into data | rare |
| Normalized bracketed string + parsed AIs + derived identity key, raw kept for diagnosis | More columns; lossless; rules can be re-run | I: fits audit and later tracing |

## 2. Validation layers

1. **Syntax.** GS1 orders the checks: system consistency first (§7.3), then user requirements (§7.4) (S). Check digits inside element strings "SHALL be verified separately" by the application, not by the reader (S, §7.2.7). Dictionary entries (S): `00 N18,csum`; `01 N14,csum ex=255,37`; `02 N14,csum ex=01,03 req=37`; `10 X..20`; `11 N6,yymmd0`; `21 X..20 req=01,03,8006`; `37 N..8 req=00+02,00+8026`.
2. **Dates.** Day `00` is valid for (11)/(13)/(15)/(16)/(17). From 2025, "regulated healthcare products" must not use it (S, §3.4.2). TraceNet still allows `00` for nets (S, §1.1.1). Two-digit years use a window of 49 years back and 50 years forward (S).
3. **Associations.** They are judged per physical item, across all its barcodes (S, dictionary header; GenSpecs §4.13.2). (02)+(37) without (00) is listed as an invalid message (S, Table 7-2). So the bale's content barcode, checked alone, fails the mandatory-association check (I).
4. **Business rules.** Each user community defines these, after system checks (S, §7.4). A system may process only an internal table of wanted AIs and prefixes (S, §7.2.3, §7.2.5). Examples: accepted GTINs, accepted levels.
5. **Uniqueness.** GTIN+serial and SSCC are unique (S, TraceNet).

**Device or server.** D365 parses on the server. Scandit and DIGIT HCM validate on the device. I: run syntax, check digits, associations and form rules on the device, for instant offline feedback. Run uniqueness on the device within a record and within that device's data. Let the server decide uniqueness across devices, and re-validate everything there.

## 3. Packaging hierarchy and counting

- (02) is allowed only if the logistic unit "is not itself a trade item" and all its contents share one GTIN. It "must be processed together with" (37) on the same unit (S, §3.3.3). (37) is the count of trade items in the unit (S, §3.6.5).
- **SAP EWM receipt** (S, [SAP Help](https://help.sap.com/saphelp_ewm2007/helpdata/en/46/c33fb482641824e10000000a1553f6/content.htm)): if an advance shipping notice exists, scan the SSCC and the system shows the contents. If not, scan GTIN, batch, date and packed quantity, and the system creates the unit. The exceptions are "HU missing" and "HU belongs to another delivery".
- TraceNet asks for SSCC and GTIN on packing lists and shipping notices. Net-to-bale aggregation "may be requested", so it is optional (S, §1.2, §4.2).

| Count by | Needs | Weakness |
| --- | --- | --- |
| A. SSCC, then look up contents | Despatch data or aggregation | No data in the field, so nothing to look up |
| B. SSCC + content barcode, quantity from (37) | Both symbols read | (37) is the count as packed |
| C. Each item | One scan per net | 50× the effort per bale |

- **Double counting.** TraceNet recommends two barcodes per bale (S, §3.3). DIGIT HCM asks for codes on "at least two sides" (S, [HCM review](https://content.gitbook.com/content/Jm1pmdL9C5AbVMS9YVqI/blobs/036DcZZbXTtJgheZRpyj/HCM%20DPAC%20August%202024%20.pdf)). One bale can therefore be read twice. Only the SSCC tells the two reads are the same bale (I).
- **Opened units.** I found no GS1 clause saying what (37) means after a unit is opened (I). EPCIS models opening as an aggregation `DELETE` (disaggregation) (S, EPCIS §7.4.3). I: on an opened bale, count by item scans or a typed quantity. Never add (37) and the item scans together.

## 4. Typed entry

- HRI is the "back-up key entry" (S, §6.6.4.1.2).
- Parsers that accept typed bracketed text: the Syntax Engine (a `(` inside a value is escaped as `\(`) and Scandit's parser (`allowHumanReadableCodes`) (S). GS1's example app accepts 8/12/13/14 plain digits as a GTIN once the check digit passes (S, [MainActivity](https://github.com/gs1/gs1-syntax-engine/blob/main/src/android/app/src/main/java/org/gs1/gs1encodersapp/MainActivity.kt)).
- Scandit SparkScan can OCR the printed text of damaged barcodes (S, [SparkScan](https://docs.scandit.com/sdks/ios/sparkscan/intro/)). DIGIT HCM accepts a manual code but its code comment says it is "not stored" (S, [scanner.dart](https://github.com/egovernments/health-campaign-field-worker-app/blob/master/packages/digit_scanner/lib/blocs/scanner.dart)).
- Options: one free-text box parsed by the same pipeline as a scan; one box per AI; OCR of the HRI.
- I: record whether each value was scanned or typed. Check digits catch typos in GTIN and SSCC, but (21) has no check digit, so a mistyped serial is only caught against a list.

## 5. Configuration in mature products

- **D365** (S): you set the GS1 prefixes (`]C1`, `]d2`, `]Q3`) and the character that replaces GS. You load a standard AI table and choose an unknown-AI policy (error or skip). A generic AI-to-field map applies everywhere; a per-menu-item policy fills several fields from one scan, with "auto submit".
- **Odoo** (S): nomenclature rules carry a name, type, sequence/priority and regex. Every AI in a barcode needs a rule. Its usage example pairs (01) with (30) on a GTIN that starts with 2. GS1 Table 7-2 says (30) is invalid with a fixed-measure GTIN (I). So vendor docs are not authority on GS1 rules.
- **SAP EWM** (S): a barcode specification in Customizing, and a decode function on the RF screens.
- **Zebra** (S): DataWedge passes `label_type` (symbology) and raw `decode_data` bytes ([Intent output](https://techdocs.zebra.com/datawedge/latest/guide/output/intent/)). Label Parse+ parses multi-barcode GS1 labels on the scanner itself.
- **Scandit** (S): `strictMode` aborts on the first error; when off, each field reports its issues. The SparkScan feedback callback returns success or error per code, using rules the app defines. MatrixScan Count takes an expected list, shows progress, and flags codes not on the list ([MatrixScan Count](https://docs.scandit.com/sdks/ios/matrixscan-count/advanced/)).
- **DIGIT HCM** (S, [scanner_utils.dart](https://github.com/egovernments/health-campaign-field-worker-app/blob/master/packages/digit_scanner/lib/utils/scanner_utils.dart)): the closest match to this case (Flutter, ML Kit, `gs1_barcode_parser`, bed-net campaigns in Mozambique and Liberia). It configures GS1 or QR, a regex, a maximum quantity, and a duplicate-check hook. Duplicates are found by comparing all AIs, not an identity key.

## 6. Scanning UX for counting

- SparkScan is built to "scan one barcode at a time, many times in a row" (S). An error shows a message and pauses for a timeout. A reject with delay 0 keeps scanning. Wrong codes and duplicates can get different errors. The duplicate filter is time-based, 1.5 s by default in manual mode ([advanced](https://docs.scandit.com/sdks/ios/sparkscan/advanced/), [settings](https://docs.scandit.com/data-capture-sdk/dotnet.ios/barcode-capture/api/spark-scan-settings.html)) (S).
- Scandit Label Capture plays success for every frame, even while a label is incomplete. Its docs advise giving feedback only once the label is complete (S, [Label Capture](https://docs.scandit.com/sdks/ios/label-capture/get-started/)). Sound does not play on muted devices (S, [Feedback](https://docs.scandit.com/data-capture-sdk/ios/core/api/feedback.html)).
- Nigeria ITN pilot: operators reused net barcodes to get past scanning difficulties, which showed the need to flag nets already scanned. 8×8 mm codes and low light hurt phone cameras (S, [GS1 case study](https://mocdn.gs1.org/system/files/gs1-healthcare-cases_studies_2024_nigeria_final_with_video_2711.pdf)). DIGIT HCM: train on real bales, scan received bales only, plan for battery drain (S).
- Undo: I found no primary source. I: show a visible list of accepted items with remove; reject before accepting instead of correcting after.

## 7. Parsers

| Library | Validates | Misses |
| --- | --- | --- |
| [GS1 Syntax Engine](https://github.com/gs1/gs1-syntax-engine) 1.4.1 (May 2026), Apache-2.0. C core; Java/Kotlin (Android), Swift, C#, JS/WASM; no Dart | Full dictionary, linters, check digits, mutually exclusive, required and repeated AIs, Digital Link. Requisite checks can be turned off | Flutter needs FFI or a platform channel (I) |
| [gs1_barcode_parser](https://pub.dev/packages/gs1_barcode_parser) 1.1.2 (May 2025) | Regex per AI; strips a leading GS; knows `]C1 ]d2 ]e0 ]Q3` | **No check digits. No associations.** A repeated AI keeps the first value silently. Allows empty variable fields. Year pivot fixed at 50. **Day 00 is wrong: `251200` → 2025-11-30** (I: read the [source](https://github.com/mobui/gs1_barcode_parser/blob/master/lib/src/element_parser.dart), confirmed by running Dart `DateTime(2025,12,0)`). Month 13 rolls into the next year |
| [Scandit parser](https://docs.scandit.com/data-capture-sdk/ios/parser/gs1ai.html) (commercial) | Check digits, per-field issues, AI version 20.0 | Licence cost |

Options (I): bind the C engine through FFI; write a Dart validator driven by the Apache-licensed dictionary file; or wrap and fix `gs1_barcode_parser`.

## 8. Class level vs instance level

- **Names.** EPCIS separates instance-level identifiers (EPCs: SGTIN = GTIN+serial, SSCC) from class-level ones (EPC Class: a GTIN, or GTIN+lot, as defined in CBV §8.3). An event lists instances in `epcList` and classes as `quantityList` (class + quantity) (S, EPCIS §7.3.3, §7.4). A shop till counts repeats of one class. Every net and bale scan here names one object (I).
- **What a record holds** (I):
  - instance codes → a list of distinct identities; quantity = how many distinct identities;
  - class codes → product (+ lot) and a quantity;
  - logistic unit → its SSCC, plus contents from (37) or from aggregation data.
- **A second scan of the same identity is a duplicate, not another item.** Odoo turns this on per product ("By Unique Serial Number") and per operation type ("Create New" on receipts, "Use Existing" on deliveries). It expects "one product per serial number" (S, [Odoo serials](https://www.odoo.com/documentation/18.0/applications/inventory_and_mrp/inventory/product_management/product_tracking/serial_numbers.html)). D365 "serial number control" asks for one serial per item shipped and blocks posting extras (S, [D365 serialized items](https://learn.microsoft.com/en-us/dynamics365/supply-chain/sales-marketing/register-serial-numbers-sales-process)). The scope of uniqueness must be chosen: within a record, within an activity step, or across devices. Offline phones can only check their own data; the server settles conflicts (I).
- **Aggregation** records parent-child links (which serials sit in which SSCC): `AggregationEvent` with ADD, OBSERVE and DELETE (S, EPCIS §7.4.3). It comes from the manufacturer's packing data. TraceNet makes it optional (S). With it, a team can receive by scanning the bale and still know which nets went where (I).
- **One field for both levels** (I): set the level per GTIN in configuration (the Odoo way), or infer it from the scan, since (21) or (00) means an instance and (01) alone means a class. Uniqueness and quantity then follow from the level.
- **Market tracing.** The Nigeria pilot paired each net's serial with a household ID at handover (S). Tracing a market net back to a distribution record needs the net's GTIN+serial captured at that last step (I). Bale SSCC plus aggregation only places the bale, and only where packing data exists. Batch alone points to many places.

## 9. Reading reliably; a label with two barcodes

- **Which barcode does what.** The SSCC is the bale's identity and the only key that removes duplicate reads. The content barcode says what and how many. GS1 requires (02) with (00) and (37) on the same unit (S), and SAP's no-notice receipt reads both (S). Every full bale of one batch carries the same content barcode. So that code alone cannot tell two bales apart: it either rejects a real second bale or counts one bale twice (I). Options: (a) read both and merge into one unit (ML Kit returns every barcode in a frame; Scandit Label Capture models a label as required fields) (I/S); (b) SSCC only, plus a contents lookup; (c) content only (I: unsafe).
- **Picking the intended code** (S unless marked):
  - restrict formats; ML Kit says this speeds detection ([ML Kit Android](https://developers.google.com/ml-kit/vision/barcode-scanning/android));
  - filter by required AIs (I);
  - use a scan window;
  - use an aimer or tap-to-select (SparkScan, Scandit Barcode Selection);
  - read all and merge.

  In mobile_scanner on Android the scan window does not crop: the whole frame is decoded, and a code is kept only if **all its corner points** fall inside the window ([MobileScanner.kt](https://github.com/juliansteenbakker/mobile_scanner/blob/master/android/src/main/kotlin/dev/steenbakker/mobile_scanner/MobileScanner.kt)). A window narrower than a long GS1-128 code drops that code.
- **Why tilting helped.**
  - Glare: a specular reflection "can blind" the reader, so tilt slightly (S, [Zebra](https://docs.zebra.com/us/en/tablets/l10-series/l10-enterprise-tablet-product-reference-guide/data-capture/scanning-considerations/angle.html)).
  - Resolution: ML Kit needs at least 2 px per module and recommends 1280×720 or 1920×1080 (S). The SSCC symbol is about 156 modules and the content symbol about 300 (I, Code 128 arithmetic: 11 modules per character). So the content code needs at least ~600 px across. mobile_scanner 6.x sets no analysis resolution on Android, so CameraX's 640×480 default applies; 7.x requests 1920×1080 when none is given (S, code at tags v6.0.11 and v7.0.0; the 7.x Dart doc comment still says 640×480). Check which version the app ships. In portrait, the 480-px side runs along the barcode: at most ~1.6 px per module even edge to edge. A diagonal hold gives up to ~800 px. That plausibly explains the tilting (I).
  - Fixes: set `cameraResolution`; restrict `formats` to Code 128 + DataMatrix; `autoZoom` (Android, ML Kit zoom suggestion); `torchEnabled`/`autoTorch`; a wide, short window for linear codes and a square one for DataMatrix.
- **mobile_scanner 7.5.x options** (S, [controller](https://github.com/juliansteenbakker/mobile_scanner/blob/master/lib/src/mobile_scanner_controller.dart)): `formats`, `detectionSpeed` (`noDuplicates`, `normal`, `unrestricted`; unrestricted "can cause memory issues on older devices"), `detectionTimeoutMs` (250 ms default, "prevents memory issues on older devices"), `cameraResolution` (Android only), `autoZoom`, `initialZoom`, `invertImage`, `returnImage`, `torchEnabled`, `autoTorch`. `noDuplicates` compares the sorted set of raw values in the frame. When two codes drift in and out of view, it fires again, so it is no substitute for identity dedupe (I, from code).
- **Fast continuous feedback:** a short sound and vibration on accept; a distinct error with its reason on reject; a cooldown on the same value; a running count kept in view (S: Scandit, section 6).

## Decisions a designer must make

1. **What is stored:** parsed AIs only, or a normalized string + AIs + identity key, with raw kept.
2. **Parser:** GS1 engine through FFI, a dictionary-driven Dart validator, or a patched community parser.
3. **Which checks run where:** syntax, check digits, associations (per symbol or per label), date day-00 handling; device, server or both.
4. **Level per field:** instance (identities), class (product + quantity), or set per GTIN or inferred from AIs.
5. **Uniqueness scope:** record, activity step, or all data; how offline conflicts are settled.
6. **Unit counting:** SSCC + (37), SSCC + lookup, or item scans; the rule for opened units.
7. **Multi-barcode labels:** merge both codes into one unit, SSCC only, or tap to choose.
8. **Accepted content:** formats, AIs and levels, GTIN list, and the unknown-AI policy (error or skip).
9. **Typed fallback:** one box through the same parser, one box per AI, or OCR; recording how each value was entered.
10. **Camera settings:** analysis resolution, formats, window shape, zoom and torch.
11. **Feedback:** accept and reject signals, cooldown, count display, remove/undo.
12. **Tracing need:** whether a serial must be captured at handover; whether aggregation data is required from suppliers.
