#!/usr/bin/env python3
"""Vérifie qu'un APK respecte la règle de Google Play sur la mémoire en pages de 16 Ko.

Chaque bibliothèque native 64 bits doit être découpée en morceaux alignés sur 16 Ko au moins et, quand elle n'est
pas compressée, rangée dans l'APK à une position multiple de 16 Ko. Sinon l'appli ne se lance pas sur les téléphones
à pages de 16 Ko, et Google Play refuse la version.

Usage : pages16k.py <fichier.apk>
"""
import struct, sys, zipfile

PAGE = 16384
bad = []
with zipfile.ZipFile(sys.argv[1]) as z, open(sys.argv[1], 'rb') as raw:
    libs = [i for i in z.infolist() if i.filename.startswith(('lib/arm64-v8a/', 'lib/x86_64/')) and i.filename.endswith('.so')]
    for i in libs:
        data = z.read(i)
        if data[:4] != b'\x7fELF' or data[4] != 2:
            bad.append(i.filename + " : ce n'est pas une bibliothèque 64 bits")
            continue
        # la table des morceaux à charger : e_phnum entrées de e_phentsize octets à partir de e_phoff
        phoff, = struct.unpack_from('<Q', data, 0x20)
        phentsize, phnum = struct.unpack_from('<HH', data, 0x36)
        for n in range(phnum):
            p_type, = struct.unpack_from('<I', data, phoff + n * phentsize)
            p_align, = struct.unpack_from('<Q', data, phoff + n * phentsize + 0x30)
            if p_type == 1 and p_align < PAGE:
                bad.append("%s : morceaux alignés sur %d octets" % (i.filename, p_align))
                break
        if i.compress_type == zipfile.ZIP_STORED:
            raw.seek(i.header_offset + 26)
            name, extra = struct.unpack('<HH', raw.read(4))
            start = i.header_offset + 30 + name + extra
            if start % PAGE:
                bad.append("%s : rangée à la position %d, qui n'est pas un multiple de 16 Ko" % (i.filename, start))
print("bibliothèques 64 bits vérifiées dans %s : %d" % (sys.argv[1], len(libs)))
for b in bad:
    print("PAS PRÊTE POUR LES PAGES DE 16 Ko :", b)
sys.exit(1 if bad or not libs else 0)
