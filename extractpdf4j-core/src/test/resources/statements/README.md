# Fictional statement fixtures

These PDFs contain fictional test data only. They are not bank-issued documents.
Do not add real customer statements, account identifiers or transactions here.

- `fictional-nzd-statement.pdf`: single-page, five-column ledger regression.
- `fictional-wrapped-ledger.pdf`: two-page reconstructed layout with a transaction
  type/details column, wrapped references, right-aligned amounts, a carried balance,
  page totals and surrounding non-transaction text. All content is invented; the
  fixture is generated from `WrappedLedgerRegressionTest.ledger(false)`, rather
  than created by redacting a customer PDF.

`WrappedLedgerRegressionTest.bundledFictionalPdfMatchesTheGeneratedRegressionLayout`
loads the bundled PDF and compares its extraction with the generated layout. Keep
both in sync when intentionally changing this fixture.
