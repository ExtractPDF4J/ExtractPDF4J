#!/usr/bin/env python3
"""Download the official, checksum-pinned Java CLI. No Maven build required."""
import hashlib,pathlib,urllib.request,os,sys
ROOT=pathlib.Path(__file__).resolve().parent
URL='https://repo.maven.apache.org/maven2/io/github/extractpdf4j/extractpdf4j-cli/2.3.1/extractpdf4j-cli-2.3.1.jar'
EXPECTED='dbffa579544b6ee20665dbbe3e34ebb0c1986bac6ba3851ce40b34117f6a6fed'
def digest(p):
 h=hashlib.sha256()
 with p.open('rb') as f:
  for b in iter(lambda:f.read(1024*1024),b''): h.update(b)
 return h.hexdigest()
def main():
 target=ROOT/'engine'/'extractpdf4j-cli.jar';target.parent.mkdir(exist_ok=True)
 if target.is_file() and digest(target)==EXPECTED: print('Engine already installed and verified.');return
 print('Downloading official ExtractPDF4J 2.3.1 CLI (about 444 MiB). This includes native libraries for multiple platforms.',flush=True)
 part=target.with_suffix('.download')
 try:
  with urllib.request.urlopen(URL,timeout=180) as response,part.open('wb') as out:
   total=0;step=0
   while True:
    data=response.read(1024*1024)
    if not data:break
    out.write(data);total+=len(data)
    if total//(50*1024*1024)>step:step=total//(50*1024*1024);print(f'  {total//(1024*1024)} MiB downloaded',flush=True)
  if digest(part)!=EXPECTED:raise RuntimeError('Checksum mismatch. Download was not installed.')
  os.replace(part,target);print('Java engine verified and installed.')
 except Exception:
  part.unlink(missing_ok=True);raise
if __name__=='__main__':
 try:main()
 except Exception as e:print('Setup failed:',e,file=sys.stderr);sys.exit(1)
