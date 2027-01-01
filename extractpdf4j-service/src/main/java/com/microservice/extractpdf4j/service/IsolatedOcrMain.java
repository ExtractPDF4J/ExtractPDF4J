package com.microservice.extractpdf4j.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Internal subprocess entry point, not a network service or a new public extraction API. */
public final class IsolatedOcrMain {
    private IsolatedOcrMain() { }
    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException("Invalid worker arguments");
            Path job = Path.of(args[0]);
            Properties settings = new Properties();
            try (InputStream in = Files.newInputStream(job.resolve("request"))) { settings.load(in); }
            var service = new PdfExtractService(1);
            var file = new PrivateUpload(job.resolve("source"));
            byte[] bytes;
            if (Boolean.parseBoolean(settings.getProperty("legacy"))) {
                bytes = service.extractTablesAsCsv(file).join().getBytes(StandardCharsets.UTF_8);
            } else {
                var request = decode(settings);
                bytes = request.format().equals("pdf") || request.format().equals("xlsx") ? service.exportDocument(file, request)
                        : service.extractDocument(file, request).getBytes(StandardCharsets.UTF_8);
            }
            if (bytes.length > IsolatedOcrWorker.MAX_OUTPUT) throw new IOException("Result too large");
            Files.write(job.resolve("result"), bytes, StandardOpenOption.CREATE_NEW);
        } catch (IllegalArgumentException invalid) { System.exit(2); }
        catch (LinkageError nativeFailure) { System.exit(4); }
        catch (Exception failure) { System.exit(3); }
    }

    static void encode(DocumentOcrRequest r, Properties p) {
        p.setProperty("language", r.language()); p.setProperty("dpi", Integer.toString(r.dpi())); p.setProperty("pages", r.pages());
        p.setProperty("adaptive", Boolean.toString(r.adaptive())); p.setProperty("orientation", Boolean.toString(r.autoOrientation()));
        p.setProperty("mrz", Boolean.toString(r.mrzRetry())); p.setProperty("recovery", Boolean.toString(r.pageRecovery()));
        p.setProperty("artifacts", Boolean.toString(r.visualArtifacts())); p.setProperty("required", r.requiredKeys() == null ? "" : r.requiredKeys());
        p.setProperty("unique", r.uniqueKeys() == null ? "" : r.uniqueKeys()); p.setProperty("format", r.format());
        p.setProperty("dewarp", Boolean.toString(r.dewarp())); p.setProperty("content", r.content()); p.setProperty("neural", Boolean.toString(r.neuralRecovery()));
    }
    private static boolean flag(Properties p, String name) { return Boolean.parseBoolean(p.getProperty(name)); }
    static DocumentOcrRequest decode(Properties p) {
        return new DocumentOcrRequest(p.getProperty("language"), Integer.parseInt(p.getProperty("dpi")), p.getProperty("pages"),
                flag(p,"adaptive"), flag(p,"orientation"), flag(p,"mrz"), flag(p,"recovery"), flag(p,"artifacts"), p.getProperty("required"),
                p.getProperty("unique"), p.getProperty("format"), flag(p,"dewarp"), p.getProperty("content"), flag(p,"neural"));
    }
    private record PrivateUpload(Path path) implements MultipartFile {
        public String getName() { return "file"; }
        public String getOriginalFilename() { return "document"; }
        public String getContentType() { return "application/octet-stream"; }
        public boolean isEmpty() { return getSize() == 0; }
        public long getSize() { try { return Files.size(path); } catch (IOException e) { return 0; } }
        public byte[] getBytes() throws IOException { return Files.readAllBytes(path); }
        public InputStream getInputStream() throws IOException { return Files.newInputStream(path); }
        public void transferTo(File dest) throws IOException { Files.copy(path,dest.toPath()); }
    }
}
