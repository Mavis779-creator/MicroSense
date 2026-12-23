"""Download JVM test dependencies to the (unpackaged) build directory."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import subprocess, zipfile, xml.etree.ElementTree as ET
cache = Path(__file__).resolve().parents[1]/'build/robo'
cache.mkdir(parents=True,exist_ok=True)
def fetch(item):
    g,a,v=item.split(':')
    google=g.startswith('androidx')
    ext='aar' if google else 'jar'
    base='https://dl.google.com/dl/android/maven2/' if google else 'https://repo.maven.apache.org/maven2/'
    url=base+g.replace('.','/')+'/'+a+'/'+v+'/'+a+'-'+v+'.'
    def download(ext):
        f=cache/(a+'-'+v+'.'+ext)
        if not f.exists():
            tmp=f.with_suffix('.'+ext+'.part')
            subprocess.run(['curl.exe','-fsSL','--max-time','300','--retry','2',url+ext,'-o',str(tmp)],check=True)
            tmp.replace(f)
        return f
    f=download(ext)
    if google:
        f.with_suffix('.jar').write_bytes(zipfile.ZipFile(f).read('classes.jar'))
    if g=='org.robolectric' and a not in ('android-all-instrumented','nativeruntime-dist-compat'):
        doc=ET.parse(download('pom'))
        for dep in doc.findall('./{*}dependencies/{*}dependency'):
            yield ':'.join(dep.findtext('{*}'+key) for key in ('groupId','artifactId','version'))
def get(item):
    print(item,flush=True)
    return list(fetch(item))

pending=set("""org.robolectric:robolectric:4.16.1
org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7
org.robolectric:android-all-instrumented:16-robolectric-13921718-i7
junit:junit:4.13.2
org.hamcrest:hamcrest-core:1.3
com.google.guava:failureaccess:1.0.3
com.google.guava:guava:33.4.8-jre
org.ow2.asm:asm-tree:9.8
org.ow2.asm:asm-analysis:9.8
org.ow2.asm:asm-util:9.8
com.google.code.gson:gson:2.13.1
com.google.errorprone:error_prone_annotations:2.38.0""".split())
seen=set()
with ThreadPoolExecutor(8) as pool:
    while pending:
        seen.update(pending)
        pending={dep for deps in pool.map(get,pending) for dep in deps if dep not in seen and 'nativeruntime-dist-compat' not in dep}
