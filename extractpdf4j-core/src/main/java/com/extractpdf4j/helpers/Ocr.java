package com.extractpdf4j.helpers;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * OCR helper utilities.
 * (Javadocs of class and methods updated to reflect new heuristic functionality.)
 */
public final class Ocr {
    private Ocr() {}

    /**
     * Runs OCR on a PNG image using a heuristic to find the best Page Segmentation Mode (PSM).
     * It tries a predefined list of PSMs, finds the one with the a confidence/coverage score,
     * and prints a summary of the best combination found.
     *
     * @param pngPath Path to the PNG image.
     * @param lang    Language string for Tesseract (e.g., "eng", "por", "eng+fra").
     * @return A list of OCR words (possibly empty).
     */
    public static List<OcrWord> ocrTsvHeuristically(String pngPath, String lang) {
        // Try different layouts; word count alone is not an accuracy signal.
        String[] psmsToTry = {"6", "4", "11", "3"};

        List<OcrWord> bestResult = new ArrayList<>();
        String bestPsm = ""; // Variable to store the best performing PSM

        for (String psm : psmsToTry) {
            List<OcrWord> currentResult = ocrTsv(pngPath, lang, psm);

            // Confidence is engine-specific, not a calibrated correctness probability.
            if (qualityScore(currentResult) > qualityScore(bestResult)) {
                bestResult = currentResult;
                bestPsm = psm; // Store the psm that gave the best result
            }
        }
        
        // Print the custom summary log if a best result was found
        if (!bestPsm.isEmpty()) {
            String fileName = new File(pngPath).getName();
            int wordCount = bestResult.size();

            String summary1 = String.format(
                "[OCR] Best combo for %s → lang=%s, psm=%s (%d words)",
                fileName, lang, bestPsm, wordCount
            );
            String summary2 = String.format(
                "✅ Detected language: %s | PSM: %s | Words recognized: %d",
                lang, bestPsm, wordCount
            );
            
            System.out.println(summary1);
            System.out.println(summary2);
        }
        
        // Debug logging
        if (Boolean.parseBoolean(System.getProperty("ocr.debug", "false"))) {
             if (bestResult.isEmpty()) {
                System.err.println("OCR heuristic for " + pngPath + " found 0 words.");
            }
        }
        
        return bestResult;
    }

    /**
     * Runs OCR on a PNG file and returns plain text. (Legacy method)
     * NOTE: This method does not use the new heuristic.
     */
    public static String ocrPng(String pngPath) {
        String mode = System.getProperty("ocr", "auto");
        String lang = "eng";
        int psm = 6;
        
        if ("cli".equalsIgnoreCase(mode)) {
            return tryCli(pngPath, lang, String.valueOf(psm));
        }

        if ("bytedeco".equalsIgnoreCase(mode)) {
            String out = tryBytedeco(pngPath, lang, psm);
            return out != null ? out : "";
        }

        String out = tryBytedeco(pngPath, lang, psm);
        if (out != null && !out.isEmpty()) return out;
        
        return tryCli(pngPath, lang, String.valueOf(psm));
    }



