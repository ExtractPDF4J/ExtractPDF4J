package com.microservice.extractpdf4j.controller;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.Semaphore;

/** Admission occurs before Spring multipart parsing, so busy requests cannot consume upload disk.
 * The optional operator-provisioned key is never logged. Public deployments also need an edge rate limit.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+10)
public final class UploadAdmissionFilter extends OncePerRequestFilter {
    private final Semaphore slots;
    private final byte[] key;
    public UploadAdmissionFilter(@Value("${extractpdf4j.service.max-concurrent-uploads:2}") int max,
                                 @Value("${extractpdf4j.service.api-key:}") String secret){
        if(max<1||max>8)throw new IllegalArgumentException("Invalid upload admission setting");
        slots=new Semaphore(max);key=secret.getBytes(StandardCharsets.UTF_8);
    }
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        res.setHeader("Cache-Control","no-store");
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("X-Frame-Options","DENY");
        res.setHeader("Referrer-Policy","no-referrer");
        if(!req.getMethod().equals("POST")||!req.getServletPath().startsWith("/api/extract")){
            chain.doFilter(req,res);return;
        }
        if(key.length>0){
            String supplied=req.getHeader("X-API-Key");
            if(supplied==null||supplied.length()>1024||!MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8))){
                error(res,401,"Authentication required");return;
            }
        }
        if(req.getContentLengthLong()>21L*1024*1024){error(res,413,"Request too large");return;}
        if(!slots.tryAcquire()){res.setHeader("Retry-After","3");error(res,429,"OCR capacity reached; retry later");return;}
        try{chain.doFilter(req,res);}finally{slots.release();}
    }
    private static void error(HttpServletResponse response,int status,String message)throws IOException{
        response.setStatus(status);response.setContentType("application/json");response.getWriter().write("{\"error\":\""+message+"\"}");
    }
}
