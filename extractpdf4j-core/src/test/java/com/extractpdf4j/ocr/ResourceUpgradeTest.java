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
}
