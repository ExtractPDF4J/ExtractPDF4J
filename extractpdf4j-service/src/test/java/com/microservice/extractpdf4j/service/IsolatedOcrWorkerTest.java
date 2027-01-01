package com.microservice.extractpdf4j.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class IsolatedOcrWorkerTest {
    @TempDir Path root;
    private static List<String> command(String mode){
        Path executable=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
        String cp=String.join(File.pathSeparator,Arrays.stream(System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator))).map(e->Path.of(e).toAbsolutePath().toString()).toList());
        return List.of(executable.toString(),"-cp",cp,Fixture.class.getName(),mode);
    }
    private IsolatedOcrWorker worker(String mode, Duration timeout){return new IsolatedOcrWorker(timeout,128,root,command(mode));}
    private static MockMultipartFile input(){return new MockMultipartFile("file","fictional.pdf","application/pdf",new byte[]{1,2,3});}
    private void clean()throws Exception{try(var entries=Files.list(root)){assertEquals(0,entries.count());}}
    @RepeatedTest(5) void deadlineKillsWorkerAndReturnsSlotForNextRequest()throws Exception{
        assertTimeout(Duration.ofSeconds(10),()->assertThrows(OcrDeadlineExceededException.class,()->worker("sleep",Duration.ofMillis(350)).run(input(),null,true)));
        clean();assertArrayEquals(new byte[]{1,2,3},worker("ok",Duration.ofSeconds(15)).run(input(),null,true));clean();
    }
    @Test void failedProcessAndOversizedResultAreRejectedAndCleaned()throws Exception{
        assertThrows(java.io.IOException.class,()->worker("fail",Duration.ofSeconds(15)).run(input(),null,true));clean();
        assertThrows(java.io.IOException.class,()->worker("oversize",Duration.ofSeconds(15)).run(input(),null,true));clean();
    }
    @Test void separateNativeCacheIsPrivateAndRemoved() throws Exception {
        Path nativeRoot=Files.createDirectory(root.resolve("native"));
        Path uploads=Files.createDirectory(root.resolve("uploads"));
        String key="extractpdf4j.service.nativeCacheRoot";
        String previous=System.getProperty(key);
        try {
            System.setProperty(key,nativeRoot.toString());
            IsolatedOcrWorker isolated=new IsolatedOcrWorker(Duration.ofSeconds(15),128,uploads,command("cache"));
            assertArrayEquals(new byte[]{1,2,3},isolated.run(input(),null,true));
            try(var files=Files.list(nativeRoot)){assertEquals(0,files.count());}
            try(var files=Files.list(uploads)){assertEquals(0,files.count());}
        } finally {
            if(previous==null)System.clearProperty(key);else System.setProperty(key,previous);
        }
    }
    @Test void cleanupRetriesTransientSharingViolation() throws Exception {
        Path scratch = Files.write(root.resolve("fictional"), new byte[]{1,2,3});
        AtomicInteger attempts = new AtomicInteger();
        IsolatedOcrWorker.retryCleanup(() -> {
            if (attempts.incrementAndGet() < 3) throw new AccessDeniedException("fictional");
            Files.delete(scratch);
        }, Duration.ofSeconds(2));
        assertEquals(3, attempts.get());
        clean();
    }
    @Test void persistentCleanupFailureIsNotSilentlyAccepted() {
        IOException failure = new AccessDeniedException("fictional");
        assertTimeout(Duration.ofSeconds(2), () -> assertSame(failure,
                assertThrows(IOException.class, () -> IsolatedOcrWorker.retryCleanup(
                        () -> { throw failure; }, Duration.ofMillis(100)))));
    }
    @Test void cleanupRestoresInterruptedStatus() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        try {
            Thread.currentThread().interrupt();
            IsolatedOcrWorker.retryCleanup(() -> {
                if (attempts.incrementAndGet() == 1) throw new AccessDeniedException("fictional");
            }, Duration.ofSeconds(2));
            assertEquals(2, attempts.get());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
    @Test void privateOptionsPreserveAllFields(){
        var request=new DocumentOcrRequest("eng",150,"1-2",true,true,true,false,false,"total","invoice_number","xlsx",true,"PRINTED",false);
        Properties props=new Properties();IsolatedOcrMain.encode(request,props);assertEquals(request,IsolatedOcrMain.decode(props));
    }
    public static final class Fixture {
        public static void main(String[] args)throws Exception{
            Path job=Path.of(args[1]);
            switch(args[0]){
                case "sleep" -> {
                    try (var source = Files.newInputStream(job.resolve("source"))) {
                        if (source.read() < 0) System.exit(3);
                        Thread.sleep(60_000);
                    }
                }
                case "fail" -> System.exit(3);
                case "oversize" -> {try(var f=new java.io.RandomAccessFile(job.resolve("result").toFile(),"rw")){f.setLength(IsolatedOcrWorker.MAX_OUTPUT+1L);}}
                case "cache" -> {
                    Path cache=Path.of(System.getProperty("org.bytedeco.javacpp.cachedir"));
                    if (cache.startsWith(job) || !Files.isDirectory(cache) ||
                            !job.toString().equals(System.getProperty("user.home"))) System.exit(3);
                    Files.write(cache.resolve("synthetic-native-cache"),new byte[]{1});
                    Files.copy(job.resolve("source"),job.resolve("result"));
                }
                case "ok" -> Files.copy(job.resolve("source"),job.resolve("result"));
                default -> System.exit(2);
            }
        }
    }
}
