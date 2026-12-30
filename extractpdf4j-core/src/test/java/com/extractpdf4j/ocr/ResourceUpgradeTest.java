package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ResourceUpgradeTest {
    static final String HEADER="level\tpage_num\n";
    static final String FIRST="1\t1\t0\t0\t0\t0\t0\t0\t100\t20\t-1\t\n";
    static final String SECOND="1\t2\t0\t0\t0\t0\t0\t0\t100\t20\t-1\t\n";
    static final String WORD="5\t2\t1\t1\t1\t1\t2\t1\t40\t15\t87\t";
    @Test void blankRowsDoNotShiftLaterWords() throws Exception {
        var pages=TesseractOcrEngine.splitPages(HEADER+FIRST+SECOND+WORD+"Beta",2);
        assertTrue(pages.get(0).words().isEmpty());
        assertEquals("Beta",pages.get(1).words().get(0).text());
        assertThrows(IOException.class,()->TesseractOcrEngine.splitPages(HEADER+SECOND,1));
        assertThrows(IOException.class,()->TesseractOcrEngine.splitPages(HEADER+FIRST,2));
        assertThrows(IOException.class,()->TesseractOcrEngine.splitPages(HEADER+FIRST+WORD+"Beta",1));
    }

    @Test void concurrentPagesNeverShareResults() throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try {
            var jobs=new java.util.ArrayList<Future<String>>();
            for(int i=0;i<12;i++) {
                String value="sample"+i;
                jobs.add(pool.submit(()->TesseractOcrEngine.splitPages(HEADER+FIRST+SECOND+WORD+value,2)
                        .get(1).words().get(0).text()));
            }
            for(int i=0;i<jobs.size();i++)assertEquals("sample"+i,jobs.get(i).get(5,TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));
        }
    }

    @Test void budgetIncludesParallelWorkersAndPeakWeights() throws Exception {
        ModelAdmission.check(100L<<20,1,512L<<20);
        assertThrows(IOException.class,()->ModelAdmission.check(100L<<20,2,512L<<20));
        assertThrows(IOException.class,()->ModelAdmission.check(1L<<30,1,1024L<<20));
        assertThrows(IOException.class,()->ModelAdmission.check(0,1,0));
    }

    @Test @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void failedBatchDoesNotInventObservations(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)throws Exception{
        var script=dir.resolve("provider");
        var marker=dir.resolve("location");
        var input=HEADER+FIRST+WORD.replace("5\t2","5\t1").replace("87","37")+"One\n"+
                WORD.replace("5\t2","5\t1").replace("87","32")+"Two\n";
        java.nio.file.Files.writeString(script,"#!/bin/sh\ncase \"$1\" in *.txt) pwd > '"+marker+"'; exit 1;; esac\ncat <<'END'\n"+input+"END\n");
        assertTrue(script.toFile().setExecutable(true));
        var old=System.setProperty("tesseract.bin",script.toString());
        try{
            var opts=new OcrOptions(false,false,false,75,2,7,10000,OcrEngine.Content.PRINTED);
            var evidence=new OcrPipeline(new TesseractOcrEngine(),java.util.List.of(),opts)
                    .recognize(new java.awt.image.BufferedImage(100,30,1),1,72,"eng",6).evidence();
            assertEquals(2,evidence.fields().size());
            for(var f:evidence.fields()){
                assertEquals(1,f.observations().size());
                assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,f.status());
            }
            assertFalse(java.nio.file.Files.exists(java.nio.file.Path.of(java.nio.file.Files.readString(marker).strip())));
        }finally{if(old==null)System.clearProperty("tesseract.bin");else System.setProperty("tesseract.bin",old);}
    }
    @Test void bareVmAndAuxiliaryWeightsAreBudgeted(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)throws Exception{
        assertEquals(512L<<20,ModelAdmission.hostLimit(Long.MAX_VALUE,1024L<<20));
        assertEquals(0,ModelAdmission.hostLimit(0,1024L<<20));
        assertEquals(123,ModelAdmission.hostLimit(123,-1));
        var file=java.nio.file.Files.write(dir.resolve("weights"),new byte[8]);
        assertEquals(18,ModelAdmission.include(10,file));
        assertThrows(IOException.class,()->ModelAdmission.include(Long.MAX_VALUE,file));
    }
    @Test void reservationsAreAtomicAndReleasedOnce() throws Exception {
        long limit=512L<<20;
        var pool=Executors.newSingleThreadExecutor();
        try(var active=ModelAdmission.reserve(64L<<20,limit)){
            pool.submit(()->assertThrows(IOException.class,()->ModelAdmission.reserve(0,limit)))
                    .get(5,TimeUnit.SECONDS);
            active.close();
            active.close();
            try(var next=ModelAdmission.reserve(64L<<20,limit)){
                assertThrows(IOException.class,()->ModelAdmission.reserve(0,limit));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void workerStartupFailureReleasesMemory() throws Exception {
        try(var worker=new PersistentTsvWorker(java.util.List.of("absent-ocr-provider-test"),
                java.time.Duration.ofSeconds(1),0)) {
            var req=new OcrEngine.Request(new java.awt.image.BufferedImage(40,20,1),
                    1,72,"eng",7,OcrEngine.Content.HANDWRITTEN);
            assertThrows(IOException.class,()->worker.recognize("trocr",req));
            try(var next=ModelAdmission.reserve(0,256L<<20)){assertNotNull(next);}
        }
    }

    @Test void legacyEncoderSettingFailsBeforeAnyModelIsLoaded() {
        String key="extractpdf4j.trocr.encoderOnnx";
        String old=System.setProperty(key,"external.onnx");
        try {
            var request=new OcrEngine.Request(new java.awt.image.BufferedImage(50,20,1),
                    1,72,"eng",7,OcrEngine.Content.HANDWRITTEN);
            var failure=assertThrows(IOException.class,()->new TrocrOcrEngine().recognize(request));
            assertTrue(failure.getMessage().contains("benchmark-only"));
        } finally {
            if(old==null)System.clearProperty(key);else System.setProperty(key,old);
        }
    }
}
