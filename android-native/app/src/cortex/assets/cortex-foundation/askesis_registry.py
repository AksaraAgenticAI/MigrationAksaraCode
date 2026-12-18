#!/usr/bin/env python3
"""Versioned research artifacts only; never activate an Android memory model."""
import json, os, re, sys
from pathlib import Path
from askesis_profile import ARTIFACT_PROFILE as PROFILE, HIDDEN, name as model_name
from askesis_train import atomic_json,sha
ROOT=Path('exports')/PROFILE
VERSION=re.compile(r'[0-9]{19}-[0-9a-f]{12}')

def verify(version):
    if not isinstance(version,str) or not VERSION.fullmatch(version): raise ValueError('Invalid version')
    root=ROOT/'versions'/version
    if root.is_symlink() or not root.is_dir() or root.resolve().parent!=(ROOT/'versions').resolve(): raise ValueError('Invalid export directory')
    manifest=json.loads((root/'manifest.json').read_text())
    if manifest.get('status')!='research-only' or manifest.get('production_activation') is not False or manifest.get('profile')!=PROFILE or manifest.get('version')!=version: raise ValueError('Invalid registry manifest')
    report=root/'evaluation.json'
    if report.is_symlink() or sha(report)!=manifest['evaluation_sha256']: raise ValueError('Report integrity mismatch')
    if set(manifest['models'])!=set(map(model_name,HIDDEN)): raise ValueError('Incomplete Maximum Scale export')
    for name, item in manifest['models'].items():
        if name not in set(map(model_name,HIDDEN)) or item['file']!=name+'.onnx': raise ValueError('Unexpected model')
        file=root/item['file']
        if file.is_symlink() or file.stat().st_size!=item['bytes'] or sha(file)!=item['sha256'] or item['decision_disagreements']!=0: raise ValueError('Model integrity mismatch')
    return manifest

def pointer():
    f=ROOT/'registry.json'
    if not f.exists(): return {'schema':2,'profile':PROFILE,'status':'research-only','current':None,'previous':None,'production_activation':False}
    value=json.loads(f.read_text())
    if value.get('schema')!=2 or value.get('profile')!=PROFILE or value.get('production_activation') is not False: raise ValueError('Invalid research pointer')
    return value

def publish(version):
    verify(version)
    old=pointer()
    if old['current']==version:return
    if old['current'] is not None:verify(old['current'])
    atomic_json(ROOT/'registry.json',{**old,'current':version,'previous':old['current']})

def rollback():
    old=pointer()
    if old['previous'] is None: raise ValueError('No previous research version')
    verify(old['previous']);verify(old['current'])
    atomic_json(ROOT/'registry.json',{**old,'current':old['previous'],'previous':old['current']})
    print('Research pointer rolled back to',old['previous'],'(no production activation)')

def main():
    if sys.argv[1:]==['rollback']:rollback()
    elif sys.argv[1:]==['status']:
        p=pointer()
        for key in ('current','previous'):
            if p[key] is not None:verify(p[key])
        print(json.dumps(p,indent=2))
    else: raise SystemExit('Usage: askesis_registry.py status|rollback')
if __name__=='__main__': main()