    static String tryBytedeco(String pngPath, String lang, int psm) {
        Object api = null, image = null, bytePtr = null;
        try {
            Class<?> tessBaseApi = Class.forName("org.bytedeco.tesseract.TessBaseAPI");
            Class<?> pixCls      = Class.forName("org.bytedeco.leptonica.PIX");
            Class<?> leptGlobal  = Class.forName("org.bytedeco.leptonica.global.leptonica");

            api = tessBaseApi.getDeclaredConstructor().newInstance();
            int rc = (int) tessBaseApi.getMethod("Init", String.class, String.class)
                    .invoke(api, (String) null, lang);
            if (rc != 0) { safeCall(api, "End"); return ""; }

            try { tessBaseApi.getMethod("SetPageSegMode", int.class).invoke(api, psm); } catch (NoSuchMethodException ignore) {}
            try { tessBaseApi.getMethod("SetVariable", String.class, String.class).invoke(api, "user_defined_dpi", "300"); } catch (Throwable ignore) {}

            image = leptGlobal.getMethod("pixRead", String.class).invoke(null, pngPath);
            if (image == null) { safeCall(api, "End"); return ""; }
            tessBaseApi.getMethod("SetImage", pixCls).invoke(api, image);

            bytePtr = tessBaseApi.getMethod("GetUTF8Text").invoke(api);
            String text = (bytePtr == null) ? "" : (String) bytePtr.getClass().getMethod("getString").invoke(bytePtr);
            text = (text == null) ? "" : text.trim();

            safeDeallocate(bytePtr);
            safePixDestroy(leptGlobal, pixCls, image);
            safeCall(api, "End");
            return text;
        } catch (ClassNotFoundException e) {
            return null;
        } catch (Throwable t) {
            return "";
        } finally {
            try { safeDeallocate(bytePtr); } catch (Throwable ignore) {}
            try { if (api != null) safeCall(api, "End"); } catch (Throwable ignore) {}
            try {
                if (image != null) {
                    Class<?> leptGlobal = Class.forName("org.bytedeco.leptonica.global.leptonica");
                    Class<?> pixCls     = Class.forName("org.bytedeco.leptonica.PIX");
                    safePixDestroy(leptGlobal, pixCls, image);
                }
            } catch (Throwable ignore) {}
        }
    }

