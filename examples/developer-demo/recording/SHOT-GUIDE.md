# Live IntelliJ and browser recording

Use an actual screen recorder. This guide does not ask you to create a simulated editor or turn screenshots into a video.

Before recording, launch the app, open java-project in IntelliJ, select a JDK, and run each configuration once. Put the browser and IntelliJ on the same screen, enlarge the code to a comfortable size, close unrelated windows and disable notifications. Use synthetic PDFs only. Keep the original extraction output visible, including limitations.

| Approx. time | Show | Explain |
|---|---|---|
| 00:00–00:20 | IntelliJ project and ExtractionDemo.java | PDFs contain information; consuming systems need structured fields. Three strategies fit different document structures. |
| 00:20–00:40 | Browser: two-page statement before extraction | Text layer, seven fields, long descriptions and separate debit/credit columns. |
| 00:40–01:00 | IntelliJ: new StreamParser, pages("all"), parse(); run STREAM | A small Java integration receives a list of Table objects. Console counts include a header where present. |
| 01:00–01:20 | Browser: click Extract tables, inspect both tables | Fresh CLI extraction: 20 + 9 data rows in separate CSVs. Check a debit, credit and balance. |
| 01:20–01:40 | Browser: multiline ruled invoice | 22 items across two pages. Visible cell borders matter. |
| 01:40–02:00 | IntelliJ: LatticeParser; run LATTICE | Use the grid to locate cells. The consumer-facing shape stays the same. |
| 02:00–02:20 | Browser: extract invoice and inspect output | 11 + 11 items. Numeric columns remain separate. Show the missing separator at multiline description joins; do not hide it. |
| 02:20–02:40 | Browser: scanned statement | Image-only table, JPEG compression, 18 transactions; there is no selectable text layer. |
| 02:40–03:00 | IntelliJ: OcrStreamParser; run OCRSTREAM | OCR adds recognition uncertainty. Tesseract and English language data must be installed. |
| 03:00–03:20 | Browser: extract, inspect and download scanned CSV | 18 rows and five columns. The fixture's cells match its source data in the tested run. Display labels do not modify the download. |
| 03:20–03:40 | IntelliJ code, then browser results | Library integration is reusable. Representative-document accuracy testing and review are needed before business rollout. |

Use measured outcomes from the run you are recording. Do not claim time savings, production adoption, universal accuracy or successful merging of pages from these synthetic examples. If a run fails on your machine, show the error and resolve it before presenting a successful run.
