"""Desktop CPU comparison, not an Android latency measurement. Arguments are
the 0.6.6 source ZIP, the Skiko jar directory and a new output directory.
"""
from pathlib import Path
import csv, hashlib, io, os, re, statistics, subprocess, sys, tempfile, zipfile

src, jars, output = (Path(s).resolve() for s in sys.argv[1:4])
root = Path(__file__).resolve().parents[2]
package = 'app/src/main/java/io/github/shnublic/grafit/'
java = Path(os.environ['JAVA_HOME']) / 'bin/java'
lib = Path(os.environ['GRADLE_HOME']) / 'lib'
def verify(data, expected):
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f'Expected SHA-256 {expected}')
    return data

awt = jars / 'skiko-awt.jar'
native = jars / 'skiko-awt-runtime-windows-x64.jar'
verify(awt.read_bytes(),'637f5de1a208f1368ac51b5a286a4827cec828cd62dda332dc3400b8543e243d')
verify(native.read_bytes(),'509f298a3bc7db4aa7d8b8f750b7339bca681c4247051d02790b036cc145c84f')
cp = os.pathsep.join(map(str,[awt,native,lib/'kotlin-stdlib-2.3.0.jar',
    lib/'kotlinx-coroutines-core-jvm-1.10.2.jar']))
output.mkdir(parents=True,exist_ok=False)
with tempfile.TemporaryDirectory() as tmp:
    temp=Path(tmp)
    with zipfile.ZipFile(io.BytesIO(verify(src.read_bytes(),
            '89971fb4fcf457a1c398fe1a84ae0d653d3f87579583c25243fb40386fae5b7e'))) as z:
        for version in (66,67):
            for file in ('Erasure.kt','RubField.kt'):
                s=(z.read(next(n for n in z.namelist() if '/src/main/java/' in n and n.endswith('/'+file))).decode() if version==66
                   else (root/package/file).read_text('utf8'))
                s=re.sub(r'^package [\w.]+', f'package v{version}', s, count=1, flags=re.MULTILINE).replace(
                    'import android.graphics.*','import bench.*').replace(
                    'import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer','')
                if file=='Erasure.kt':
                    s+='\ninternal data class Mark(val stroke:Int,val erasures:List<Erasure>)\n'
                (temp/f'V{version}{file}').write_text(s,'utf8')
    (temp/'SheetHistory.kt').write_text((root/package/'SheetHistory.kt').read_text('utf8')
        .replace('package io.github.shnublic.grafit','package v67'),'utf8')
    dest=temp/'compare.jar'
    files=[*temp.glob('*.kt'),*Path(__file__).resolve().parent.glob('*.kt')]
    subprocess.run([java,'-cp',str(lib/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
        '-no-stdlib','-no-reflect','-nowarn','-cp',cp,'-d',dest,*files],check=True)
    command=[java,'-Duser.home='+str(temp),'-cp',cp+os.pathsep+str(dest)]
    assets=root/'app/src/main/assets/grafit/cream'
    subprocess.run([*command,'bench.VisualKt',assets/'sheet.webp',assets/'peak.png'],
        cwd=output,check=True)
    with (output/'profile.csv').open() as f:
        rows=list(csv.DictReader(f))
    for side,sign in [('right',1),('left',-1)]:
        tails=[]
        for pressure in (10,90):
            def profile(v):
                return {sign*int(r['x_dp']):float(r['mean_alpha_255']) for r in rows
                        if r['case']==f'v{v}-{side}-{pressure}'}
            old,new=profile(66),profile(67)
            assert old[6]==0 and 100<new[0]<204
            assert new[0]>new[2]>new[6]>new[10]>0
            assert all(new[x]==0 for x in range(-25,-1)) and new[24]==0
            tails.append(sum(new[x] for x in range(2,25)))
        assert tails[1]>tails[0]
    print('Directional profiles passed')
    if '--profiles-only' in sys.argv: sys.exit(0)
    with (output/'times.csv').open('w',encoding='utf8') as f:
        subprocess.run([*command,'bench.RunnerKt',assets/'peak.png'],cwd=output,stdout=f,check=True)
with (output/'times.csv').open() as f: rows=list(csv.reader(f))
for k in sorted(set(tuple(r[:2]) for r in rows)):
    data=[list(map(float,r[2:])) for r in rows if tuple(r[:2])==k]
    print(k,[round(statistics.median(col),4) for col in zip(*data)])
