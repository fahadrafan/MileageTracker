# Fuel Garage — Future In-App UPI QR Scanner Plan

> **Status:** Deferred (planned follow-up to Workstream 2 Option 2)
> **Platforms:** Android only

## Why this exists

In Workstream 2, launching a generic `upi://pay?am=<amount>&cu=INR` intent without a payee VPA (`pa`) failed on real Android devices:

- Google Pay showed *"Something went wrong. Please try again later."*
- Other UPI apps showed *"looks like this UPI ID is invalid"*.

Under the **NPCI UPI Linking Specifications**, `pa` (payee address / VPA) is mandatory in `upi://pay`. Standard UPI deep links also cannot open an external app's QR scanner directly or carry an amount into a future scan.

Workstream 2 therefore ships **Option 2**: save the fuel entry first, discover installed UPI apps, and open the selected app's home screen cleanly with no invalid `upi://pay` URI.

## Proposed Option 1 flow (future enhancement)

1. User taps **Save and Open UPI App** on an INR vehicle in **Add Fuel**.
2. Existing validation, warnings, gap placement review, chronology checks, and atomic Room save (`saveFuelEntryForUpi`) run unchanged.
3. After the entry is saved, Fuel Garage offers:
   - **Scan UPI QR** (primary) — opens an in-app QR scanner.
   - **Open UPI App** (fallback) — reuses Workstream 2's app-home-screen launcher if the user has no QR to scan or denies camera permission.
4. When a QR code is scanned:
   - Verify it uses `upi://pay` and contains a non-empty `pa` parameter. Reject non-UPI QR codes with a clear message and keep scanning.
   - Preserve merchant/bank parameters from the scanned QR (`pa`, `pn`, `mc`, `tr`, `tn`, `mode`, `orgid`, `sign`, etc.).
   - Check the `am` (amount) parameter:
     - If `am` is missing or empty, append `am=<savedAmount>` (ASCII decimal, 2 digits, `Locale.ROOT`) and ensure `cu=INR`.
     - If `am` is already present and differs from the saved entry amount, **do not silently overwrite it** — show a confirmation asking whether to keep the QR's amount or use the saved entry amount (note: signed dynamic QRs with `sign` may reject a modified `am`).
   - Launch Android's `ACTION_VIEW` chooser with the valid `upi://pay?...` URI.
5. Keep Fuel Garage's existing payment disclaimer: Fuel Garage cannot confirm, track, or guarantee payment, and never stores a paid/unpaid status.

## Privacy and storage rules

- Do **not** store scanned QR strings or merchant VPAs (`pa`) in Room or backups unless explicitly approved as a separate feature.
- Do **not** send camera frames over the network; use on-device barcode scanning only.
- Request `CAMERA` permission only when the user chooses **Scan UPI QR**, with a clean fallback to **Open UPI App** when denied.

## Technical considerations to validate during implementation

- **Dependencies:** Reuse CameraX + ML Kit Barcode Scanning (coordinate with Workstreams 3 & 4 camera/ML Kit decisions so binary size stays reasonable).
- **Signed QRs:** Dynamic merchant QRs may include a `sign` parameter; changing `am` can invalidate the signature in PSP apps. Detect `sign` and warn or keep the QR's original amount.
- **Idempotency:** Keep the existing `upi_handoff_operations` atomic Room flow (`SAVED_PENDING_LAUNCH` → `LAUNCH_ATTEMPTED` / `LAUNCH_FAILED` / `ACKNOWLEDGED`) so cancelling or retrying the scanner never inserts a second fuel entry.
- **Device QA matrix:** Verify valid static QR, dynamic QR with matching/different `am`, signed QR, non-UPI QR, camera permission denial, cancelling scan, and launching into GPay, PhonePe, Paytm, BHIM, and CRED on physical Android devices.