    static String tryCli(String pngPath, String lang, String psm) {
        java.nio.file.Path output = null, errors = null;
        Process process = null;
        try {
            output = java.nio.file.Files.createTempFile("tess-text-", ".txt");
            errors = java.nio.file.Files.createTempFile("tess-text-", ".log");
            process = new ProcessBuilder("tesseract", pngPath, "stdout", "-l", lang, "--psm", psm)
                    .redirectOutput(output.toFile()).redirectError(errors.toFile()).start();
            if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0
                    || java.nio.file.Files.size(output) > 16_000_000) return "";
            return java.nio.file.Files.readString(output, StandardCharsets.UTF_8).trim();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); return "";
        } catch (IOException e) {
            return "";
        } finally {
            stopProcess(process);
            try { if (output != null) java.nio.file.Files.deleteIfExists(output); } catch (IOException ignored) {}
            try { if (errors != null) java.nio.file.Files.deleteIfExists(errors); } catch (IOException ignored) {}
        }
    }

    private static void stopProcess(Process process) {
        if (process == null) return;
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) {
            process.destroyForcibly();
            try { process.waitFor(2, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    private static void safeCall(Object obj, String name) { try { obj.getClass().getMethod(name).invoke(obj); } catch (Throwable ignore) {} }

    private static void safeDeallocate(Object bp) {
        if (bp == null) return;
        try { bp.getClass().getMethod("deallocate").invoke(bp); return; } catch (Throwable ignore) {}
        try { bp.getClass().getMethod("close").invoke(bp); } catch (Throwable ignore) {}
    }

    private static void safePixDestroy(Class<?> leptGlobal, Class<?> pixCls, Object pix) {
        try {
            leptGlobal.getMethod("pixDestroy", pixCls).invoke(null, pix);
        } catch (NoSuchMethodException e1) {
            try {
                Object arr = java.lang.reflect.Array.newInstance(pixCls, 1);
                java.lang.reflect.Array.set(arr, 0, pix);
                leptGlobal.getMethod("pixDestroy", arr.getClass()).invoke(null, arr);
            } catch (Throwable ignore) {}
        } catch (Throwable ignore) {}
    }

    public static class OcrWord {
        public final int left, top, width, height, conf;
        public final String text;
        public final int block, par, line, word;
        /** Full engine confidence (0..100), or -1 when unavailable. */
        public final double confidence;

        public OcrWord(int left,int top,int width,int height,int conf,String text,int block,int par,int line,int word){
            this(left, top, width, height, (double)conf, text, block, par, line, word);
        }
        public OcrWord(int left,int top,int width,int height,double confidence,String text,int block,int par,int line,int word){
            this.left=left; this.top=top; this.width=width; this.height=height;
            this.confidence=confidence; this.conf=(int)Math.round(confidence); this.text=text;
            this.block=block; this.par=par; this.line=line; this.word=word;
        }
    }

    public static List<OcrWord> ocrTsv(String pngPath) {
        String lang = System.getProperty("tess.lang", "eng");
        String psm  = System.getProperty("tess.psm",  "6");
        return ocrTsv(pngPath, lang, psm);
    }
    
    public static java.util.List<OcrWord> ocrTsv(String pngPath, String lang, String psm) {
        String oem = System.getProperty("tess.oem", "1");
        String[] candidates = {"tesseract", "/opt/homebrew/bin/tesseract", "/usr/local/bin/tesseract",
                "/usr/bin/tesseract", "C:\\Program Files\\Tesseract-OCR\\tesseract.exe"};
        for (String bin : candidates) {
            java.nio.file.Path output = null, errors = null;
            Process process = null;
            try {
                output = java.nio.file.Files.createTempFile("tess-", ".tsv");
                errors = java.nio.file.Files.createTempFile("tess-", ".log");
                process = new ProcessBuilder(bin, pngPath, "stdout", "-l", lang, "--oem", oem, "--psm", psm,
                        "-c", "preserve_interword_spaces=1", "-c", "user_defined_dpi=300", "-c", "tessedit_create_tsv=1")
                        .redirectOutput(output.toFile()).redirectError(errors.toFile()).start();
                long timeout = Math.max(1, Math.min(300, Long.getLong("tess.timeoutSeconds", 45)));
                if (!process.waitFor(timeout, TimeUnit.SECONDS)) throw new IOException("Tesseract timed out");
                if (process.exitValue() != 0) return List.of();
                if (java.nio.file.Files.size(output) > 16_000_000) throw new IOException("TSV output exceeds limit");
                return parseTsv(java.nio.file.Files.readString(output, StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); return List.of();
            } catch (IOException e) {
                // Retry installation paths only when starting the executable failed.
                if (process != null) return List.of();
            } finally {
                stopProcess(process);
                try { if (output != null) java.nio.file.Files.deleteIfExists(output); } catch (IOException ignored) {}
                try { if (errors != null) java.nio.file.Files.deleteIfExists(errors); } catch (IOException ignored) {}
            }
        }
        return List.of();
    }

    /** Parses word-level TSV without discarding fractional confidence values. */
    public static List<OcrWord> parseTsv(String tsv) {
        List<OcrWord> words = new ArrayList<>();
        for (String line : tsv.split("\\R")) {
            String[] t = line.split("\t", -1);
            if (t.length < 12 || !t[0].equals("5") || t[11].isBlank()) continue;
            try {
                int left = Integer.parseInt(t[6]), top = Integer.parseInt(t[7]);
                int width = Integer.parseInt(t[8]), height = Integer.parseInt(t[9]);
                if (left < 0 || top < 0 || width < 0 || height < 0) continue;
                double confidence;
                try { confidence = Double.parseDouble(t[10]); } catch (NumberFormatException e) { confidence = -1; }
                if (!Double.isFinite(confidence) || confidence < 0 || confidence > 100) confidence = -1;
                words.add(new OcrWord(left, top, width, height, confidence, t[11].trim(),
                        Integer.parseInt(t[2]), Integer.parseInt(t[3]), Integer.parseInt(t[4]), Integer.parseInt(t[5])));
            } catch (NumberFormatException ignored) { /* malformed geometry cannot be trusted */ }
        }
        return words;
    }

    private static double qualityScore(List<OcrWord> words) {
        if (words.isEmpty()) return Double.NEGATIVE_INFINITY;
        double average = words.stream().mapToDouble(w -> Math.max(0, w.confidence)).average().orElse(0);
        return average + 5 * Math.log1p(words.size());
    }

    private static int parseIntSafe(String s){ try { return Integer.parseInt(s.trim()); } catch(Exception e){ return 0; } }
}