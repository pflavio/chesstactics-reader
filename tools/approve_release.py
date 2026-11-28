"""Sign a GitHub-built APK offline. Only its public signature delta goes into Git."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parent.parent
parser=argparse.ArgumentParser()
parser.add_argument('run_id',type=int)
parser.add_argument('unsigned_apk',type=Path)
parser.add_argument('--key',type=Path,required=True)
parser.add_argument('--password-file',type=Path,required=True)
parser.add_argument('--apksigner',default='apksigner')
args=parser.parse_args()
unsigned=args.unsigned_apk.resolve()
def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()

with tempfile.TemporaryDirectory() as tmp:
    signed=Path(tmp)/'reader.apk'
    patch=Path(tmp)/'public-signature.zst'
    subprocess.run([args.apksigner,'sign','--ks',str(args.key),'--ks-key-alias','reader',
                    '--ks-pass','file:'+str(args.password_file),'--v4-signing-enabled','false',
                    '--out',str(signed),str(unsigned)],check=True)
    check=subprocess.check_output([args.apksigner,'verify','--verbose','--print-certs',str(signed)],text=True)
    cert=re.search(r'^Signer #1 certificate SHA-256 digest: ([0-9a-f]+)$',check,re.M).group(1)
    if cert!=(ROOT/'release/certificate.sha256').read_text().strip():
        raise SystemExit('The certificate does not match the permanent release signer.')
    subprocess.run(['zstd','-q','-12','--patch-from='+str(unsigned),str(signed),'-o',str(patch)],check=True)
    receipt={'run':args.run_id,'unsigned_sha256':digest(unsigned),'signed_sha256':digest(signed),
             'public_signature_delta':base64.b64encode(patch.read_bytes()).decode('ascii')}
    (ROOT/'release/approval.json').write_text(json.dumps(receipt,indent=2)+'\n')
    print('Approved build',args.run_id,'with APK SHA-256',receipt['signed_sha256'])
