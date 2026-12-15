"""Build the checked release folder from a clean committed source tree and local Gradle outputs."""
from hashlib import sha256
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile

tag = 'v0.1.0-beta'
out = Path('releases') / tag
out.mkdir(parents=True, exist_ok=True)
if subprocess.check_output(['git', 'status', '--porcelain']):
    sys.exit('Packaging requires a clean Git tree')
subprocess.run([sys.executable, 'tools/audit.py'], check=True)
files = {
    'OpenMotionVerify-0.1.0-beta.aar': 'sdk/android/build/outputs/aar/android-release.aar',
    'OpenMotionVerify-Demo-0.1.0-beta.apk': 'examples/android/build/outputs/apk/debug/android-debug.apk',
    'INSTALL.md': 'docs/INSTALL.md', 'API.md': 'docs/API.md',
    'TEST-REPORT.md': 'docs/TEST-REPORT.md', 'AUDIT.md': 'docs/AUDIT.md'
}
for name, source in files.items():
    shutil.copyfile(source, out / name)
with zipfile.ZipFile(out / 'THIRD-PARTY-NOTICES.zip', 'w', zipfile.ZIP_DEFLATED) as archive:
    archive.write('LICENSE', 'LICENSE')
    archive.write('NOTICE', 'NOTICE')
    archive.write('docs/DEPENDENCIES.md', 'DEPENDENCIES.md')
    for notice in sorted(Path('examples/android/src/main/assets/licenses').glob('*')):
        archive.write(notice, 'android-demo/' + notice.name)
source = out / 'OpenMotionVerify-0.1.0-beta-source.zip'
subprocess.run(['git', 'archive', '--format=zip', '--prefix=OpenMotionVerify-0.1.0-beta/',
                f'--output={source}', 'HEAD'], check=True)
for f in [source, *(out / n for n in files if n.endswith(('.apk', '.aar')))]:
    with zipfile.ZipFile(f) as archive:
        assert archive.testzip() is None, f
with zipfile.ZipFile(out / 'OpenMotionVerify-0.1.0-beta.aar') as archive:
    assert {'AndroidManifest.xml', 'classes.jar'} <= set(archive.namelist())
with zipfile.ZipFile(out / 'OpenMotionVerify-Demo-0.1.0-beta.apk') as archive:
    assert {'AndroidManifest.xml', 'classes.dex', 'assets/licenses/Apache-2.0.txt'} <= set(archive.namelist())
names = sorted([*files, source.name, 'THIRD-PARTY-NOTICES.zip'])
(out / 'SHA256SUMS.txt').write_text(''.join(
    f'{sha256((out / n).read_bytes()).hexdigest()}  {n}\n' for n in names
), encoding='ascii')
print(f'Packaged and checked {len(names)} assets in {out}')
