"""Build a signed Android 8+ LibVLC client with the installed Android SDK."""
from pathlib import Path
import os,subprocess,tempfile,zipfile,hashlib,argparse,secrets
parser=argparse.ArgumentParser()
parser.add_argument('--parallel',action='store_true',help='Build a separately signed, co-installable app')
parallel=parser.parse_args().parallel
root=Path(__file__).resolve().parent
os.chdir(root)
sdk=Path(os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME') or r'D:\Android\Sdk')
j=Path(os.environ.get('JAVA_HOME') or r'D:\Android\Android Studio\jbr')/'bin'
bt=sdk/'build-tools/36.0.0'
android=sdk/'platforms/android-35/android.jar'
out=root.parent/'release'
out.mkdir(exist_ok=True)
(root.parent/'.work').mkdir(exist_ok=True)
def run(*args): subprocess.run([str(a) for a in args],check=True)
key=Path(os.environ.get('HOMELENS_KEY',root/'.signing/lens.p12'))
if parallel:
    key=Path(os.environ.get('HOMELENS_PARALLEL_KEY',root/'.signing/parallel.p12'))
pw=key.with_suffix('.pass')
if not key.exists(): raise RuntimeError('Set HOMELENS_PARALLEL_KEY (--parallel) or HOMELENS_KEY to the signing .p12 with its adjacent .pass')
with tempfile.TemporaryDirectory(dir=root.parent/'.work') as d:
    stage=Path(d)
    for x in ['gen','classes','dex']:(stage/x).mkdir()
    aar=root/'libvlc.aar'
    assert hashlib.sha256(aar.read_bytes()).hexdigest()=='6a15a1f7acd0738a31acce0c7e5eb6f5f340b62e6b64d8f83df547da56a44b47'
    vlc=zipfile.ZipFile(aar)
    vlc.extract('classes.jar',stage)
    for name in vlc.namelist():
        if name.startswith('res/'): vlc.extract(name,stage)
    a=bt/'aapt2.exe'
    run(a,'compile','--dir','res','-o',stage/'r.zip')
    run(a,'compile','--dir',stage/'res','-o',stage/'lib.zip')
    manifest=root/'AndroidManifest.xml'
    flags=[]
    if parallel:
        local=stage/'AndroidManifest.xml'
        local.write_text(manifest.read_text(encoding='utf8').replace('android:label="拾景"','android:label="拾景 2.1"'),encoding='utf8')
        manifest=local
        flags=['--rename-manifest-package','cn.homelens.gallery.local']
    run(a,'link',*flags,'--extra-packages','org.videolan',stage/'lib.zip','-I',android,'--manifest',manifest,'--java',stage/'gen','-o',stage/'base.apk',stage/'r.zip')
    run(j/'javac.exe','-encoding','UTF-8','-source','8','-target','8','-Xlint:-options','-d',stage/'classes',
        '-bootclasspath',str(android)+os.pathsep+str(bt/'core-lambda-stubs.jar'),'-classpath',stage/'classes.jar',*root.glob('*.java'),*(stage/'gen').rglob('*.java'))
    run(j/'jar.exe','cf',stage/'app.jar','-C',stage/'classes','.')
    run(j/'java.exe','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','26','--lib',android,'--output',stage/'dex',stage/'app.jar',stage/'classes.jar')
    with zipfile.ZipFile(stage/'base.apk','a',zipfile.ZIP_DEFLATED) as apk:
        apk.write(stage/'dex/classes.dex','classes.dex')
        for name in vlc.namelist():
            if name.startswith('jni/') and name.endswith('.so'): apk.writestr('lib/'+name[4:],vlc.read(name))
    run(bt/'zipalign.exe','-f','-P','16','4',stage/'base.apk',stage/'aligned.apk')
    sign=[j/'java.exe','-jar',bt/'lib/apksigner.jar']
    dest=out/('HomeLens-2.2.1-Local.apk' if parallel else 'HomeLens-Android.apk')
    run(*sign,'sign','--ks',key,'--ks-pass','file:'+str(pw),'--v4-signing-enabled','false','--out',dest,stage/'aligned.apk')
    run(*sign,'verify','--verbose',dest)
    run(bt/'zipalign.exe','-c','-P','16','4',dest)
    print(dest,dest.stat().st_size,hashlib.sha256(dest.read_bytes()).hexdigest())
