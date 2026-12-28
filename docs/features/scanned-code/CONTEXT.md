# Scanned code

The words of the scanned-code field: what a scan reads, what it stores and what it counts. Status: LIVING, started
2026-12-28 with the [design](spec.md). The standard words are GS1's and keep GS1's meaning; the field's settings at the
end are settled here.

- Sources: GS1 General Specifications and the GS1 Barcode Syntax Dictionary, through the
  [practice research](research/2026-12-28-gs1-barcode-practice.md).
- **Arabic** in brackets is proposed, to confirm with operations before any screen or document uses it.

## Language

**Scanned code**: the field type `ScannedCode` (live in the code): a form field whose value is read from a barcode or
typed from its printed text.

**Label**: everything printed on one physical thing's sticker. A bale's label carries two symbols that form one data
set. _Avoid_: barcode, when the whole label is meant.

**Symbol**: one printed barcode (a GS1-128 strip or a GS1 DataMatrix square).

**Symbology identifier**: the prefix a reader may add to say which kind of symbol it read (`]C1` GS1-128, `]d2`
DataMatrix, `]Q3` QR). It is never stored.

**Application Identifier (AI)**: the two-to-four-digit prefix that says what the following data is, e.g. `(01)` GTIN,
`(21)` serial, `(00)` SSCC, `(37)` count.

**Element string**: an AI and its data. A code's value is its element strings.

**Normalized code**: the element strings in printed form, sorted by AI, e.g.
`(01)06973325391877(10)YE522545(11)251200(21)032561AD7`. AIs sort as text, character by character, on the server and
in the app alike, not as numbers: `(240)` comes before `(37)`. This is the stored value. _Avoid_: raw code (that is
what a camera returns, quirks included).

**HRI** (human-readable interpretation): the text printed under a symbol, AIs in brackets. It is what a person types
when a symbol cannot be read.

**GTIN**: identifies a product at one packaging level. Many items share one GTIN.

**Trade item** (وحدة/ناموسية): a thing bought and used as one, here a net. Identified at item level by GTIN + serial.

**Logistic unit** (بندل/بالة): a package made up for transport and storage, here a bale. Identified by its **SSCC**.
Its contents are given by `(02)` GTIN of contents and `(37)` count, valid only together with the SSCC.

**Instance code**: a code that names one physical thing (GTIN + serial, or SSCC). A second read of it is a
**duplicate**. _Avoid_: counting repeats of an instance code.

**Class code**: a code that names a kind of thing (a GTIN alone). Repeats of it are counted.

**Count as packed**: the `(37)` value; what a bale held when packed. **Counted quantity**: what was found.
**Expected count**: what a record's document, such as a waybill, says should be found; the app's counter shows what
has been counted against it, e.g. «603 من 607».

## Settings on the field

