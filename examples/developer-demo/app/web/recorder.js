if(new URLSearchParams(location.search).has('record')) document.querySelector('#recorderBar').hidden=false;
let recorder,screenStream,recordedChunks=[];
document.querySelector('#recordScreen').onclick=async()=>{try{
 screenStream=await navigator.mediaDevices.getDisplayMedia({video:{frameRate:24,displaySurface:'browser'},audio:false,preferCurrentTab:true,selfBrowserSurface:'include'});
 recordedChunks=[];const mime=MediaRecorder.isTypeSupported('video/webm;codecs=vp9')?'video/webm;codecs=vp9':'video/webm';
 recorder=new MediaRecorder(screenStream,{mimeType:mime,videoBitsPerSecond:4500000});
 recorder.ondataavailable=e=>{if(e.data.size)recordedChunks.push(e.data)};
 recorder.onstop=()=>{const blob=new Blob(recordedChunks,{type:mime});const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='ExtractPDF4J-screen-recording.webm';a.textContent='Download completed screen recording';document.querySelector('#captureStatus').replaceChildren(a);a.click();screenStream.getTracks().forEach(t=>t.stop());document.querySelector('#stopScreen').disabled=true;document.querySelector('#recordScreen').disabled=false;};
 recorder.start(1000);document.querySelector('#captureStatus').textContent='Recording the shared browser surface';document.querySelector('#stopScreen').disabled=false;document.querySelector('#recordScreen').disabled=true;
 screenStream.getVideoTracks()[0].onended=()=>{if(recorder.state==='recording')recorder.stop()};
}catch(e){document.querySelector('#captureStatus').textContent=e.name+': '+e.message;}};
document.querySelector('#stopScreen').onclick=()=>{if(recorder&&recorder.state==='recording')recorder.stop()};
