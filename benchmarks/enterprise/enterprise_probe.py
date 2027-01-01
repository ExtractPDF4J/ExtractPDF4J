#!/usr/bin/env python3
"""First-party loopback checks for authenticated metrics, isolation, exact per-page fields and cleanup.
No real documents, upload to third parties, or production service targeting.
"""
import argparse
import io
import json
import os
import time
from PIL import Image, ImageDraw, ImageFont
from probe import fixture,loopback,multipart,request,valid_invoice
from load_profile import correct_fields,workload

def explicit_currency_fixture():
    image=Image.new("RGB",(1150,780),"white");draw=ImageDraw.Draw(image)
    font=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",34)
    for i,line in enumerate(["TAX INVOICE","Invoice Number: LOAD-7319","Invoice Date: 2026-12-20","Currency: NZD","Subtotal: NZD 50.00","GST: NZD 7.50","Total: NZD 57.50"]):
        draw.text((45,35+i*94),line,fill="black",font=font)
    result=io.BytesIO();image.save(result,format="PNG");return result.getvalue()

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("base_url");p.add_argument("--expect-timeout",action="store_true");a=p.parse_args()
    base=loopback(a.base_url);url=base+"/api/extract/document"
    key=os.environ["EXTRACTPDF4J_TEST_API_KEY"]; headers={"X-API-Key":key}
    assert request(base+"/healthz")[0]==200
    assert request(base+"/readyz")[0]==200
    assert request(base+"/internal/metrics")[0]==401
    def metrics():
        code,h,b=request(base+"/internal/metrics",headers=headers)
        assert code==200 and h["cache-control"]=="no-store"
        result=json.loads(b);assert "active" in result and "completed" in result
        return result
    def wait_idle():
        # HTTP bytes can reach the client before the admission filter's
        # finally block accounts for completion and releases its slot.
        # Wait for observed quiescence, not a retry of any failed request.
        deadline=time.monotonic()+5
        while True:
            snapshot=metrics()
            if snapshot["active"]==0 and snapshot["admitted"]==snapshot["completed"]:
                return snapshot
            if time.monotonic()>=deadline:
                raise AssertionError("OCR admission did not quiesce")
            time.sleep(.02)
    def submit(*args,**kwargs):
        wait_idle()
        return multipart(*args,**kwargs)
    before=wait_idle();png,pdf=fixture()
    # Deliberately duplicate a header over a loopback-only request (no credentials in logs).
    import http.client,urllib.parse
    u=urllib.parse.urlparse(base);c=http.client.HTTPConnection(u.hostname,u.port or 80,timeout=10)
    c.putrequest("POST",u.path.rstrip("/")+"/api/extract/document");c.putheader("X-API-Key",key);c.putheader("X-API-Key","incorrect");c.putheader("Content-Length","0");c.endheaders();r=c.getresponse();assert r.status==401;r.read();c.close()
    if a.expect_timeout:
        # CI supplies a deterministic sleeping OCR subprocess and short server deadline.
        code,h,b=submit(url,png,key=key)
        assert code==504 and h.get("cache-control")=="no-store",(code,b[:200])
        code,h,b=submit(url,png,key=key);assert code==200 and valid_invoice(b),(code,b[:200])
    else:
        for name,source,filename,truth in workload(extended=True)[-2:]:
            code,h,b=submit(url,source,filename,key=key)
            assert code==200 and h.get("cache-control")=="no-store" and correct_fields(b,truth),(name,code)
        code,h,b=submit(url,png,key=key);assert code==200 and valid_invoice(b)
        code,h,b=submit(url,png,key=key,format="business")
        assert code==200 and h.get("cache-control")=="no-store",(code,b[:200])
        business=json.loads(b);assert business["schemaVersion"]==1 and business["source"]["evidence"]
        claims=[f for scope in business["scopes"] for f in scope["fields"]]
        # A bare dollar sign does not identify a currency. Preserve the strict abstention rather
        # than silently promote the legacy field or assign a currency guessed from the deployment.
        total=[f["assertion"] for f in claims if f["role"]=="total"]
        assert len(total)==1 and total[0]["state"]=="UNRESOLVED" and total[0].get("candidateNotAsserted")=="$57.50" and total[0].get("evidenceRefs"),total
        code,h,b=submit(url,explicit_currency_fixture(),key=key,format="business")
        assert code==200 and h.get("cache-control")=="no-store",(code,b[:200])
        explicit=json.loads(b);claims=[f for scope in explicit["scopes"] for f in scope["fields"]]
        total=[f["assertion"] for f in claims if f["role"]=="total" and f["assertion"].get("state")=="OBSERVED"]
        assert any(v.get("observedText")=="NZD 57.50" and v.get("evidenceRefs") and v.get("page")==1 and len(v.get("sourceBox",[]))==4 for v in total),total
        code,h,b=submit(url,b"malformed","bad.pdf",key=key);assert code==422
        # Recovery after a child error; backwards-compatible CSV route also stays isolated.
        code,h,b=submit(url,png,key=key);assert code==200 and valid_invoice(b)
        code,h,b=submit(base+"/api/extract",pdf,"fictional.pdf",key=key);assert code==200 and b"LOAD-7319" in b and b"$57.50" in b,(code,b[:200])
    after=wait_idle()
    assert after["active"]==0 and after["admitted"]==after["completed"]
    assert after["authenticationRejected"]>before["authenticationRejected"]
    if a.expect_timeout:
        assert after["deadlineExceeded"]==before["deadlineExceeded"]+1 and after["success"]==before["success"]+1
    else:assert after["success"]>=before["success"]+7 and after["clientErrors"]>=before["clientErrors"]+1
    print(json.dumps({"status":"passed","synthetic":True,"timeout_test":a.expect_timeout,"before":before,"after":after},indent=2))
if __name__=="__main__":main()
