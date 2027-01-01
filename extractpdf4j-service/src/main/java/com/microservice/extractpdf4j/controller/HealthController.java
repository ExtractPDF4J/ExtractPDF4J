package com.microservice.extractpdf4j.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
public final class HealthController {
    private final UploadAdmissionFilter admission;
    public HealthController(UploadAdmissionFilter admission){this.admission=admission;}
    @GetMapping("/healthz") public Map<String,String> health(){return Map.of("status","ok");}
    /** Readiness reflects lifecycle, not instantaneous slot occupancy. Capacity is reported through 429. */
    @GetMapping("/readyz") public ResponseEntity<Map<String,String>> readiness(){
        boolean ready=admission.ready();
        return ResponseEntity.status(ready?200:503).body(Map.of("status",ready?"ready":"draining"));
    }
    /** Disabled by default; when enabled, startup requires a key and every read requires authentication. */
    @GetMapping("/internal/metrics") public ResponseEntity<Map<String,Object>> metrics(HttpServletRequest request){
        if(!admission.metricsEnabled())return ResponseEntity.notFound().build();
        if(!admission.authenticated(request))return ResponseEntity.status(401).body(Map.of("error","Authentication required"));
        return ResponseEntity.ok(admission.snapshot());
    }
}
