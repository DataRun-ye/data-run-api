# ITN campaign logistics and GS1 barcodes: field practice research

> **Origin:** web research by an agent from primary sources (AMP toolkit, TraceNet, Global Fund OIG, DIGIT HCM docs), 2026-12-28. Research is evidence, not authority ([AGENTS.md](../../../../AGENTS.md)); the design that uses it is [spec.md](../spec.md).

Date: 2026-12-28. Built from web sources only; no local repository was read.
Labels: **[S]** = source says (URL given); **[I]** = my inference.
AMP's web pages were blocked; gaps are named where they matter.

Short names used below:

- AMP-5: AMP Mass Campaign Toolkit, Chapter 5 Logistics, with the 2017 Briefs 1–8 in the same PDF: <https://allianceformalariaprevention.com/wp-content/uploads/2021/03/AMP-Toolkit-report-2015_Chapter5_EN_LR-1.pdf>
- TraceNet: TraceNet v2.0 specification (PMI and Global Fund): <https://ghsupplychain.org/sites/default/files/2025-01/TraceNet_Jan25.pdf>
- DIGIT: eGov DIGIT HCM documentation (its own platform, not ODK or DHIS2; vendor documents).

## 1. AMP toolkit: documents, units, accountability

- [S] There are three tracking tools: the **waybill**, the **warehouse stock sheet** and the **distribution tally sheet**. Responsibility is transferred "with names and signatures on the tracking documents" (AMP-5, §5.7, pp.5-16–5-17).
- [S] **Waybill / delivery note** (pre-numbered, four copies), one per destination. The consignee counts on arrival; missing, excess or damaged bales go in "comments/observations", countersigned by the driver. Sender, conveyor and consignee all sign (AMP-5, pp.5-20–5-22; Brief 6).
- [S] **Unit of count:** "the unit is the piece… IMPORTANT: the unit is never the bale." The bale is recorded as *packaging* ("bale x 25 nets") plus a *number of packages* (AMP-5, p.5-21).
- [S] **Stock sheet** = warehouse journal plus stock card, kept at every storage point including the distribution point (DP) store. Each line is one IN or OUT event, in date order. Columns: waybill number, bales on waybill, received, sent, stock in bales × size, stock in nets, remarks/signature. "A separate stock sheet must be used for each size of bale" (AMP-5, pp.5-23–5-24).
- [S] **DP store → team:** an OUT to "Distribution Team", no waybill, signed by the team leader. Leftovers come back as an IN from "Distribution Team", signed by the storekeeper (AMP-5, p.5-24).
- [S] **Tally sheet**, a new one each day: one circle crossed per net given out. The footer records: received at start of day, additional received, distributed, and balance returned to the DP store. The DP supervisor signs (AMP-5, p.5-25).
- [S] **Inventory** (a physical count) is compared with the stock sheet and waybills. Losses need explanatory reports, including police or incident reports (Brief 6).
- [S] **Reverse logistics** uses the same tools: waybills, stock sheets and tally sheets "to verify issue/returns quantities" (Brief 8).
- [S] **End of campaign:** a Commodity Management Assessment (CMA) checks for an "uninterrupted audit trail". The final report shows nets at each level and the per cent loss (AMP-5, p.5-17; Brief 6 §9).
- [S] **Opened bales:** split nets must be "secured in smaller bags (no loose nets)" and accounted for on stock cards, waybills and DP inventory checks. Splitting is weighed against "the risk of leakage when bales are opened" (AMP-5, pp.5-12–5-13).
- [S] AMF's version: nets are "counted… in and out, by bale, with signed confirmations" (<https://files.givewell.org/files/DWDA%202009/AMF/AMF_Summary_features_of_an_AMF_distribution_(publishable).pdf>).

## 2. Barcoding requirements on ITNs

