"""Capture unedited Android display PNGs. Only the offline sample feed is synthetic."""
import os,subprocess as sp,sys,time,sqlite3,io,hashlib,traceback
from pathlib import Path as P
from xml.etree import ElementTree as ET
def fail(tp,val,tb):
 print('::error::capture '+str(val)[:160]+' at '+str(traceback.extract_tb(tb)[-1].lineno),flush=True)
 sys.__excepthook__(tp,val,tb)
sys.excepthook=fail
pkg=os.environ['pkg']
assert pkg in ['app.bbmtube.player','app.bbmtube.tv']
tv=pkg.endswith('.tv')
prefix='tv-' if tv else 'phone-'
root='/data/user/0/'+pkg
def adb(*args):return sp.check_output(['adb',*args],timeout=28)
def sh(s):return adb('shell',s).decode().strip()
uid=sh('stat -c %u '+root)
db=root+'/databases/bbm.db'
pref=root+'/files/datastore/settings.preferences_pb'
def put(path,content):
 P('input.dat').write_bytes(content)
 adb('push','input.dat','/data/local/tmp/test-input')
 sh(f'cat /data/local/tmp/test-input > {path} && chown {uid}:{uid} {path} && restorecon {path}')
def field(n,s): return bytes([n*8+2,len(s)])+s
def entry(k,v):
 value=field(5,v.encode()) if isinstance(v,str) else bytes([8,int(v)])
 return field(1,field(1,k.encode())+field(2,value))
sh('am force-stop '+pkg)
print('Android heap '+sh('getprop dalvik.vm.heapgrowthlimit'))
adb('pull',root+'/databases','shotdata')
base=adb('exec-out','cat',pref)
con=sqlite3.connect('shotdata/bbm.db')
# Media from FFmpeg's built-in test sources. No controls are drawn into these thumbnails.
samples=[('Coastal light','Ocean Studies','gradients=s=768x432:c0=0x003e72:c1=0x19ccc3:c2=0xfadc8e:c3=0x071b32:n=4:x0=50:y0=20:x1=720:y1=510'),
 ('The colour spectrum','Studio Tests','smptebars=s=768x432'),
 ('Northern lights','Sky Journal','gradients=s=768x432:c0=0x0a0b22:c1=0x79278c:c2=0x20de9b:c3=0x020916:n=4:x0=50:y0=400:x1=740:y1=14'),
 ('After sunset','Evening Studio','gradients=s=768x432:c0=0x2d1429:c1=0xf65835:c2=0xefa83c:c3=0x153767:n=4:x0=40:y0=360:x1=710:y1=5')]
for i,(title,ch,source) in enumerate(samples):
 thumb=root+'/files/sample%d.png'%i
 put(thumb,P('qa312/fixture%d.png'%i).read_bytes())
 url='https://www.youtube.com/channel/Fixture'+str(i)
 t=int(time.time()*1000)
 con.execute('insert into subscriptions(channelUrl,channelId,name,avatar,subscribedAt,lastRefreshed) values(?,?,?,?,?,?)',(url,'Fixture'+str(i),ch,'file://'+thumb,t,t))
 if tv:
  con.execute("insert or replace into history(videoId,title,channelName,channelUrl,thumbnail,durationSec,watchedAt,positionMs,watchCount,isShort) values(?,?,?,?,?,?,?,?,?,?)",('clip%07d'%i,title,ch,url,'file://'+thumb,467+137*i,t-60000*i,72000+16000*i,1,0))
 for j in range(3):
  con.execute('insert into feed(videoId,channelUrl,channelName,title,thumbnail,durationSec,viewCount,uploadedAt,isShort) values(?,?,?,?,?,?,?,?,?)',('clip%07d'%(i+4*j),url,ch,title,'file://'+thumb,467+137*i,17600+i*23600,t-3600000*(1+i+4*j),0))
con.commit()
con.execute('pragma wal_checkpoint(truncate)')
con.close()
put(db,P('shotdata/bbm.db').read_bytes())
sh(f'rm -f {db}-wal {db}-shm')
P('captures').mkdir(exist_ok=True)
modes=['light','dark','amoled']+([] if tv else ['white','cream','mist','off_white','off_blue','off_cream','mustard'])
for mode in modes:
 sh('am force-stop '+pkg)
 time.sleep(1)
 put(pref,base+entry('theme','dark' if mode=='amoled' else mode)+entry('amoled',mode=='amoled')+entry('glass_theme',True)+entry('glass_bar',True)+entry('show_nav_labels',False)+entry('home_feed','subscriptions')+entry('tv_back',{'light':'mist','dark':'night','amoled':'app'}.get(mode,'app')))
 assert 'Status: ok' in sh('am start -W -n '+pkg+'/com.streamtube.app.MainActivity -a android.intent.action.VIEW -d streamtube://open/home')
 time.sleep(9)
 labels=[]
 for retry in range(4):
  try:
   sh('uiautomator dump /sdcard/screens.xml')
   nodes=list(ET.fromstring(adb('exec-out','cat','/sdcard/screens.xml')).iter('node'))
   labels=[str(x.get('text') or x.get('content-desc')) for x in nodes if x.get('package')==pkg]
   if ('Home' in labels or 'Open Home' in labels) and any('Coastal light' in l for l in labels):break
  except Exception:pass
  time.sleep(2)
 print(''+mode+' '+str(labels)[:155])
 assert sh('pidof '+pkg)
 png=adb('exec-out','screencap','-p')
 assert png.startswith(b'\x89PNG')
 P('captures/'+prefix+mode+'.png').write_bytes(png)
 print(('::notice::' if mode in ['light','dark','amoled'] else '')+mode+' original PNG '+hashlib.sha256(png).hexdigest())
 if not tv:
  assert 'Search' in labels and 'Search by voice' in labels, str(labels)[:165]
 sh('am force-stop '+pkg)
put(pref,base+entry('home_feed','subscriptions')+entry('show_nav_labels',False)+entry('glass_bar',True)+entry('mini_player_style','classic'))
if tv:
 assert 'Status: ok' in sh('am start -W -a android.intent.action.SEARCH -p '+pkg+' --es query SkyRemoteTest')
 for attempt in range(6):
  time.sleep(2)
  try:
   sh('uiautomator dump /sdcard/results.xml')
   tree=list(ET.fromstring(adb('exec-out','cat','/sdcard/results.xml')).iter('node'))
   if any(n.get('package')==pkg and 'SkyRemoteTest' in n.get('text','') for n in tree):break
  except Exception:pass
 else:raise AssertionError('TV assistant search result not shown in 1-play')
 print('::notice::TV received a completed system search and displayed the query in 1-play.')
 sh('am force-stop '+pkg)
