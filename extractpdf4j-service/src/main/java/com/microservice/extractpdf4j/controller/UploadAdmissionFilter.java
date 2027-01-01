package com.microservice.extractpdf4j.controller;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Admission occurs before Spring multipart parsing. No document content or caller identifiers are recorded. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+10)
public final class UploadAdmissionFilter extends OncePerRequestFilter {
    private final Semaphore slots;
    private final int capacity;
    private final byte[] key;
    private final boolean metricsEnabled;
    private volatile boolean ready=true;
    private final LongAdder admitted=new LongAdder(), completed=new LongAdder(), authRejected=new LongAdder(),
            oversized=new LongAdder(), busy=new LongAdder(), draining=new LongAdder(), success=new LongAdder(),
            clientError=new LongAdder(), serverError=new LongAdder(), timeouts=new LongAdder(), elapsedNanos=new LongAdder();
    private final AtomicLong maxNanos=new AtomicLong();

    public UploadAdmissionFilter(int max,String secret){this(max,secret,false,false);}
    @Autowired
    public UploadAdmissionFilter(@Value("${extractpdf4j.service.max-concurrent-uploads:2}") int max,
                                 @Value("${extractpdf4j.service.api-key:}") String secret,
                                 @Value("${extractpdf4j.service.require-api-key:false}") boolean requireKey,
                                 @Value("${extractpdf4j.service.metrics-enabled:false}") boolean metricsEnabled){
        if(max<1||max>8||secret==null||secret.length()>1024||((requireKey||metricsEnabled)&&(secret.isBlank()||secret.length()<16)))
            throw new IllegalArgumentException("Invalid upload admission or authentication setting");
        capacity=max;slots=new Semaphore(max);key=secret.getBytes(StandardCharsets.UTF_8);this.metricsEnabled=metricsEnabled;
    }
    boolean authenticated(HttpServletRequest req){
        if(key.length==0)return false;
        Enumeration<String> headers=req.getHeaders("X-API-Key");
        if(headers==null||!headers.hasMoreElements())return false;
        String supplied=headers.nextElement();
        return !headers.hasMoreElements()&&supplied!=null&&supplied.length()<=1024&&MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8));
    }
    boolean metricsEnabled(){return metricsEnabled;}
    boolean ready(){return ready;}
    @EventListener public void availability(AvailabilityChangeEvent<ReadinessState> event){ready=event.getState()==ReadinessState.ACCEPTING_TRAFFIC;}
    @EventListener public void closing(ContextClosedEvent event){ready=false;}

    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        res.setHeader("Cache-Control","no-store");
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("X-Frame-Options","DENY");
        res.setHeader("Referrer-Policy","no-referrer");
        // Protect every POST, including future extraction routes and alternate servlet path mappings.
        if(!req.getMethod().equals("POST")){chain.doFilter(req,res);return;}
        if(key.length>0&&!authenticated(req)){authRejected.increment();error(res,401,"Authentication required");return;}
        if(req.getContentLengthLong()>21L*1024*1024){oversized.increment();error(res,413,"Request too large");return;}
        if(!ready){draining.increment();res.setHeader("Retry-After","3");error(res,503,"Service is draining; retry later");return;}
        if(!slots.tryAcquire()){busy.increment();res.setHeader("Retry-After","3");error(res,429,"OCR capacity reached; retry later");return;}
        admitted.increment(); long started=System.nanoTime(); boolean threw=true;
        try{chain.doFilter(req,res);threw=false;}finally{
            long elapsed=System.nanoTime()-started;elapsedNanos.add(elapsed);maxNanos.accumulateAndGet(elapsed,Math::max);
            int status=res.getStatus();
            if(threw||status>=500)serverError.increment();else if(status>=400)clientError.increment();else if(status>=200&&status<300)success.increment();
            if(status==504)timeouts.increment();
            completed.increment();slots.release();
        }
    }
    Map<String,Object> snapshot(){
        var values=new LinkedHashMap<String,Object>();
        values.put("capacity",capacity);values.put("active",capacity-slots.availablePermits());values.put("ready",ready);
        values.put("admitted",admitted.sum());values.put("completed",completed.sum());values.put("success",success.sum());
        values.put("authenticationRejected",authRejected.sum());values.put("oversizedRejected",oversized.sum());values.put("capacityRejected",busy.sum());
        values.put("drainingRejected",draining.sum());values.put("clientErrors",clientError.sum());values.put("serverErrors",serverError.sum());
        values.put("deadlineExceeded",timeouts.sum());values.put("admittedDurationMillisTotal",elapsedNanos.sum()/1_000_000);values.put("admittedDurationMillisMax",maxNanos.get()/1_000_000);
        return values;
    }
    private static void error(HttpServletResponse response,int status,String message)throws IOException{
        response.setStatus(status);response.setContentType("application/json");response.getWriter().write("{\"error\":\""+message+"\"}");
    }
}
