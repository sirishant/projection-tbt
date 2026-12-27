"""Generate a Creta-specific variant of the existing HMG-API navigation module.
Requires the matching private stock reference for local SDK verification.
"""
import argparse, hashlib, subprocess as sp
from pathlib import Path
from tempfile import TemporaryDirectory
here=Path(__file__).resolve().parent
recipes=here.parents[1]/'recipes'
cli=argparse.ArgumentParser(description=__doc__)
cli.add_argument('receiver',type=Path)
cli.add_argument('--write',action='store_true',help='regenerate instead of comparing')
args=cli.parse_args()
stock=args.receiver.read_bytes()
if hashlib.md5(stock).hexdigest()!='48ee793af8b86052503b8c952b034731':
    raise SystemExit("Requires the matching 260902 receiver")
src=(recipes/'aa-tbt-48ee793a.recipe').read_text().splitlines()
data=bytearray.fromhex(next(l.split()[2] for l in src if l.startswith('segment ')))
if hashlib.sha256(data).hexdigest()!='c2c4be0939099d55183d268f1ba776afb47597942aff2a7f3d987dffe51b253f':
    raise SystemExit('Unexpected base recipe')
with TemporaryDirectory() as d:
    def assemble(source):
        sp.run(['llvm-mc','-triple=thumbv7-linux-androideabi','-filetype=obj','-o',d+'/p.o'],input=source.encode(),check=True)
        if 'R_ARM_' in sp.check_output(['llvm-readelf','-r',d+'/p.o'],text=True):
            raise SystemExit('Unresolved ARM relocations')
        sp.run(['llvm-objcopy','-O','binary','--only-section=.text',d+'/p.o',d+'/p.bin'],check=True)
        return Path(d+'/p.bin').read_bytes()
    mod=assemble((here/'profile.S').read_text())
    sym={l.split()[-1]:int(l.split()[0],16) for l in sp.check_output(['llvm-nm',d+'/p.o'],text=True).splitlines() if l.split()}
    for start,size in [(0x7fc,2),(0x854,4),(0x910,6)]: data[start:start+size]=mod[start:start+size]
    data+=mod[len(data):]
    def thumb(s): return assemble('.syntax unified\n.thumb\n'+s+'\n')
    # Keep the two bytes for message type 1. Send major 6 and minor 0.
    updates={0xb1a2e:thumb('movs r6,#6'),0xb1a3a:thumb('strb r6,[r0,#3]'),
             0xb1a3e:thumb('strb r5,[r0,#5]'),
             0xb1a50:thumb('str r6,[sp]\nstr r5,[sp,#4]'),
             # GAL 5+ audio is ackless. Leave the separate video ACK path unchanged.
             0xa9950:thumb('movs r0,#0\nbx lr')}
text=['# Creta 260902 GAL 6.0, Android Auto TBT and EV forecasts','id creta-gal6',next(x for x in src if x.startswith('file '))]
for off,size in [(0xb1a1c,72),(0xb6808,36),(0x144eea,33),(0xa9950,22),(0xb50ec,0x2ac)]:
    text.append('verify %s %d %s -'%(hex(off),size,hashlib.md5(stock[off:off+size]).hexdigest()))
text+=['segment 0x1c4120 '+data.hex()]+[x for x in src if x.startswith('rel32 ')]
for i,tgt in enumerate([0xb5345,0xb52e3,0xb532d]):
    text.append('rel32 %s %s %s'%(hex(sym['links']+4*i),hex(sym['links']),hex(tgt)))
text.extend(x for x in src if x.startswith(('branch ','patch 0x144')))
text+=['branch 0xb513a '+hex(sym['media'])]
text+=['patch '+hex(off)+' '+b.hex() for off,b in updates.items()]
recipe=recipes/'creta-gal6.recipe'
output=('\n'.join(text)+'\n').encode()
if args.write:
    recipe.write_bytes(output)
elif recipe.read_bytes()!=output:
    raise SystemExit("Generated profile differs from checked-in recipe")
else:
    print("Matched Creta GAL 6.0 profile byte for byte")
