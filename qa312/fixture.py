import os,sqlite3,subprocess,time,sys,pathlib
pkg=os.environ['pkg']
root='/data/user/0/'+pkg
db=root+'/databases'
pref=root+'/files/datastore/settings.preferences_pb'
seed=sys.argv[1]=='seed'
def adb(*args):
    return subprocess.check_output(['adb',*args],timeout=60)
def shell(cmd):
    return adb('shell',cmd).decode().strip()
def check(ok,label):
    if not ok:
        print('::error::'+label,flush=True)
        raise SystemExit(1)
def start():
    result=shell('am start -W -n '+pkg+'/com.streamtube.app.MainActivity')
    check('Status: ok' in result,'MainActivity launch failed '+result[:110])
    time.sleep(10)
    check(shell('pidof '+pkg+' || true'),'App stopped after launch')
    shell('am force-stop '+pkg)
    time.sleep(1)
def snapshot(name):
    adb('pull',db,name)
    con=sqlite3.connect(name+'/bbm.db')
    return con
def field(n,s):
    return bytes([n*8+2,len(s)])+s
def entry(name,value):
    return field(1,field(1,name)+field(2,field(5,value)))
settings=entry(b'region',b'AU')+entry(b'content_language',b'en')+entry(b'theme',b'dark')
pairs=[(b'region',b'AU'),(b'content_language',b'en'),(b'theme',b'dark')]
if os.environ['profile']=='phone-34-311':
    pairs.append((b'mini_player_style', b'classic'))
    settings+=entry(*pairs[-1])
def check_data(name):
    con=snapshot(name)
    check(con.execute('pragma integrity_check').fetchone()==('ok',),'SQLite integrity failure')
    check(con.execute("select positionMs,watchCount from history where videoId='test309case'").fetchone()==(93000,3),'History or playback position lost')
    check(con.execute("select name from playlists where id=1309").fetchone()==('Upgrade sample',),'Playlist not preserved')
    check(con.execute("select name from subscriptions where channelId='test309'").fetchone()==('Sample channel',),'Subscription not preserved')
    con.close()
    values=adb('exec-out','cat',pref)
    for k,v in pairs:
        check(entry(k,v) in values,'Setting missing '+k.decode())
uid=shell('stat -c %u '+root)
version=os.environ['oldver'] if seed else '3.0.12'
check('versionName='+version in shell('dumpsys package '+pkg),'Installed version mismatch')
if seed:
    pathlib.Path('original.uid').write_text(uid)
    start()
    con=snapshot('old')
    con.execute("insert into history(videoId,title,channelName,channelUrl,thumbnail,durationSec,watchedAt,positionMs,watchCount,isShort) values('test309case','History sample','Sample channel','','',240,1750000000000,93000,3,0)")
    con.execute("insert into playlists(id,name,createdAt,updatedAt,system) values(1309,'Upgrade sample',1750000000000,1750000001000,0)")
    con.execute("insert into subscriptions(channelUrl,channelId,name,avatar,subscribedAt,lastRefreshed) values('https://www.youtube.com/channel/test309','test309','Sample channel',null,1750000000000,0)")
    con.commit()
    con.execute('pragma wal_checkpoint(truncate)')
    con.close()
    adb('push','old/bbm.db','/data/local/tmp/fixture.db')
    shell(f'cat /data/local/tmp/fixture.db > {db}/bbm.db && rm -f {db}/bbm.db-shm {db}/bbm.db-wal')
    shell(f'mkdir -p {root}/files/datastore && chown {uid}:{uid} {root}/files/datastore')
    pathlib.Path('settings.pb').write_bytes(settings)
    adb('push','settings.pb','/data/local/tmp/settings.pb')
    shell(f'cat /data/local/tmp/settings.pb >> {pref} && chown {uid}:{uid} {pref} && restorecon -R {root}/files/datastore')
    # Existing install has already completed the one-time welcome screen.
    welcome=root+'/shared_prefs/oneplay_welcome.xml'
    pathlib.Path('seen.xml').write_text('<map><boolean name="seen_3" value="true"/></map>')
    adb('push','seen.xml','/data/local/tmp/seen.xml')
    shell(f'mkdir -p {root}/shared_prefs && cat /data/local/tmp/seen.xml > {welcome} && chown {uid}:{uid} {root}/shared_prefs {welcome} && restorecon {welcome}')
    start()
    check_data('before')
else:
    check(uid==pathlib.Path('original.uid').read_text(),'Application UID changed')
    check_data('installed')
    start()
    check_data('after')
print('Verified settings and library data on '+version,flush=True)
