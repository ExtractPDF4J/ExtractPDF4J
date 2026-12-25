package com.microservice.extractpdf4j.controller;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController
public final class HealthController {
    @GetMapping("/healthz") public Map<String,String> health(){return Map.of("status","ok");}
}