- [S] PMI and the Global Fund co-convened TraceNet; UNICEF, AMP and AMF contributed (TraceNet foreword).
- [S] **Bale** (a logistic unit): GS1-128 carrying (00) SSCC, (02) GTIN of contents, (37) count, (10) batch and (11) date. Two barcodes per bale are recommended for visibility (TraceNet §3.3).
- [S] **Net:** GS1 DataMatrix on the care label with (01), (11), (10) and (21) serial. Serials must be random, and GTIN plus serial must be unique for at least 5 years (TraceNet §1.2, §3.1).
- [S] AI (11) carries the *release date*, to align with WHO/FAO labelling guidance (TraceNet §1.1.1).
- [S] The Global Fund and PMI deadline for serials and bale labels was 30 June 2022 (TraceNet Annex B). GHSC-PSM wrote the rules into its supplier contracts in 2020 (<https://www.ghsupplychain.org/sites/default/files/2021-06/TraceNet%20Technical%20Brief_Final.pdf>).
- [S] The Global Fund 2023 ITN tender asks bidders about GS1 as "required information", which is not evaluated (<https://www.theglobalfund.org/media/ekvoqzgp/psm_2023-04-itn_rfp_en.pdf>, Schedule E3/F3).
- [S] UNICEF case and pallet labels: SSCC, GTIN and CONTENT are mandatory for medicines, devices and IT, and "optional for all other material categories" (<https://www.unicef.org/supply/media/19866/file>).
- [I] I found no WHO prequalification requirement for GS1 barcodes; search surfaced only batch-placeholder labelling guidance.
- [S] **Stated purposes:**
  - Chain-of-ownership verification and supply chain security (TraceNet brief).
  - Nets reaching households "not lost, stolen or diverted", and flagging households that claim more than they are allotted (GS1 Nigeria case: <https://mocdn.gs1.org/system/files/gs1-healthcare-cases_studies_2024_nigeria_final_with_video_2711.pdf>).
  - Deterring and detecting theft (Global Fund OIG, §6 below).
- [S] Post-market quality checks use batch number and label inspection (<https://www.theglobalfund.org/media/13653/psm_post-market-surveillance-itn_briefingnote_en.pdf>).

## 3. Digital tools that scan nets or bales

- [S] **DIGIT HCM / Salama, Mozambique 2023** (Tete, Gaza):
  - Transaction types are **Receipt, Issued, Returned, Damaged, Loss**. Each records product, the other party and quantity. Waybill number, *quantity indicated on waybill*, transport and vehicle are optional (<https://docs.digit.org/health/v1.6/hcm-product-suite/health-products/hcm-app/user-manual/common-functions/inventory-management/user-manual/stock-management>).
  - Reconciliation compares calculated stock (received + returned − issued − damaged − lost) with a manual count. The physical count prevails, but a reason is required (<https://docs.digit.org/health/v1.6/hcm-product-suite/health-products/hcm-app/user-manual/common-functions/inventory-management/user-manual/stock-reconciliation>).
  - Later releases add **Accept/Decline of an inbound dispatch** and **scan-to-receive** (receiver scans a QR of the whole dispatch) with a receiver-match check and a **duplicate-scan block** (<https://docs.digit.org/health/design/architecture/field-app-architecture/ui-packages/inventory-management-package>).
  - The ledger is idempotent on `clientReferenceId`. Field date is kept separate from system date (<https://docs.digit.org/health/design/architecture/low-level-design/services/health-services/stock>).
  - Gaza added a "bednet scanner during last-mile delivery" and a negative-stock restriction (<https://docs.digit.org/health/implementations/mozambique/rollout>). Recommendations include "addressing bed net scanning issues" and improving warehouse-manager training. End-of-day reports flagged duplicate deliveries (<https://docs.digit.org/health/implementations/mozambique/llin-overview>).
  - The "Bale Scanning" page documents only a GS1 parser, not which bale barcode is scanned (<https://docs.digit.org/health/v1.6/hcm-product-suite/health-products/hcm-app/user-manual/common-functions/inventory-management/user-manual/bale-scanning>).
- [S] **Nigeria GHSC-PSM pilot 2023** (Calabar): each net's serial was paired with the household's e-netcard. Operators reused barcodes, hence the call for "flagging previously scanned nets" (GS1 Nigeria case; §6).
- [S] **Zambia 2023–24:** electronic proof of delivery (ePOD) monitored transporters down to health facilities (<https://www.ghsupplychain.org/sites/default/files/2024-09/GHSC-PSM%20FY24%20Q2_508.pdf>).
- [S] **Chad 2023** (field practice only; ODK/DHIS2-based platform): the digitised forms included a stock sheet, a daily summary and a **reconciliation sheet** (<https://digitalhealthfordevelopment.undp.org/upload/documents/LLIN_Mass_Distribution_Campaign_in_Chad.pdf>).

## 4. What a "scan to count what I received" workflow usually lacks

Each gap is my inference [I], set against the practice cited.

1. **Transaction type.** Scan-to-count records receipt only. Practice adds issue, return, transfer, damage and loss (AMP stock sheet; DIGIT).
2. **Counterparty and document.** Who gave, who received, and the waybill or dispatch reference (AMP waybill; DIGIT "received from").
3. **Expected vs counted.** The document's quantity sits next to the count, with discrepancy lines (AMP waybill; DIGIT "quantity indicated on waybill").
4. **Unit.** Count in **nets**, with bales as packaging (AMP). (37) is the *packed* count. Once a bale is opened, it proves nothing.
5. **Two-sided confirmation.** The sender issues; the receiver accepts or declines (AMP signatures; DIGIT).
6. **Duplicate scans.** Check uniqueness campaign-wide, not per form (Nigeria; DIGIT). (02) and (37) are valid only together with (00) (<https://ref.gs1.org/ai/02>, <https://ref.gs1.org/ai/37>). The (02)/(37) barcode repeats on every bale of a batch, so **only the SSCC identifies a bale**.
7. **Daily balance.** Opening + in − out = closing, checked against a physical count (AMP tally sheet; DIGIT reconciliation).
8. **Household link.** Nets handed out should agree with households served and coupons collected (Guinea OIG, §6).
9. **Returns** are their own movement, not netted off (AMP Briefs 6 and 8).

## 5. One team's day (assembled from AMP-5)

1. **Before:** bales reach the DP store on a waybill. The team leader or site supervisor, as consignee, counts bales, notes discrepancies with the driver's signature, and signs. The stock sheet records an IN.
2. **Morning:** the storekeeper issues nets to the team leader as an OUT to "Distribution Team", signed by the leader. The leader writes "received at start of day" on a new tally sheet.
3. **Day:** one circle per net. Vouchers are checked for ward and DP, then struck through and boxed. Restocks are written as "additional received".
4. **Evening:** distributed and balance are written. Leftovers return as an IN from "Distribution Team", signed by the storekeeper. The DP supervisor signs the tally sheet.
5. **Supervisor checks** (monitoring forms, pp.5-34–5-35; Brief 6): nets at the start of the day, the restock plan, correct tallying, nets per household, voucher handling, stock card use, and a spot inventory against the stock sheet.
6. **After:** tally sheets feed the reports. A CMA samples routes end to end.

## 6. Serialisation and tracing back

- **Diverted nets are traced today by batch and labels, not serials.** [S] In Guinea in 2019, 117,500 diverted nets were found in Bamako, already "repackaged from bales of 50 into falsified individual packs". Sources were identified by Principal Recipient labels and **lot numbers on bale packaging**. But "lot numbers were recorded up to their delivery to regional warehouses", and logistics "failed to record batch numbers in the subsequent dispatch to health facilities and distribution points". So facilities could not be identified. Agreed action: a GS1 traceability strategy "to capture the unique identifiers", rolled out incrementally (<https://www.theglobalfund.org/media/rvmfcfau/oig_gf-oig-23-002_report_en.pdf>, pp.5–6).
- [S] Malawi (ACTs, not nets): "Not for retail sale" logos were erased; market surveys "cannot inform on the illicit channels" (<https://www.theglobalfund.org/media/y2in31dt/oig_gf-oig-17-017_report_en.pdf>).
- **The serial-to-bale link is not mandated.**
  - [S] Aggregation of net serials to the bale SSCC "may be requested". It depends on whether countries can use it.
  - [S] Manufacturers need not keep the SSCC-to-bale-sequence link ("1 of 50").
  - [S] Suppliers keep serialised event data for 6 years and supply it within 30 days on request. EPCIS aggregation is "not a mandatory requirement" (TraceNet §1.2, §4.3).
  - [S] Packing lists, invoices and ASNs should carry GTIN, SSCC and GLN (TraceNet §4.2).
- **What tracing back needs at each handover.** [I] A found net's serial leads to its bale only through manufacturer aggregation, if it exists. The SSCC leads to a shipment through packing lists or the ASN. Beyond that, the trail exists only where someone **captured the SSCC, batch or serial** at:
  - warehouse issue;
  - team receipt;
  - household hand-out (serial only).
  A level that records only counts breaks the chain there: the Guinea failure.
- **Scanning each net at households: the evidence.** [S] In Calabar, 110,445 of 149,994 nets (74%) were scanned and verified. Problems were 8×8 mm labels, labels stitched into the hem, low light (laser POS devices did better than phones), and barcode reuse. The pilot has ended; scaling is a stated next step. The claimed 7→5 days compares the whole digital system with manual methods, not scanning alone (GS1 Nigeria case). [I] I found no per-household timing and no published cost–benefit verdict.
- **Counting at receipt with serialised labels.** [S] GS1 says scanning the SSCC "allows the physical movement of units to be matched with the electronic business messages" (<https://ref.gs1.org/guidelines/logistic-label/>, §1.2.1). [S] AMP counts bales against the waybill and records shortfalls on it. [I] I found no published campaign rule for a bale scanned twice or opened before receipt. The consistent pattern is:
  - scan the **SSCC**;
  - reject a repeat SSCC across the campaign;
  - for an opened or short bale, count (or scan) the nets and record it as a discrepancy against the expected 50, not as a full bale.

## What a team-level movement record needs to capture, per established practice

1. Movement type: receipt, issue to household, return, transfer, damage or loss (AMP-5 stock sheet; DIGIT stock management).
2. Giver and receiver, both identified (AMP waybill; DIGIT transacting party).
3. Document reference (waybill or dispatch id) and the quantity it states (AMP waybill; DIGIT "quantity indicated on waybill").
4. Counted quantity **in nets**, with packaging (bales × size) kept apart (AMP-5 p.5-21; stock sheet).
5. Discrepancy and condition: missing, excess, damaged, opened bale, with a reason (AMP waybill comments; DIGIT reconciliation reason).
6. Confirmation by both sides: signature, or accept/decline (AMP; DIGIT Accept/Decline).
7. Bale SSCC per bale, unique campaign-wide; serial for loose nets (TraceNet §3; GS1 AI 02/37 rules; Nigeria duplicate finding).
8. Batch/lot at every dispatch level (Guinea OIG).
9. Field date and place, separate from sync time (DIGIT stock service).
10. A daily balance (opening + in − out = closing) reconciled to a physical count and to households served (AMP tally sheet; DIGIT reconciliation; Guinea OIG).
11. Returns and losses as their own movements, losses with incident reports (AMP Briefs 6 and 8).

---
Checked by the main session (2026-12-28) against the GS1 Barcode Syntax Dictionary
(https://raw.githubusercontent.com/gs1/gs1-syntax-dictionary/main/gs1-syntax-dictionary.txt):
`02 ... ex=01,03 req=37`, `37 ... req=00+02,00+8026`, `11 ... N6,yymmd0` (day 00 allowed), `21 ... req=01,03,8006`,
`01 ... ex=255,37`. So the bale's (02)+(37) symbol is incomplete without the SSCC (00) of the same label: the two
barcodes are one logistic label's data split over two symbols. Confirmed.
