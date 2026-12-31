"""Tap the actual accessible bounds on the signed build and verify which surface opens."""
import os,re,time,subprocess as sp,traceback,sys
from pathlib import Path
from xml.etree import ElementTree as ET
pkg=os.environ['pkg']
def shell(cmd):
 return sp.check_output(['adb','shell',cmd],timeout=32).decode().strip()
def nodes():
 for attempt in range(4):
  try:
   shell('uiautomator dump /sdcard/targets.xml')
   return list(ET.fromstring(sp.check_output(['adb','exec-out','cat','/sdcard/targets.xml'],timeout=12)).iter('node'))
  except Exception:time.sleep(1)
 raise AssertionError(('could not inspect UI',w,h))
def fail(tp,val,tb):
 print('::error::phone control check '+str(val)[:175]+' line '+str(traceback.extract_tb(tb)[-1].lineno),flush=True)
 sys.__excepthook__(tp,val,tb)
sys.excepthook=fail
def capture(name):
 png=sp.check_output(['adb','exec-out','screencap','-p'])
 assert png.startswith(b'\x89PNG')
 Path('captures/phone-'+name+'.png').write_bytes(png)
def home():
 shell('am force-stop '+pkg)
 assert 'Status: ok' in shell('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/home')
 time.sleep(5)
 for _ in range(5):
  try:
   items=nodes()
   found={}
   foreign=[n.get('package') for n in items if n.get('package') not in [pkg,'com.android.systemui']]
   if foreign and not any(n.get('package')==pkg for n in items):
    print('Window: ',foreign[0])
    if foreign[0]=='com.android.launcher3':
     shell('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/home')
     time.sleep(3)
     continue
   parents={c:n for n in items for c in n}
   labels=('Search','Search by voice','Home','Shorts','Subscriptions','You')
   for item in items:
    name=item.get('content-desc','') or item.get('text','')
    if name not in labels or item.get('package')!=pkg:continue
    # Compose may expose the icon's description on a child of its button.
    action=item
    while action is not None and action.get('clickable')!='true':
     action=parents.get(action)
    if action is None or action.get('package')!=pkg or action.get('enabled')!='true':continue
    rect=tuple(map(int,re.findall(r'-?\d+',action.get('bounds'))))
    if len(rect)!=4:continue
    if name in ('Home','Shorts','Subscriptions','You'):
     # The selected Home tab can be exposed as non-clickable. All four tabs
     # have the same Y coordinates, so use the lowest accessible tab.
     if rect[1]>h and rect[1]>found.get('Home',(0,0))[1]:found['Home']=rect
    else:found[name]=rect
   if len(found)==3:return found
   if _==4:
    for i in items:
     if i.get('package')==pkg and (i.get('content-desc') in labels or 'voice' in i.get('content-desc').lower()):
      print('::notice::'+str((i.get('text')[:21],i.get('content-desc')[:26],i.get('clickable'),i.get('enabled'),i.get('bounds'))))
    capture(f'{w}x{h}')
  except (ET.ParseError,sp.TimeoutExpired):pass
  time.sleep(2)
 raise AssertionError((w,h,found))
# Isolated emulator only. Test the app's voice UI past the first-run system prompt.
if 'android.permission.RECORD_AUDIO' in shell('dumpsys package '+pkg):
 shell('pm grant '+pkg+' android.permission.RECORD_AUDIO')
try:
 for w,h in [(320,480),(360,380),(640,280),(800,640),(412,860)]:
  shell('am force-stop '+pkg)
  shell('input keyevent KEYCODE_HOME')
  time.sleep(3)
  shell(f'wm density 320; wm size {w*2}x{h*2}; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard')
  time.sleep(5)
  for key in ('Search','Search by voice'):
   buttons=home()
   if key=='Search':capture(f'{w}x{h}')
   x,y,r,b=buttons[key]
   assert min(r-x,b-y)>=94 and x>=0 and y>=0 and r<=w*2 and b<=min(h*2,buttons['Home'][1]), (w,h,buttons)
   X,Y,R,B=buttons['Search' if key=='Search by voice' else 'Search by voice']
   assert R<=x or X>=r or B<=y or Y>=b,buttons
   shell(f'input tap {(x+r)//2} {(y+b)//2}')
   time.sleep(1.4)
   for _ in range(4):
    tree=nodes()
    text=' '.join((n.get('text','')+' '+n.get('content-desc','')) for n in tree)
    if key=='Search':
     if any(n.get('package')==pkg and n.get('class','').endswith('EditText') for n in tree):break
    elif any(x in text for x in ['Hey Sky','Voice search','Listening',"Didn't catch","Say what you"]):break
    time.sleep(1)
   else:raise AssertionError((key,w,h,buttons,text[:56]))
   if w==412 and key=='Search':capture('sky')
   assert shell('pidof '+pkg)
  print('::notice::Confirmed both controls at',w,h,buttons,flush=True)
 print('::notice::Both Search and Voice opened on 320x480, 360x380, 640x280, 800x640, 412x860 dp. Bounds and separation verified.')
finally:
 shell('am force-stop '+pkg)
 shell('wm size 1080x2250;wm density 440')
 time.sleep(2)
