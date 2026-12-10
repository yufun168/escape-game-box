#!/usr/bin/env python3
"""Build site/games.json from site/games.src.json.

For every game it lists each file under site/games/<id>/ with its sha256,
and a combined version hash. The app compares these to decide what to download.
Usage: python3 tools/build_manifest.py [site_dir]
"""
import hashlib, json, os, sys

site = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '..', 'site')
src = json.load(open(os.path.join(site, 'games.src.json'), encoding='utf-8'))

def files_of(root):
    out = []
    for dp, dn, fn in os.walk(root):
        dn.sort()
        for f in sorted(fn):
            if f.startswith('.'):
                continue
            p = os.path.join(dp, f)
            rel = os.path.relpath(p, site).replace(os.sep, '/')
            out.append({'path': rel, 'sha256': hashlib.sha256(open(p, 'rb').read()).hexdigest()})
    return out

ids = set()
for g in src['games']:
    gid = g['id']
    assert gid not in ids, 'duplicate id ' + gid
    ids.add(gid)
    d = os.path.join(site, 'games', gid)
    assert os.path.isfile(os.path.join(d, 'index.html')), 'missing games/%s/index.html' % gid
    g['files'] = files_of(d)
    g['version'] = hashlib.sha256(''.join(f['sha256'] for f in g['files']).encode()).hexdigest()[:16]

shell = [f for f in files_of(os.path.join(site, 'shell'))]
src['shell'] = {'files': shell,
                'version': hashlib.sha256(''.join(f['sha256'] for f in shell).encode()).hexdigest()[:16]}
json.dump(src, open(os.path.join(site, 'games.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('games.json: %d games, shell %s' % (len(src['games']), src['shell']['version']))
