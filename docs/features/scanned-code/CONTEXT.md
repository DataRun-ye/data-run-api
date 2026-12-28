# Scanned code

The words of the scanned-code field: what a scan reads, what it stores and what it counts. Status: LIVING, started
2026-12-28 with the [design](spec.md). The standard words are GS1's and keep GS1's meaning; the working names at the
end are settled here before code uses them.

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
`(01)06973325391877(10)YE522545(11)251200(21)032561AD7`. This is the stored value. _Avoid_: raw code (that is what a
camera returns, quirks included).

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

## Working names (not in the code yet)

`accepts`, `products`, `unique`, `fills`, entry method: the field settings and the scanned-or-typed record in the
[design](spec.md#settings-on-the-field-working-names).
