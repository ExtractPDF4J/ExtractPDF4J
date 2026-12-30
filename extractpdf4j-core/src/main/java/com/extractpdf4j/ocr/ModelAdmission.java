package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Cheap lower bound before starting an optional CPU worker. Not an RSS guarantee. */
final class ModelAdmission {
    private ModelAdmission() {}

    static long budget() throws IOException {
        long cap=Long.MAX_VALUE;
        String setting=System.getProperty("extractpdf4j.ocr.modelBudgetMiB");
        if(setting!=null) {
            try {
                long mib=Long.parseLong(setting);
                if(mib<0)throw new NumberFormatException();
                cap=Math.multiplyExact(mib,1L<<20);
            } catch(ArithmeticException|NumberFormatException e) {
                throw new IOException("Invalid local OCR model memory budget",e);
            }
        }
        for(String name:new String[]{"/sys/fs/cgroup/memory.max","/sys/fs/cgroup/memory/memory.limit_in_bytes"}) {
            Path path=Path.of(name);
            if(Files.isReadable(path)) {
                try {
                    long limit=Long.parseLong(Files.readString(path).strip());
                    if(limit>0)cap=Math.min(cap,limit/2);
                } catch(NumberFormatException ignored) { /* unbounded cgroup */ }
            }
        }
        // Bare VMs can have no cgroup memory limit. Reserve at least half for the OS and JVM.
        var os=java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        if(os instanceof com.sun.management.OperatingSystemMXBean host)
            cap=hostLimit(cap,host.getTotalMemorySize());
        return cap;
    }

    static long hostLimit(long configured,long total) {
        return total>0?Math.min(configured,total/2):configured;
    }

    static long include(long current,Path weights) throws IOException {
        long size=Files.size(weights);
        if(size>Long.MAX_VALUE-current)throw new IOException("OCR weight size overflow");
        return current+size;
    }

    static void check(long bytes,int workers,long budget) throws IOException {
        // CPU runtimes need workspace in addition to the original weights.
        long perWorker=budget/workers;
        if(bytes<0 || perWorker<(256L<<20) || bytes>(perWorker-(256L<<20))/2)
            throw new IOException("Optional OCR model exceeds memory budget");
    }

    // Sum conservative estimates across concurrent providers in this class loader.
    private static long reserved;
    static synchronized Lease reserve(long weights,long limit) throws IOException {
        check(weights,1,limit-reserved);
        long cost=2*weights+(256L<<20);
        reserved+=cost;
        return new Lease(cost);
    }

    static final class Lease implements AutoCloseable {
        private long cost;
        private Lease(long cost){this.cost=cost;}
        @Override public void close() {
            synchronized(ModelAdmission.class) {
                reserved-=cost;
                cost=0;
            }
        }
    }
}
