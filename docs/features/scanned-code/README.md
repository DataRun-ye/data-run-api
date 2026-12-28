# Scanned code

Status: designed 2026-12-28, not built. The owner accepted the design's direction the same day ([spec.md](spec.md),
status line). Built in V1 for the ITN 2026 campaign: the app's scan field, its settings on the server, and the receipt
form that uses it.

The scanned-code field reads GS1 barcodes on nets and bales: which thing each code names, how it is checked, what it
stores and what it adds to the record. Today it refuses the new nets' labels, counts a bale by a fixed number and
stores whatever the camera returns ([what it does today](research/2026-12-28-current-state.md)).

## Files

| File | Role |
| --- | --- |
| [spec.md](spec.md) | The design: what practice settles, decisions D1-D9 with their options, settings, what stays outside V1, the form configuration it implies, a walk-through. |
| [CONTEXT.md](CONTEXT.md) | The glossary. New code and docs use these words. |
| [research/2026-12-28-gs1-barcode-practice.md](research/2026-12-28-gs1-barcode-practice.md) | GS1 practice: representation, checks, packaging levels, typed entry, configuration in mature products, scanning on phones. |
| [research/2026-12-28-itn-campaign-logistics.md](research/2026-12-28-itn-campaign-logistics.md) | How net campaigns account for nets, where barcodes fit, tracing back. |
| [research/2026-12-28-gs1-engine-ffi-spike.md](research/2026-12-28-gs1-engine-ffi-spike.md) | Feasibility of GS1's engine in the app, with verbatim results on the real labels. |
| [research/2026-12-28-current-state.md](research/2026-12-28-current-state.md) | What the app, the server and the forms do today, measured. |

Research is evidence, not authority. There are no ADRs yet: the parser choice rests on the spike, and becomes an ADR
once the engine runs on a device.
