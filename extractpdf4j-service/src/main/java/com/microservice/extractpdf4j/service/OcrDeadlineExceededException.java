package com.microservice.extractpdf4j.service;

import java.io.IOException;

/** The isolated worker could not finish within its server-controlled deadline. */
public final class OcrDeadlineExceededException extends IOException {
    public OcrDeadlineExceededException() { super("Document processing deadline exceeded"); }
}
