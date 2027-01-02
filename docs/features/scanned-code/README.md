# Scanned code

Status: designed 2026-12-28; the server part is built: the field's settings, checked at publish, and the check of
codes on upload (E4130), with GS1's Syntax Engine through its JNI binding ([spec, the server's
engine](spec.md#the-servers-engine)), behind the activation switch `scanned-code-check`, on in production since
2027-01-02, once the app that stores normalized codes was out ([D10](spec.md#decisions)). The app part shipped in
[app 6.2.0](https://github.com/DataRun-ye/data-run-mobile/releases/tag/v6.2.0). The duplicate list is not built. The owner accepted the design's direction the
same day ([spec.md](spec.md), status line). Built in V1 for the ITN 2026 campaign: the app's scan field, its settings
on the server, and the receipt form that uses it.

The scanned-code field reads GS1 barcodes on nets and bales: which thing each code names, how it is checked, what it
stores and what it adds to the record. Today it refuses the new nets' labels, counts a bale by a fixed number and
stores whatever the camera returns ([what it does today](research/2026-12-28-current-state.md)).

## Files

| File | Role |
| --- | --- |
| [spec.md](spec.md) | The design: what practice settles, decisions D1-D10 with their options, settings, what stays outside V1, the form configuration it implies, a walk-through. |
| [CONTEXT.md](CONTEXT.md) | The glossary. New code and docs use these words. |
| [test-vectors.json](test-vectors.json) | Shared test vectors: inputs, with a field's `scan` where it matters, each valid or refused for a [problem](CONTEXT.md#checks-on-upload). The server's tests read it ([ScannedCodeVectorsTest](../../../src/test/java/org/nmcpye/datarun/datatemplateelement/scannedcode/ScannedCodeVectorsTest.java)), and the app's are to. |
| [research/2026-12-28-gs1-barcode-practice.md](research/2026-12-28-gs1-barcode-practice.md) | GS1 practice: representation, checks, packaging levels, typed entry, configuration in mature products, scanning on phones. |
| [research/2026-12-28-itn-campaign-logistics.md](research/2026-12-28-itn-campaign-logistics.md) | How net campaigns account for nets, where barcodes fit, tracing back. |
| [research/2026-12-28-gs1-engine-ffi-spike.md](research/2026-12-28-gs1-engine-ffi-spike.md) | Feasibility of GS1's engine in the app, with verbatim results on the real labels. |
| [research/2026-12-28-current-state.md](research/2026-12-28-current-state.md) | What the app, the server and the forms do today, measured. |

The server's vectors test runs GS1's Syntax Engine 1.4.1 alone on every vector, besides the server's check: it accepts
each valid vector and each refused only for a DataRun rule (`NOT_SORTED`, an AI repeated with the same value,
`NO_INSTANCE`, the field's settings), and refuses every other for the vector's reason, but empty data at the end, which
it cannot parse at all ("Failed to parse AI data"). A raw scan is never given to it as element strings.

Research is evidence, not authority. There are no ADRs yet: the parser choice rests on the spike, and becomes an ADR
once the engine runs on a device.
