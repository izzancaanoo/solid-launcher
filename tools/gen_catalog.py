#!/usr/bin/env python3
"""Compacta es_systems.xml + es_find_rules.xml de ES-DE (MIT) en app/src/main/assets/catalog.txt
Uso: gen_catalog.py es_systems.xml es_find_rules.xml salida.txt"""
import re, sys
import xml.etree.ElementTree as ET
RA = re.compile(r'^%EMULATOR_RETROARCH% %EXTRA_CONFIGFILE%=\S+ %EXTRA_LIBRETRO%=%INTERNALDATA%/%ANDROIDPACKAGE%/cores/(\S+)\.so %EXTRA_ROM%=%ROM%$')
TOK = re.compile(r'%([^%]+)%(?:=("(?:[^"\\]|\\.)*"|\S+))?')
out, bad = [], []
used = set()
for s in ET.parse(sys.argv[1]).getroot().iter('system'):
    exts = []
    for e in s.findtext('extension').lower().split():
        e = e.lstrip('.')
        if e and e not in exts: exts.append(e)
    cmds = []
    for c in s.findall('command'):
        t, label = c.text.strip(), (c.get('label') or 'Predeterminado').replace(' (Standalone)', '')
        if 'PLACEHOLDER' in t: continue
        m = RA.match(t)
        if m:
            cmds.append(f'R\t{label}\t{m[1]}'); used.add('RETROARCH'); continue
        t = re.sub(r'%ROMPATHRAW%/' + re.escape(s.findtext('name')) + r'(?![\w-])', '%FOLDER%', t)
        if TOK.sub('', t).strip(): bad.append((s.findtext('name'), t))
        m = re.match(r'%EMULATOR_([^%]+)%', t)
        if m: used.add(m[1])
        cmds.append(f'C\t{label}\t{t}')
    if cmds and exts:
        out.append(f"S\t{s.findtext('name')}\t{s.findtext('fullname')}\t{' '.join(exts)}")
        out += cmds
for e in ET.parse(sys.argv[2]).getroot().iter('emulator'):
    if e.get('name') in used:
        out.append('E\t' + e.get('name') + '\t' + ' '.join(x.text.strip() for x in e.iter('entry')))
open(sys.argv[3], 'w').write('\n'.join(out) + '\n')
print(len(out), 'líneas;', 'comandos no tokenizables:', bad)
