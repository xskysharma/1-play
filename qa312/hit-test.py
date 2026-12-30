"""Tap the actual accessible bounds on the signed build and verify which surface opens."""
import os,re,time,subprocess as sp,traceback,sys
from xml.etree import ElementTree as ET
pkg=os.environ['pkg']
def shell(cmd):
 return sp.check_output(['adb','shell',cmd],timeout=32).decode().strip()
def nodes():
 shell('uiautomator dump /sdcard/targets.xml')
 return list(ET.fromstring(shell('cat /sdcard/targets.xml')).iter('node'))
def fail(tp,val,tb):
 print('::error::phone control check '+str(val)[:175]+' line '+str(traceback.extract_tb(tb)[-1].lineno),flush=True)
 sys.__excepthook__(tp,val,tb)
sys.excepthook=fail
def home():
 shell('am force-stop '+pkg)
 assert 'Status: ok' in shell('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/home')
 time.sleep(5)
 for _ in range(5):
  try:
   items=nodes()
   found={}
   for item in items:
    name=item.get('content-desc','')
    if name in ('Search','Search by voice','Home') and item.get('package')==pkg and item.get('enabled')=='true' and item.get('clickable')=='true':
     found[name]=tuple(map(int,re.findall(r'-?\d+',item.get('bounds'))))
   if len(found)==3:return found
  except (ET.ParseError,sp.TimeoutExpired):pass
  time.sleep(2)
 raise AssertionError((w,h,found))
try:
 for w,h in [(320,480),(360,380),(640,280),(800,640),(412,860)]:
  shell(f'wm density 320;wm size {w*2}x{h*2}')
  time.sleep(2)
  for key in ('Search','Search by voice'):
   buttons=home()
   x,y,r,b=buttons[key]
   assert min(r-x,b-y)>=94 and x>=0 and y>=0 and r<=w*2 and b<=min(h*2,buttons['Home'][1]), (w,h,buttons)
   X,Y,R,B=buttons['Search' if key=='Search by voice' else 'Search by voice']
   assert R<=x or X>=r or B<=y or Y>=b,buttons
   shell(f'input tap {(x+r)//2} {(y+b)//2}')
   time.sleep(1.4)
   for _ in range(4):
    tree=nodes()
    text=' '.join(n.get('text','') for n in tree)
    if key=='Search':
     if any(n.get('package')==pkg and n.get('class','').endswith('EditText') for n in tree):break
    elif any(x in text for x in ['Hey Sky','Voice search','Listening',"Didn't catch","Say what you"]):break
    time.sleep(1)
   else:raise AssertionError((key,w,h,buttons,text[:56]))
   assert shell('pidof '+pkg)
  print('Confirmed both controls at',w,h,buttons,flush=True)
 print('::notice::Both Search and Voice opened on 320x480, 360x380, 640x280, 800x640, 412x860 dp. Bounds and separation verified.')
finally:
 shell('am force-stop '+pkg)
 shell('wm size 1080x2250;wm density 440')
 time.sleep(2)
