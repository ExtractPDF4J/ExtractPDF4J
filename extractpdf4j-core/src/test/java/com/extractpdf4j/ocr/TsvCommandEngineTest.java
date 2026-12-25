package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class TsvCommandEngineTest {
    private List<String> command(String argument) {
        String java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString();
        return List.of(java,"-cp",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),CommandFixture.class.getName(),argument);
    }
    @Test void preservesDecimalConfidenceAndSeparatesDiagnosticStream() throws Exception {
        var engine=new TsvCommandEngine("fixture-only",command("{image}"),Set.of(OcrEngine.Content.HANDWRITTEN),Duration.ofSeconds(15));
        var result=engine.recognize(new OcrEngine.Request(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),1,72,"eng",7,OcrEngine.Content.HANDWRITTEN));
        assertEquals(1,result.words().size());
        assertEquals(91.625,result.words().get(0).confidence());
        assertEquals("Handwritten fixture response",result.words().get(0).text());
    }
    @Test void timedOutAdapterIsTerminated() {
        var engine=new TsvCommandEngine("fixture-only",command("sleep"),Set.of(OcrEngine.Content.PRINTED),Duration.ofMillis(100));
        assertThrows(IOException.class,()->engine.recognize(new OcrEngine.Request(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),1,72,"eng",7,OcrEngine.Content.PRINTED)));
    }
}
