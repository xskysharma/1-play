import traceback
def fail(tp,val,tb):
 print('::error::'+str(val)[:180]+' at '+str(traceback.extract_tb(tb)[-1].lineno),flush=True)
 sys.__excepthook__(tp,val,tb)
import os,subprocess as sp,sys,time,sqlite3,io,re
from PIL import Image
from xml.etree import ElementTree as ET
def adb(*args):return sp.check_output(['adb',*args],timeout=55)
def sh(s):return adb('shell',s).decode().strip()
sys.excepthook=fail
pkg=os.environ['pkg']
root='/data/user/0/'+pkg
def notice(msg):print('::notice::'+str(msg)[:235],flush=True)
def check(ok,msg):
 if not ok:print('::error::'+msg[:250],flush=True);sys.exit(1)
def nodes():
 for i in range(3):
  try:
   sh('uiautomator dump /sdcard/qa.xml')
   return [n for n in ET.fromstring(adb('exec-out','cat','/sdcard/qa.xml')).iter('node') if n.get('package')==pkg]
  except Exception:time.sleep(1)
 return []
def labels(nn):return [n.get('text') or n.get('content-desc') for n in nn if n.get('text') or n.get('content-desc')]
def frame():
 im=Image.open(io.BytesIO(adb('exec-out','screencap','-p'))).convert('RGB').resize((80,48))
 pixels=list(im.getdata())
 return [sum(v[i]>135 and v[(i+1)%3]<65 and v[(i+2)%3]<65 for v in pixels) for i in range(3)]
def check_frames():
 seen=set(); t=time.monotonic()+22
 while time.monotonic()<t:
  counts=frame()
  for i,c in enumerate(counts):
   if c>=160:seen.add(i)
  if len(seen)==3:return True
  time.sleep(.24)
 return False
sh('am force-stop '+pkg)
time.sleep(2)
uid=sh('stat -c %u '+root)
db=root+'/databases/bbm.db'
adb('pull',root+'/databases','playdata')
con=sqlite3.connect('playdata/bbm.db')
file=root+'/files/probe.mp4'
con.execute("insert into downloads(videoId,title,channelName,thumbnail,durationSec,audioOnly,qualityLabel,status,progress,totalBytes,filePath,contentUri,mimeType,createdAt,plan) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",('ColorTest31','Color motion test','Local fixture','',120,0,'360p','done',1.,os.path.getsize('probe.mp4'),file,'file://'+file,'video/mp4',int(time.time()*1000),''))
con.commit()
con.execute('pragma wal_checkpoint(truncate)')
con.close()
adb('push','playdata/bbm.db','/data/local/tmp/testdata.db')
adb('push','probe.mp4','/data/local/tmp/probe.mp4')
sh(f'cat /data/local/tmp/testdata.db > {db} && rm -f {db}-wal {db}-shm && cat /data/local/tmp/probe.mp4 > {file} && chown {uid}:{uid} {file} && restorecon {file}')
sh('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/downloads')
time.sleep(7)
pid=sh('pidof '+pkg)
check(pid,'No process after opening Downloads')
for i in range(7):
 nn=nodes()
 item=next((n for n in nn if 'Color motion' in str(n.attrib)),None)
 if item is not None:break
 if i==1:sh('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/downloads')
 if i>=2:
  print('Current controls: '+str(labels(nn))[:170])
  if os.environ['device']=='tv':
   sh('input keyevent KEYCODE_DPAD_DOWN');time.sleep(1);continue
  w,h=Image.open(io.BytesIO(adb('exec-out','screencap','-p'))).size
  sh(f'input swipe {w//2} {h*4//5} {w//2} {h//3} 350')
 time.sleep(.8)
check(item is not None,'Download missing: '+str(labels(nn)))
a,b,c,d=map(int,re.findall(r'\d+',item.get('bounds')))
sh(f'input tap {(a+c)//2} {(b+d)//2}')
ok=check_frames()
if not ok:
 notice(sh('logcat -d --pid='+pid+' | grep -E "Exception|Error|Failed" | tail -2'))
 notice(sh("dumpsys media_session | grep -i 'state=PlaybackState' | head -1"))
 check(False,'Three decoded colors not seen: '+str(labels(nodes())))
check(sh('pidof '+pkg)==pid,'Process changed during local playback')
notice('All three expected colors rendered by actual installed app from generated H.264 sample')
if os.environ['device']=='phone':
 sh('input keyevent KEYCODE_HOME');time.sleep(4)
 pinned=lambda:any('mode=pinned' in x and (pkg in x or ' A=' in x or 'Task{' in x) for x in sh('dumpsys activity activities').splitlines())
 if not pinned():notice(sh('dumpsys activity activities | grep -i pinned | head -3'))
 check(pinned(),'Missing system PiP with sample playing')
 sh('am start -W -n '+pkg+'/com.streamtube.app.MainActivity --ez open_player true')
 time.sleep(3)
 check(not pinned() and sh('pidof '+pkg)==pid,'Did not restore from PiP')
 check(check_frames(),'Did not resume playback after PiP')
 check('Portrait' in sh('dumpsys activity activities') or Image.open(io.BytesIO(adb('exec-out','screencap','-p'))).height>1080,'Watch page still in landscape')
 notice('PiP pinned, restored to portrait and continued rendering video in same process')
 sh('input keyevent KEYCODE_BACK')
 time.sleep(3)
 doc=labels(nodes())
 check('Close' in doc and ('Pause' in doc or 'Play' in doc),'Dock after Back: '+str(doc[-12:]))
 from pathlib import Path
 Path('captures/phone-dock.png').write_bytes(adb('exec-out','screencap','-p'))
 sh('am start -W -n '+pkg+'/com.streamtube.app.MainActivity --ez open_player true')
 time.sleep(2)
 check(sh('pidof '+pkg)==pid and check_frames(),'Did not continue after expanding dock')
 notice('Dock displayed in classic mode, expanded, and continued rendering in the same process.')
else:
 sh('input keyevent KEYCODE_DPAD_CENTER');time.sleep(1)
 sh('input keyevent KEYCODE_DPAD_RIGHT');time.sleep(2)
 sh('input keyevent KEYCODE_BACK');time.sleep(2)
 check(sh('pidof '+pkg)==pid and nodes(),'TV process or focus lost after OK/Right/Back')
 notice('OK, Right, Back handled with TV app still foreground')
