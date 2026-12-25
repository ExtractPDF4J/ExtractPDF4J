package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Ocr;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/** Explicit, local adapter command. No shell, network fallback or automatic document upload. */
public final class TsvCommandEngine implements OcrEngine {
    private final String id;
    private final List<String> command;
    private final Set<Content> content;
    private final Duration timeout;
    public TsvCommandEngine(String id, List<String> command, Set<Content> content, Duration timeout) {
        if (id == null || id.isBlank() || command == null || command.isEmpty() || content == null
                || timeout == null || timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("Invalid adapter");
        this.id = id; this.command = List.copyOf(command); this.content = Set.copyOf(content); this.timeout = timeout;
    }
    public String id() { return id; }
    public Set<Content> supportedContent() { return content; }
    /** Optional scope/granularity columns prevent a line score being misrepresented as word confidence. */
    public static Result parse(String id, String tsv) throws IOException {
        String[] lines=tsv.split("\\R");
        if (lines.length==0 || !lines[0].startsWith("level\t")) throw new IOException("Invalid OCR TSV header");
        List<Word> words=new ArrayList<>();
        for(int i=1;i<lines.length;i++) {
            var parsed=Ocr.parseTsv(lines[i]);
            if(parsed.isEmpty()) continue;
            String[] columns=lines[i].split("\t",-1);
            ConfidenceScope scope=ConfidenceScope.WORD; Granularity granularity=Granularity.WORD;
            try {
                if(columns.length>12) scope=ConfidenceScope.valueOf(columns[12]);
                if(columns.length>13) granularity=Granularity.valueOf(columns[13]);
            } catch(IllegalArgumentException e) { throw new IOException("Invalid OCR confidence scope or geometry granularity",e); }
            var w=parsed.get(0);
            words.add(new Word(w.text,w.confidence,new Box(w.left,w.top,w.width,w.height),w.block,w.par,w.line,w.word,scope,granularity));
        }
        return new Result(id,words);
    }

    public Result recognize(Request request) throws IOException {
        if (!content.contains(request.content())) throw new IOException("Engine does not support requested content: " + request.content());
        Path image = Files.createTempFile("ocr-adapter-", ".png");
        Path output = Files.createTempFile("ocr-adapter-", ".tsv");
        Path errors = Files.createTempFile("ocr-adapter-", ".log");
        Process process = null;
        try {
            ImageIO.write(request.image(), "png", image.toFile());
            List<String> args = command.stream().map(s -> s.replace("{image}", image.toString())
                    .replace("{language}", request.language()).replace("{psm}", String.valueOf(request.psm()))).toList();
            process = new ProcessBuilder(args).redirectOutput(output.toFile()).redirectError(errors.toFile()).start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) throw new IOException("OCR adapter timed out: " + id);
            if (process.exitValue() != 0) throw new IOException("OCR adapter exited " + process.exitValue() + ": " + id);
            if (Files.size(output) > 16_000_000) throw new IOException("OCR adapter output exceeds limit");
            String tsv = Files.readString(output, StandardCharsets.UTF_8);
            if (!tsv.startsWith("level\t")) throw new IOException("Adapter must output Tesseract-compatible TSV");
            return parse(id, tsv);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IOException("OCR interrupted", e);
        } finally {
            if (process != null) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                if (process.isAlive()) {
                    process.destroyForcibly();
                    try { process.waitFor(2, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
            }
            Files.deleteIfExists(image); Files.deleteIfExists(output); Files.deleteIfExists(errors);
        }
    }
}
