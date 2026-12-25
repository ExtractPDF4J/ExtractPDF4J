package com.extractpdf4j.ocr;

/** Test subprocess, not an OCR engine or model. */
public class CommandFixture {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("sleep")) { Thread.sleep(10000); return; }
        if (!java.nio.file.Files.exists(java.nio.file.Path.of(args[0]))) System.exit(2);
        System.err.println("adapter diagnostic, never OCR text");
        System.out.println("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext");
        System.out.println("5\t1\t1\t1\t1\t1\t2\t3\t20\t10\t91.625\tHandwritten fixture response");
    }
}
