#!/usr/bin/env python3
"""Copy the 12 Redwood build branches to new private repositories. Default is a dry run."""
import argparse
import subprocess as sp
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

OWNER = 'aditya9809'
BASE = 'https://github.com/'
AUTH = ['git', '-c', 'credential.helper=', '-c', 'credential.helper=!gh auth git-credential']


def read(*args):
    return sp.check_output(args, text=True).strip()


def copy_branch(src, dst, ref, pin):
    url = BASE + dst + '.git'
    # A rerun can reuse an identical branch, but never writes into an existing repo.
    existing = sp.run(['gh', 'api', 'repos/' + dst, '--jq', '.full_name'],
                      capture_output=True, text=True)
    if existing.returncode == 0:
        if read(*AUTH, 'ls-remote', url, ref).split()[:1] != [pin]:
            raise RuntimeError(f'{dst} exists without the exact branch. Left untouched.')
        return
    with tempfile.TemporaryDirectory() as tmp:
        git = AUTH + ['-C', tmp]
        sp.run(git + ['init', '--bare', '-q'], check=True)
        sp.run(git + ['fetch', '--no-tags', BASE + src + '.git', ref], check=True)
        sp.run(git + ['merge-base', '--is-ancestor', pin, 'FETCH_HEAD'], check=True)
        sp.run(['gh', 'repo', 'create', dst, '--private', '--description',
                'Redwood CLO dependency from ' + src + ' ' + ref], check=True)
        sp.run(git + ['push', url, pin + ':' + ref], check=True)
    if read(*AUTH, 'ls-remote', url, ref).split()[:1] != [pin]:
        raise RuntimeError('Remote verification failed for ' + dst)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--manifest', type=Path, default=Path(__file__).resolve().parents[1]
                        / 'manifests/redwood.xml')
    args = parser.parse_args()
    tree = ET.parse(args.manifest)
    projects = [p for p in tree.findall('project') if p.get('path') != 'device/xiaomi/redwood']
    targets = [OWNER + '/' + p.get('name').split('/')[1] for p in projects]
    if len(set(targets)) != 12 or len(projects) != 12:
        raise RuntimeError('Expected 12 distinct dependencies')
    output = Path('redwood-private.xml')
    if args.apply:
        if output.exists() or read('gh', 'api', 'user', '--jq', '.login') != OWNER:
            raise RuntimeError('Check the gh account and move any existing redwood-private.xml aside')
    for p, dst in zip(projects, targets):
        src = p.get('name')
        rev = p.get('revision')
        ref = p.get('upstream', 'refs/heads/' + rev)
        print(src, ref, '->', dst, flush=True)
        if not args.apply:
            continue
        pin = rev if p.get('upstream') else read('git', 'ls-remote', '--exit-code',
                                                BASE + src + '.git', ref).split()[0]
        copy_branch(src, dst, ref, pin)
        p.attrib.update(name=dst, remote='github', revision=pin, upstream=ref)
    if args.apply:
        with output.open('xb') as stream:
            tree.write(stream, encoding='UTF-8', xml_declaration=True)
        print('Verified all 12 branches. Use redwood-private.xml with authenticated Git.')
    else:
        print('Dry run only. Use --apply to create private repositories.')


if __name__ == '__main__':
    main()
