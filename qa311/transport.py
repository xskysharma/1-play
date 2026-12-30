"""Receive a sealed, per-job binary delta in an ephemeral hosted runner."""
from ctypes import CDLL, create_string_buffer
from ctypes.util import find_library
from pathlib import Path as P
import subprocess as sp, base64, os, time
lib=CDLL(find_library('sodium'))
assert lib.sodium_init()>=0
pk,sk=create_string_buffer(32),create_string_buffer(32)
assert lib.crypto_box_keypair(pk,sk)==0
run=os.environ['GITHUB_RUN_ID']
branch=os.environ['GITHUB_REF_NAME']
fixture=os.environ['profile']
ident=run+'-'+os.environ['GITHUB_RUN_ATTEMPT']+'-'+fixture
url='repos/xskysharma/1-play/contents/qa311/'
for n in range(12):
    proc=sp.run(['gh','api','-X','PUT',url+ident+'.pub','-f','branch='+branch,'-f','message=Temporary public transport key for '+ident,'-f','content='+base64.b64encode(pk.raw).decode()],capture_output=True)
    if proc.returncode==0:break
    time.sleep(3)
else:raise RuntimeError('Unable to post temporary public key')
for _ in range(80):
    result=sp.run(['gh','api',url+ident+'.sealed?ref='+branch,'-H','Accept: application/vnd.github.raw+json'],capture_output=True)
    if result.returncode==0:break
    time.sleep(10)
else: raise RuntimeError('No encrypted delta was delivered')
ct=result.stdout
assert 48<len(ct)<1000000
patch=create_string_buffer(len(ct)-48)
assert lib.crypto_box_seal_open(patch,ct,len(ct),pk.raw,sk.raw)==0
P('android.zst').write_bytes(patch.raw)