> **Origin:** settled by the coordinating agent, 2026-12-28, from the [design](spec.md)'s working names: `products`
> became `gtins`; `unique` waits for the duplicate research ([#48](https://github.com/DataRun-ye/data-run-api/issues/48)).
> `levelLabels` came from the scan-flow design the same day; its name and its place beside `accepts` are engineering's.
> `expectedCount` came with the continuous scan flow, 2026-12-29; its name is engineering's, after receiving practice's
> expected quantity, the count a despatch advice gives.

**`scan`**: a `ScannedCode` field's settings, an optional object on the field (`ScanSettings` in code). Checked when a
version is published, sent to phones with the field, and read again when an upload's codes are checked. A key it does
not have is refused at publish by name.

**`accepts`**: the levels the field accepts, a list of `LOGISTIC_UNIT` and `TRADE_ITEM` (`CodeLevel`). Absent: both.
An empty list is refused at publish.

**`levelLabels`**: the word the app shows for each level, e.g. «بندل …8274» or «ليس ملصق بندل»: a map from a level to
a label, the label as an element's is, locale to text: `{ "LOGISTIC_UNIT": { "ar": "بندل", "en": "Bale" } }`. One
singular word per locale: the app puts numbers after a label and a colon («بندل: 12»), so no plural is needed. Each key
must be a level the field accepts, and each text non-blank; an empty map is refused at publish. Absent, or for a level
it leaves out: the app's own generic words. It sits beside `accepts`, not inside it, so `accepts` stays a list of
names, and a level's words can be given when `accepts` is left out (both levels).

**Level**: what a code names. A code that holds `(00)` names a **logistic unit**; `(02)` and `(37)` may come with it,
only together. Otherwise a code that holds `(01)` and `(21)` names a **trade item**. Any other code names no single
thing and is accepted by no field.

**`gtins`**: the products the field accepts, a list of 14-digit GTINs with valid check digits. When present, a code's
`(01)` or `(02)` must be one of them; a code that names no product (an SSCC alone) is not judged by them. Absent: any
product. An empty list is refused at publish.

**`fills`**: what a scan writes beside the scanned field, `{ "count": "<field name>", "entryMethod": "<field name>" }`
(`ScanFills`). Each names a field by its `name`, as rules name fields, in the scanned field's **repeat scope**: the
target's nearest repeated section is the scanned field's own, or neither has one. A scanned field may sit in a repeated
section, where a fill writes into the row the scan fills, a plain group inside the row included, or outside any, where
it writes into the record, in any section outside every repeat. A target in other rows, a repeat nested in the row
included, or outside the scanned field's rows, is refused at publish.

- **`count`**: a number field that can hold a count, a whole number never negative (`IntegerPositive` or
  `IntegerZeroOrPositive`; not `Number`, which holds fractions, nor `Integer` or `IntegerNegative`), that gets the
  counted quantity: the count as packed, `(37)`, when a logistic unit's code holds it, and 1 for a trade item.
- **`entryMethod`**: a field that gets how the code was entered, the code `SCANNED` or `TYPED`: a `Text` field, or a
  `SelectOne` field whose option set holds an option, not deleted, coded with each (other options may stay), so that
  summaries can filter typed codes and the app shows the option's name. The value stored is the same code either way.
  A `SelectOne` without both codes is refused at publish. An option set holding an option whose sort order is null or
  0 cannot be read today (its options' order column counts from 1), so that publish answers an unexpected error, not
  E1111 (tracker issue 61). The option set is read when the version is published only: a later edit of it, one of the
  two codes deleted or changed, is not checked again until the form's next publish.

**`expectedCount`**: the field that holds the record's **expected count**, by its `name`: a number field that can hold
a count (as `count`'s) outside every repeated section of the form, wherever the scanned field sits. The app's counter
shows it. A name that is no field, a field inside a repeat, or one of another type is refused at publish. An upload
does not check it: a record whose counted quantities fall short of it, or exceed it, is saved as sent.

## Checks on upload

> **Origin:** the coordinating agent's brief, 2026-12-28; the order and the problem names are engineering's.
> Reading with GS1's engine on the server, and `BAD_VALUE`, came from the review's finding 2, 2026-12-29.

An upload refuses an item that holds a code its field does not accept (E4130), while the **scanned-code check** is
on: the activation switch `scanned-code-check` ([spec, D10](spec.md#decisions)). Off, as it is unless set, uploads keep
scanned values as sent and the engine is not loaded; publishing checks the settings either way. The check names the
first **problem** it finds (`CodeProblem`), in GS1's order: syntax and check digits, then associations, then the
field's settings. Problem names are stable: the shared [test vectors](test-vectors.json) give them, for the server's
tests and the app's. GS1's Barcode Syntax Engine, release 1.4.1, judges the syntax and the associations on both sides,
with every AI of the GS1 Syntax Dictionary release 2026-01-27 that it embeds; DataRun's rules come on top.

1. The value: `NOT_TEXT`; `RAW_SCAN`, a symbology identifier or a GS character, what a camera returns;
   `NOT_ELEMENT_STRINGS`.
2. Each element string in turn, the engine reading it alone: `UNKNOWN_AI`, an AI the dictionary does not hold; then
   DataRun's order, `NOT_SORTED` and `REPEATED_AI`; then its data: `BAD_LENGTH` (also no data, or more than 90
   characters, which no AI holds); `BAD_CHARACTER`; `CHECK_DIGIT` (check digits and check characters); `BAD_DATE` (a
   date or a time, YYMMDD with day `00` allowed); `BAD_VALUE`, any other rule the dictionary sets for the AI's data,
   such as a country code that is none.
3. The associations, as the dictionary gives them: `EXCLUDED_AI`, such as `(01)` with `(02)` or `(37)`; then
   `REQUIRED_AI`, such as `(37)` without `(00)` and `(02)`, or `(21)` without `(01)`. A code longer than one label
   holds (8191 characters, or more than 64 AIs) is `BAD_LENGTH`.
4. The field: `NO_INSTANCE`, a code that names no single thing; `LEVEL_NOT_ACCEPTED`; `PRODUCT_NOT_ACCEPTED`.

An empty value is not checked: whether a field must hold one is the form's rule. Only what is **new** is checked: a
value is checked unless the stored copy of the same submission already holds it at the same field, in any row. Values
are compared per field, never by row: a row's `_id` can change between two copies of a submission. A re-send, or an
edit of something else, never refuses a code the stored submission holds. A copy the server keeps apart (held,
practice, or kept aside as a conflict) is never compared with: a new submission is checked in full, and so is a held
upload re-sent or released, so a refused code a held copy holds from before the scanned-code release is refused when
that copy comes again.
