package com.microservice.extractpdf4j.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class UploadAdmissionFilterTest {
    static final String KEY="fixture-long-not-secret";
    private static MockHttpServletRequest request(String key){
        var req=new MockHttpServletRequest("POST","/api/extract/document");
        if(key!=null)req.addHeader("X-API-Key",key);
        return req;
    }
    @Test void requiredKeyAndMetricsFailClosed(){
        assertThrows(IllegalArgumentException.class,()->new UploadAdmissionFilter(1,"",true,false));
        assertThrows(IllegalArgumentException.class,()->new UploadAdmissionFilter(1,"short",false,true));
        assertDoesNotThrow(()->new UploadAdmissionFilter(1,"",false,false));
    }
    @Test void rejectsDuplicateHeadersBeforeChainAndNoStore()throws Exception{
        var filter=new UploadAdmissionFilter(1,KEY,true,true); var req=request(KEY);req.addHeader("X-API-Key","other");
        var res=new MockHttpServletResponse();
        filter.doFilter(req,res,(r,s)->fail("must not admit"));
        assertEquals(401,res.getStatus());assertEquals("no-store",res.getHeader("Cache-Control"));assertEquals(1L,filter.snapshot().get("authenticationRejected"));
    }
    @Test void capacityTimeoutRecoveryAndDrainingCounters()throws Exception{
        var filter=new UploadAdmissionFilter(1,KEY,true,true);
        var res=new MockHttpServletResponse();var called=new AtomicBoolean();
        filter.doFilter(request(KEY),res,(r,s)->{
            var rejected=new MockHttpServletResponse();filter.doFilter(request(KEY),rejected,(a,b)->fail("must not admit"));
            assertEquals(429,rejected.getStatus());assertEquals("3",rejected.getHeader("Retry-After"));
            assertEquals(1,filter.snapshot().get("active"));res.setStatus(504);
        });
        filter.doFilter(request(KEY),new MockHttpServletResponse(),(r,s)->called.set(true));assertTrue(called.get());
        filter.availability(new AvailabilityChangeEvent<>(this,ReadinessState.REFUSING_TRAFFIC));
        var rejected=new MockHttpServletResponse();filter.doFilter(request(KEY),rejected,(r,s)->fail("must drain"));
        assertEquals(503,rejected.getStatus());assertEquals(2L,filter.snapshot().get("admitted"));
        assertEquals(2L,filter.snapshot().get("completed"));assertEquals(1L,filter.snapshot().get("capacityRejected"));
        assertEquals(1L,filter.snapshot().get("deadlineExceeded"));assertEquals(1L,filter.snapshot().get("drainingRejected"));
        assertEquals(0,filter.snapshot().get("active"));
    }
    @Test void metricsAreExplicitlyEnabledAndProtected(){
        var disabled=new HealthController(new UploadAdmissionFilter(1,""));assertEquals(404,disabled.metrics(request(null)).getStatusCode().value());
        var enabled=new HealthController(new UploadAdmissionFilter(1,KEY,true,true));
        assertEquals(401,enabled.metrics(request(null)).getStatusCode().value());
        assertEquals(200,enabled.metrics(request(KEY)).getStatusCode().value());
        assertEquals(200,enabled.readiness().getStatusCode().value());
    }
}
