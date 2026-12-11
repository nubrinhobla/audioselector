#!/usr/bin/env python3
# Impede regressões nas templates de shell do HalOverlayInstaller.
#
# Dentro de uma string Kotlin delimitada por três aspas o compilador interpola
# "$NOME"; um "$VAR" que seja variável de shell (e não constante Kotlin) vira
# erro de compilação -- foi o que quebrou o build da v4.0.1 ("$STAGE").
# Aqui só é permitido "$CONSTANTE_KOTLIN" ou "@@VAR".
import re
import sys

PATH = 'app/src/main/java/br/com/audioselector/tv/data/HalOverlayInstaller.kt'
KNOWN = {
    'STAGE_DIR', 'LIB_FILE_NAME', 'LIB64_FILE_NAME', 'POLICY_FILE_NAME',
    'POLICY_MOUNT_TARGET', 'PROP_HDMI_PCM', 'HAL_DUMP_SIGNATURE',
    'HAL_DUMP_SIGNATURE_ALT', 'MARKER_MOUNTED', 'MARKER_HAL_LOADED',
    'MARKER_POLICY_LOADED', 'MARKER_RESTORED', 'MARKER_NOT_ROOT',
    'copyBlock', 'mountBlock', 'propBlock',
}

src = open(PATH, encoding='utf-8').read()
blocks = re.findall(r'val template = """(.*?)"""\.trimIndent\(\)', src, re.S)
problems = []
for i, block in enumerate(blocks):
    for m in re.finditer(r'\$(\{?)([A-Za-z_][A-Za-z0-9_]*)', block):
        if m.group(2) not in KNOWN:
            ctx = block[max(0, m.start() - 50):m.start() + 50].replace('\n', ' ')
            problems.append('template %d: $%s -> ...%s...' % (i, m.group(2), ctx))

if problems:
    print('ERRO: interpolacao Kotlin invalida nas templates (use @@VAR):')
    print('\n'.join(problems))
    sys.exit(1)

print('templates OK (%d templates)' % len(blocks))
