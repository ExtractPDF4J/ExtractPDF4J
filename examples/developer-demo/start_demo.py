#!/usr/bin/env python3
"""Install the official CLI, check runtime tools, and open the local app."""
import pathlib,subprocess,sys,shutil,os,webbrowser,threading
ROOT=pathlib.Path(__file__).resolve().parent
if not shutil.which('java'):
 sys.exit('Java is missing. Install Java 17+ and reopen the terminal.')
if not shutil.which('tesseract'):
 print('Tesseract is missing: STREAM works, but OCRSTREAM requires Tesseract with English language data.')
subprocess.run([sys.executable,str(ROOT/'app/setup_engine.py')],check=True)
port=os.environ.get('PORT','8765')
threading.Timer(1.5,lambda:webbrowser.open('http://127.0.0.1:'+port)).start()
try:subprocess.run([sys.executable,str(ROOT/'app/server.py')],check=True)
except KeyboardInterrupt:pass
