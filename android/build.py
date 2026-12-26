"""Windows Android build without Gradle. Run from any directory with JDK 17+."""
import os, subprocess, sys, zipfile, shutil
from pathlib import Path

os.chdir(Path(__file__).resolve().parent)
sdk = Path(os.environ.get("ANDROID_HOME", "../../.tools"))
bt = sdk/"build-tools/35.0.0"
jar = sdk/"platforms/android-35/android.jar"
if not bt.exists():
    bt = Path("../../.tools/build/android-15")
    jar = Path("../../.tools/platform/android-35/android.jar")
out = Path("build")
out.mkdir(exist_ok=True)
def run(*cmd):
    subprocess.run(list(map(str,cmd)),check=True)

vision_jars=[]
for f in sorted(Path("vision").glob("*.aar")):
    with zipfile.ZipFile(f) as z:
        target=out/(f.stem+".jar")
        target.write_bytes(z.read("classes.jar"))
        vision_jars.append(target)

def compile_java(dest, sources, more=()):
    dest.mkdir(parents=True,exist_ok=True)
    run("javac","-proc:none","-encoding","UTF-8","--release","8","-cp",
        os.pathsep.join(map(str,[jar,*vision_jars,*more])),"-d",dest,*sources)

if "test" in sys.argv:
    compile_java(out/"checks", [*Path("src").rglob("*.java"),"tests/Checks.java"])
    run("java","-ea","-cp",os.pathsep.join(map(str,[out/"checks",jar])),"cn.microsense.lab.Checks")
    sys.exit()
if "robo" in sys.argv:
    tmp=out/"tmp"
    tmp.mkdir(exist_ok=True)
    compile_java(out/"ui", [*Path("src").rglob("*.java"),"tests/AndroidTest.java","tests/DailyStoreTest.java"],["build/robo/*"])
    run("java",f"-Djava.io.tmpdir={tmp.resolve()}","-Drobolectric.offline=true","-Drobolectric.dependency.dir=build/robo",
        "-cp","build/ui;build/robo/*;build/tensorflow-lite-api.jar;build/tensorflow-lite.jar","org.junit.runner.JUnitCore","cn.microsense.lab.AndroidTest","cn.microsense.lab.DailyStoreTest")
    sys.exit()

watch="watch" in sys.argv
key=out/"local-debug.p12"
if watch:
    out=out/"watch"
    out.mkdir(exist_ok=True)
classes=out/"classes"
if not watch:run(sys.executable,"prepare_ui.py")
if classes.exists():
    if classes.resolve()!=Path.cwd()/out/"classes":
        raise ValueError("Refusing to clean a redirected build directory")
    shutil.rmtree(classes)
watch_classes={"PairedData","ClipCache","Temporal","Trail","Brief","Contrast","Scenes","AutoPipe","Journal","WatchActivity","WatchMonitor","WristMotion","WristLink","WristModel","Personal","SignalBuffer","History","Session","Usage","Dashboard","ScreenIntervals","DailyStore"}
compile_java(classes,[p for p in Path("src").rglob("*.java") if
    (p.stem in watch_classes if watch else p.stem not in {"MainActivity","WatchActivity","WatchMonitor"})])
assets=[Path("assets/cross19.bin"),Path("assets/temporal.bin"),Path("assets/brief.bin"),Path("assets/contrast.bin"),Path("assets/pair.bin"),Path("assets/wrist.bin"),Path("assets/wrist.json")] if watch else sorted(Path("assets").rglob("*"))
run(bt/"aapt2.exe","compile","--dir","res","-o",out/"res.zip")
run(bt/"aapt2.exe","link","-I",jar,"--manifest","watch/AndroidManifest.xml" if watch else "AndroidManifest.xml",
    "-o",out/"base.apk",out/"res.zip")
run("java","-cp",bt/"lib/d8.jar","com.android.tools.r8.D8","--min-api","28","--lib",jar,
    "--output",out,*classes.rglob("*.class"),*([] if watch else vision_jars))
with zipfile.ZipFile(out/"base.apk","a") as apk:
    for file in assets:
        if file.is_file():
            apk.write(file,file.as_posix(),compress_type=zipfile.ZIP_DEFLATED)
    if not watch:
        for f in Path("vision").iterdir():
            if f.suffix in (".tflite",".txt"):
                apk.write(f,"assets/"+f.name,compress_type=zipfile.ZIP_DEFLATED)
        with zipfile.ZipFile("vision/tensorflow-lite.aar") as z:
            for name in z.namelist():
                if name.startswith("jni/") and name.endswith(".so"):
                    apk.writestr("lib/"+name[4:],z.read(name),compress_type=zipfile.ZIP_DEFLATED)
    apk.write(out/"classes.dex","classes.dex",compress_type=zipfile.ZIP_DEFLATED)
run(bt/"zipalign.exe","-f","4",out/"base.apk",out/"aligned.apk")
if not key.exists():
    run("keytool","-genkeypair","-alias","lab","-keyalg","RSA","-keysize","2048",
        "-validity","3650","-keystore",key,"-storepass","android","-dname","CN=MicroSense Local Debug")
sign=["java","-jar",bt/"lib/apksigner.jar"]
apk=out/("MicroSense-Watch-1.9.1.apk" if watch else "MicroSense-1.9.1.apk")
run(*sign,"sign","--ks",key,"--ks-pass","pass:android","--out",apk,out/"aligned.apk")
run(*sign,"verify","--verbose",apk)
run(bt/"zipalign.exe","-c","4",apk)
with zipfile.ZipFile(apk) as archive:
    if archive.testzip() is not None:
        raise ValueError("Corrupt APK entry")
    for file in assets:
        if file.is_file() and archive.read(file.as_posix())!=file.read_bytes():
            raise ValueError(file)
print(apk,apk.stat().st_size)
