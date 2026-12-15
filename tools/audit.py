"""Screen tracked source and reachable Git history for release exclusions."""
import hashlib
import re
import subprocess
import sys
from pathlib import PurePosixPath

def git(*args):
    return subprocess.check_output(['git', *args])

blocked = re.compile(r'(^|/)(?:node_modules|delivery|releases|rehearsals|backups|\.local|web|\.idea)(/|$)|'
                     r'(?:\.sqlite(?:-wal|-shm)?|\.db|\.keystore|\.jks|\.p12|\.pem|\.key|\.apk|\.aar|\.zip|'
                     r'\.log|local\.properties)$|(^|/)\.env', re.I)
secrets = re.compile(rb'-----BEGIN (?:[A-Z0-9]+ )?PRIVATE KEY-----|'
                     rb'\bgh[pousr]_[A-Za-z0-9_]{30,}|\bgithub_pat_[A-Za-z0-9_]{40,}|'
                     rb'\bsk-(?:proj-)?[A-Za-z0-9_-]{35,}|\b(?:AKIA|ASIA)[A-Z0-9]{16}|'
                     rb'(?i:https?://[^\s@/]+:[^\s@/]+@)|'
                     rb'[A-Za-z]:[/\\](?:Users|myproject)[/\\]', re.M)
wrapper = 'gradle/wrapper/gradle-wrapper.jar'
digest = '7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172'
paths = []
seen = set()
stage = '--staged' in sys.argv
targets = [':'] if stage else git('rev-list', '--all').decode().splitlines()
if not targets:
    raise SystemExit('Audit requires a staged tree or commit')
for tree in targets:
    if tree == ':':
        rows = git('ls-files', '-s', '-z').split(b'\0')
    else:
        rows = git('ls-tree', '-r', '-z', tree).split(b'\0')
    for row in filter(None, rows):
        meta, p = row.split(b'\t', 1)
        name = p.decode()
        mode, second, third = meta.decode().split()
        blob = second if tree == ':' else third
        if mode not in ('100644', '100755') or blocked.search(name):
            raise SystemExit('Excluded path in Git: ' + name)
        if (name, blob) in seen:
            continue
        seen.add((name, blob))
        data = git('cat-file', 'blob', blob)
        if name == wrapper:
            if hashlib.sha256(data).hexdigest() != digest:
                raise SystemExit('Unexpected Gradle wrapper jar')
        elif len(data) > 400_000 or b'\x00' in data or (name != 'tools/audit.py' and secrets.search(data)):
            raise SystemExit('Unexpected binary or secret pattern in ' + name)
        paths.append(name)
print(f'Audited {len(paths)} source versions in {len(targets)} tree(s)')
