from pathlib import Path
import skia as sk
import numpy as np
import sys, zipfile, hashlib
from functools import lru_cache
root=Path(__file__).resolve().parents[1]/'app/src/main'
code=(root/'java/io/github/shnublic/grafit/SheetView.kt').read_text('utf8').split('"""')[1]
effect=sk.RuntimeEffect.MakeForShader(code)
@lru_cache(maxsize=3)
def paper(stock):
    return sk.Image.open(str(root/'assets/grafit'/stock/'sheet.webp'))

def render(stock,level,w=360,h=640,zoom=1,tx=0,ty=0,temp=8,spot=(137,166,1),brightness=100,shader=effect,origin=(0,0)):
    img=paper(stock)
    texture=img.makeShader(sk.TileMode.kRepeat,sk.TileMode.kRepeat,
        sk.SamplingOptions(sk.FilterMode.kLinear),sk.Matrix.MakeAll(zoom,0,tx,0,zoom,ty,0,0,1))
    builder=sk.RuntimeShaderBuilder(shader)
    if shader is effect:
        builder.setUniform('canvasLevel',brightness/100.)
        builder.setUniform('origin',list(map(float,origin)))
    builder.setChild('paper',texture)
    builder.setUniform('viewport',[float(w),float(h)])
    builder.setUniform('exposure',0.32 if stock=='cream' else 1.0)
    builder.setUniform('power',float(level or 0)/100)
    builder.setUniform('temperature',temp/100.)
    builder.setUniform('spot',list(map(float,spot)))
    surface=sk.Surface(w,h)
    surface.getCanvas().drawPaint(sk.Paint(Shader=texture if level is None else builder.makeShader()))
    return surface.makeImageSnapshot().toarray(colorType=sk.ColorType.kRGBA_8888_ColorType)[:,:,:3].astype(float)
def luma(pixels):
    return (pixels*[.2126,.7152,.0722]).sum(axis=2)

if __name__=='__main__':
    old=None
    if len(sys.argv)>1:
        archive=Path(sys.argv[1])
        assert hashlib.sha256(archive.read_bytes()).hexdigest()=='2ac38963adc88c03de7cbe1adaa44fbdc77d7307787fa60a4d64213a4040ee34'
        with zipfile.ZipFile(archive) as z:
            prev=z.read('Grafit-0.4.0/app/src/main/java/io/github/shnublic/grafit/SheetView.kt')
        old=sk.RuntimeEffect.MakeForShader(prev.decode().split('"""')[1])
    center=np.s_[157:175,128:146]
    for stock in ('recycled','kraft','cream'):
        original=render(stock,None)
        assert np.array_equal(original,render(stock,0))
        assert np.abs(render(stock,0,brightness=50)-original*.5).max()<=1
        # Translate the normal viewport, pen and paper together.
        normal=render(stock,35)
        moved=render(stock,35,tx=8,ty=44,origin=(8,44),spot=(145,210,1))
        assert np.abs(normal[:-44,:-8]-moved[44:,8:]).max()<=1
        left=render(stock,100,spot=(50,275,1))
        right=render(stock,100,spot=(310,275,1))
        assert np.abs(left[:17]-right[:17]).max()<=1
        assert (left-right)[265:285,40:60].mean()>5
        assert (right-left)[265:285,300:320].mean()>5
        warm,neutral,cool=[render(stock,100,temp=t)[center] for t in (0,50,100)]
        assert warm[:,:,0].mean()>neutral[:,:,0].mean()>cool[:,:,0].mean()
        assert warm[:,:,2].mean()<neutral[:,:,2].mean()<cool[:,:,2].mean()
        for zoom in (1,2.5):
            last=0
            for level in (0,35,50,100):
                def pair(brightness=100,shader=effect):
                    def frame(strength):
                        return render(stock,level,zoom=zoom,tx=25*(1-zoom),
                            brightness=brightness,spot=(137,166,strength),shader=shader)
                    background=frame(0)
                    return background,frame(1)-background
                base,delta=pair()
                gain=luma(delta[center]).mean()
                assert np.all(delta>=0)
                assert (gain>last if level else np.all(delta==0))
                last=gain
                assert ((base+delta)==255).mean()<.01
                if level==100:
                    region=luma((base+delta)[center])
                    texture=luma(base[center])
                    contrast=np.std(np.diff(region))/np.std(np.diff(texture))
                    print(stock,zoom,'retained texture %.2f'%contrast)
                    assert contrast>.25
                for dim in (50,75):
                    dark,local=pair(dim)
                    assert np.abs(dark-base*(dim/100.)).max()<=1
                    assert np.abs(local-delta).max()<=1
                if old and level:
                    ambient,former=pair(shader=old)
                    assert np.abs(ambient-base).max()<=1
                    ratio=gain/luma(former[center]).mean()
                    print(stock,zoom,level,'local %.2fx, +%.2f RGB'%(ratio,gain))
                    assert 1.05<ratio<2.1
                    if level==35: assert 1.85<ratio<2.1
    print('PASS')
