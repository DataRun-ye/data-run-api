# What the scanned-code field does today (measured 2026-12-28)

> **Origin:** measured by the coordinating agent on 2026-12-28, after the research questions were set, so that the
> current code did not shape them. Code read at app [`92363fe5`](https://github.com/DataRun-ye/data-run-mobile/commit/92363fe544d050ab0fcf6fbedb9c3405419b25c7)
> (6.1.3) and server [`292f379d`](https://github.com/DataRun-ye/data-run-api/commit/292f379dfb55a0f7deff582be3af9eeb52443920)
> (develop). Form definitions and stored values were read on the staging copy of production, read-only.

## The forms

Two forms hold a `ScannedCode` field, with the same shape:

- `oHpNiSgUOT4` "ITNs WH Receipt - Team Leader", version 3 (2026-07-02), used by the ITN 2026 activity;
- `Jzlm1xHlzO6` "حركة الناموسيات 2- قائد الفرق", version 1 (2025-06-24), with no submissions.

Shape: a header field `workday` (select; marked for the summary in version 3), and a repeat `transactions`
("قراءات الباركود") with one row per scan:

- `barcode`, `ScannedCode`, mandatory. Version 1 of `Jzlm1xHlzO6` carries `properties` with `gtin: ["76402178"]` and
  `allowedItemTypes: ["00","01","21"]`; no app reads them;
- `uom`, select, picked by hand: `pale50itns` "بندل 50 ناموسية" or `itn` "ناموسية";
- `transactiontype`, select, per row: `receive` "استلام كمية من المخزن" or `return` "مرتجع الى المخزن نهاية الحملة".

There is no quantity field; the count is implied by `uom`. No repeat field is marked for the summary, so the summary can
only count records per work day. It cannot say how many nets a team received.

Stored submissions of these forms on staging: 3 (one in a test activity, 2025-09-28; two in ITN 2026, 2026-12-08),
4 rows:

| Stored `barcode` | `uom` picked | What the code is |
| --- | --- | --- |
| `]C100176402178102121865` | `pale50itns` | an SSCC (a bale), symbology identifier `]C1` kept |
| `]C100176402178102251470` | `itn` | an SSCC recorded as **one net** |
| `<GS>01076402178117591124070010104724<GS>21E999C740D` | `pale50itns` | a single net recorded as **a bale** |

So the value is stored as the scanner returns it (sometimes `]C1`, sometimes a leading GS character), and the unit
picked by hand can contradict what the code says. The ITN 2026 uploads are held by the activity's go-live rule.

## The app

- The acceptance rules are constants in code: AIs `00`, `01` or `21`, and GTINs matching `7640217*`, the previous
  manufacturer's company prefix, checked as an unanchored regular expression
  ([barcode_scanner_widget.dart:16-18](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/field/code_scanner/barcode_scanner_widget.dart#L16-L18)).
  Every new label fails, because its GTIN is `06973325391877`. The bale's content symbol `(02)…(37)` always failed,
  even for the old nets, since it carries none of those AIs.
- An SSCC counts as a fixed 50
  ([gs1_scanned_item.dart:48-49](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/application/element/gs1_scanned_item.dart#L48-L49)).
- The field's own settings are not read: the version reader skips `scannedCodeProperties`
  ([form_template_versions_reader.dart:25](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/datasource/readers/form_template_versions_reader.dart#L25)).
- The camera takes the first barcode of each frame and drops the rest
  ([barcode_scanner_widget.dart:50](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/field/code_scanner/barcode_scanner_widget.dart#L50)),
  runs on library defaults ([line 97](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/field/code_scanner/barcode_scanner_widget.dart#L97)),
  and uses a 200×200 square scan window ([line 129](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/field/code_scanner/barcode_scanner_widget.dart#L129)).
  mobile_scanner 7.2.0 keeps a code only if all its corners fall inside the window
  ([MobileScanner.kt:316-341](https://github.com/juliansteenbakker/mobile_scanner/blob/v7.2.0/android/src/main/kotlin/dev/steenbakker/mobile_scanner/MobileScanner.kt#L316-L341))
  and asks for 1920×1080 when no resolution is set
  ([line 427](https://github.com/juliansteenbakker/mobile_scanner/blob/v7.2.0/android/src/main/kotlin/dev/steenbakker/mobile_scanner/MobileScanner.kt#L427)).
  App releases up to 4.0.2 (July 2025) shipped mobile_scanner 6.0.x, whose Android default is 640×480 (see the
  [practice research](2026-12-28-gs1-barcode-practice.md), section 9).
- The flow per item: add a row, tap the field, the camera opens, a details table (GTIN, batch, serial, date, count),
  Accept, pick the unit, pick the transaction type, save the row. One camera session per row.
- A refusal shows a red banner "باركود غير صالح!" for 2 seconds, with no reason. There is no typed entry and no
  duplicate check.
- The repeat table shows the first 10 characters of the raw code
  ([repeat_table_rows_source.dart:175-182](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/section/repeat_table_rows_source.dart#L175-L182),
  [:257-265](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/presentation/section/repeat_table_rows_source.dart#L257-L265)),
  so every bale row starts `]C10017640` and the rows look identical.
- The parser `gs1_barcode_parser` 1.1.2 reads day `00` as the last day of the previous month and checks no check
  digits or AI associations (see the [practice research](2026-12-28-gs1-barcode-practice.md), section 7).
- App 6.1.2's top crash-report error was the scanner starting the camera a second time after a refused code
  (`controllerInitializing`, 62 events from 25 users), fixed in 6.1.3 by
  [`6d23112c`](https://github.com/DataRun-ye/data-run-mobile/commit/6d23112c2f4076bc3771c000c3ac3b4c23f4190d).
- Calculated fields cannot derive a value from a scan: their evaluation is commented out
  ([field_instance.dart:443-453](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_submission/application/element/field_instance.dart#L443-L453)).

## The server

- `FormDataElementConf` carries `gs1Enabled` and `scannedCodeProperties`
  ([FormDataElementConf.java:48-50](https://github.com/DataRun-ye/data-run-api/blob/292f379dfb55a0f7deff582be3af9eeb52443920/src/main/java/org/nmcpye/datarun/datatemplateelement/FormDataElementConf.java#L48-L50)),
  and publishing sets a `BAR_CODE` or `GS1_DATAMATRIX` rendering
  ([MigrateDeprecatedPropertiesHandler.java:35-44](https://github.com/DataRun-ye/data-run-api/blob/292f379dfb55a0f7deff582be3af9eeb52443920/src/main/java/org/nmcpye/datarun/datatemplateprocessor/postprocessors/MigrateDeprecatedPropertiesHandler.java#L35-L44)).
  No app reads any of them.
- A scanned value is validated as text only. The ETL keeps a text value as text and an object as JSON
  ([TransformServiceRobust.java:71-90](https://github.com/DataRun-ye/data-run-api/blob/292f379dfb55a0f7deff582be3af9eeb52443920/src/main/java/org/nmcpye/datarun/etl/service/impl/TransformServiceRobust.java#L71-L90)).

## The summary's split columns

- Added by [`ca92808c`](https://github.com/DataRun-ye/data-run-mobile/commit/ca92808cd23afb06c339fb66dede6ad095de490c)
  (2026-12-20), first released in app 6.1.3. A number inside a repeat whose `properties` carry
  `summaryBy: <a select-one of the same repeat>` is summed per choice
  ([form_data_util.dart:61-82](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/core/data_instance/form_data_util.dart#L61-L82));
  the summary then shows one column per choice in place of the mixed sum, and totals each choice apart
  ([form_summary_screen.dart:898-906](https://github.com/DataRun-ye/data-run-mobile/blob/92363fe544d050ab0fcf6fbedb9c3405419b25c7/lib/features/form_summary/presentation/form_summary_screen.dart#L898-L906)).
- No production form carries `summaryBy`, so it has never shown. The property name was chosen by an agent in that
  commit.
