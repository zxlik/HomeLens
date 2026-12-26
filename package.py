from pathlib import Path
import argparse,zipfile,os,shutil,hashlib
os.chdir(Path(__file__).resolve().parent)
parser=argparse.ArgumentParser()
parser.add_argument('--win10-zip',type=Path,help='Reuse the verified Windows 2.3.0 binaries from a release archive')
windows=parser.parse_args().win10_zip
out=Path('release')
apk='HomeLens-2.3.1-Android.apk'
if windows:
    if hashlib.sha256(windows.read_bytes()).hexdigest() not in {
        '026bfc4e7d66df2156c3ce14117baeb3705fff83b60028ef80eaa579b754be49',
        '2d2abfdd8c026993abe376a945ca04145ef59b9d260fb1f88cfd8999c4e32cb8'}:
        raise ValueError('Expected an official 2.3.0 or 2.3.1 Win10-Android.zip')
    if windows.resolve()==(out/'HomeLens-2.3.1-Win10-Android.zip').resolve():
        raise ValueError('Place the input archive outside release/')
    with zipfile.ZipFile(windows) as previous:
        report=previous.read('自检结果.txt').decode('utf-8-sig')
        if not report.startswith('电脑端 2.3.0'):
            report='电脑端 2.3.0 沿用原发布包，以下为该版本自检记录。\n'+report
else:
    check=max((p for p in Path('.work').glob('HomeLens-check-*') if (p/'verified.txt').exists()),key=lambda p:p.stat().st_mtime)
    shutil.copyfile(check/'dashboard.png',out/'dashboard.png')
    report=(check/'verified.txt').read_text(encoding='utf8')+'\n'+(check/'formats.txt').read_text(encoding='utf8')+'\n本机回环及合成样片，非安卓实机或家庭电脑测试。\n'
(out/'自检结果.txt').write_text(report,encoding='utf-8-sig')
with zipfile.ZipFile(out/apk) as app:
    assert app.testzip() is None
    dex=app.read('classes.dex')
    assert b'Lorg/videolan/libvlc/MediaPlayer;' in dex and b'Landroid/webkit/WebView;' not in dex
    assert b'Lcn/homelens/gallery/TsDuration;' in dex
    for abi in ['arm64-v8a','armeabi-v7a','x86','x86_64']:
        for so in ['libvlc','libvlcjni','libc++_shared']:assert app.getinfo('lib/'+abi+'/'+so+'.so').file_size>0
for dev in ([False] if windows else [False,True]):
    path=out/('HomeLens-2.3.1-Dev.zip' if dev else 'HomeLens-2.3.1-Win10-Android.zip')
    with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED,compresslevel=3) as z:
        def tree(folder,dest):
            for p in Path(folder).rglob('*'):
                if p.is_file() and p.suffix.lower() not in {'.pass','.p12','.pfx','.jks','.key','.pem','.keystore'} and not set(p.parts)&{'obj','bin','.signing','.work','__pycache__'}:
                    z.write(p,Path(dest)/p.relative_to(folder))
        for f in ['使用说明.txt','第三方组件.txt']:z.write(f)
        if dev:
            for f in ['README.md','restore.ps1','build.cmd','.gitignore','package.py']:z.write(f)
            for f in ['Android','Server','Win10']:tree(f,f)
        else:
            if windows:
                with zipfile.ZipFile(windows) as previous:
                    for entry in previous.infolist():
                        if entry.filename.startswith('HomeLens-Windows/'):
                            z.writestr(entry.filename,previous.read(entry))
            else:
                tree('publish/win10','HomeLens-Windows')
            z.write(out/apk,apk,zipfile.ZIP_STORED)
            z.write(out/'自检结果.txt','自检结果.txt')
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None
        assert all(not f.endswith(('.pass','.p12','.jks','.keystore','.json.new')) for f in z.namelist())
        required=['Server/HomeLens.csproj','Android/MainActivity.java','Android/libvlc.aar','Win10/tools/magick.exe'] if dev else ['HomeLens-Windows/HomeLens.exe','HomeLens-Windows/tools/ffmpeg.exe','HomeLens-Windows/tools/magick.exe',apk]
        for f in required:assert z.getinfo(f).file_size
        print(path,path.stat().st_size,len(z.namelist()),hashlib.sha256(path.read_bytes()).hexdigest())

