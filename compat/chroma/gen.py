#!/usr/bin/env python3
# Regenerates highlight/src/commonMain/kotlin/co/uzzu/kondor/highlight/{TokenTypes,Lexers}.kt from Chroma.
# Usage: compat/chroma/gen.py <chroma source dir>
# Runs the Go program next to this script (with the Chroma version in go.mod) for the style table,
# and translates the XML lexers' .NET regular expressions to ones that mean the same in Kotlin.
import html, os, re, subprocess, sys
import xml.etree.ElementTree as ET

CHROMA = sys.argv[1]
W = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(W))
DEST = os.path.join(ROOT, 'highlight/src/commonMain/kotlin/co/uzzu/kondor/highlight')
LEXERS = ['kotlin', 'c#', 'groovy', 'bash', 'xml']
STYLE = 'monokai'

WORD = r'\p{L}\p{Mn}\p{Nd}\p{Pc}'
SPACE = r'\f\n\r\t\x0B\x85\p{Z}'


class Unsupported(Exception):
    pass


def translate(p, dot_all):
    """Translates a .NET pattern, as Chroma compiles it with RegexOptions.Multiline, to java.util.regex syntax."""
    out = []
    i = 0
    if p.startswith('(?s)'):
        dot_all = True
        p = p[4:]
    elif p.startswith('(?m)'):
        p = p[4:]
    n = len(p)
    while i < n:
        c = p[i]
        if c == '\\':
            e = p[i + 1]
            i += 2
            if e == 'w':
                out.append(f'[{WORD}]')
            elif e == 'W':
                out.append(f'[^{WORD}]')
            elif e == 's':
                out.append(f'[{SPACE}]')
            elif e == 'S':
                out.append(f'[^{SPACE}]')
            elif e == 'd':
                out.append(r'\p{Nd}')
            elif e == 'D':
                out.append(r'\P{Nd}')
            elif e == 'b':
                out.append(f'(?:(?<=[{WORD}])(?![{WORD}])|(?<![{WORD}])(?=[{WORD}]))')
            elif e == 'B':
                out.append(f'(?:(?<=[{WORD}])(?=[{WORD}])|(?<![{WORD}])(?![{WORD}]))')
            elif e in 'pP':
                j = p.index('}', i)
                out.append('\\' + e + p[i:j + 1])
                i = j + 1
            elif e == 'x':
                out.append('\\x' + p[i:i + 2])
                i += 2
            elif e == 'u':
                out.append('\\u' + p[i:i + 4])
                i += 4
            elif e.isalpha() and e not in 'tnrfeaAzZG':
                raise Unsupported('\\' + e)
            else:
                out.append('\\' + e)
        elif c == '[':
            i = translate_class(p, i, out)
        elif c == '.':
            out.append(r'[\s\S]' if dot_all else r'[^\n]')
            i += 1
        elif c == '^':
            out.append(r'(?<![^\n])')
            i += 1
        elif c == '$':
            out.append(r'(?=\n|\z)')
            i += 1
        elif c == '{':
            m = re.match(r'\{\d+(,\d*)?\}', p[i:])
            if m:
                out.append(m.group(0))
                i += len(m.group(0))
            else:
                out.append(r'\{')
                i += 1
        elif c == '}':
            out.append(r'\}')
            i += 1
        elif c == '(' and p.startswith('(?', i):
            m = re.match(r'\(\?(:|=|!|<=|<!|>)', p[i:])
            if not m:
                raise Unsupported(p[i:i + 4])
            out.append(m.group(0))
            i += len(m.group(0))
        else:
            out.append(c)
            i += 1
    return ''.join(out)


def translate_class(p, i, out):
    i += 1
    parts = ['[']
    if p[i] == '^':
        parts.append('^')
        i += 1
    first = True
    while True:
        c = p[i]
        if c == ']' and not first:
            parts.append(']')
            i += 1
            break
        first = False
        if c == '\\':
            e = p[i + 1]
            i += 2
            if e == 'w':
                parts.append(WORD)
            elif e == 'W':
                parts.append(f'[^{WORD}]')
            elif e == 's':
                parts.append(SPACE)
            elif e == 'S':
                parts.append(f'[^{SPACE}]')
            elif e == 'd':
                parts.append(r'\p{Nd}')
            elif e == 'D':
                parts.append(r'\P{Nd}')
            elif e == 'b':
                parts.append(r'\x08')
            elif e in 'pP':
                j = p.index('}', i)
                parts.append('\\' + e + p[i:j + 1])
                i = j + 1
            elif e == 'x':
                parts.append('\\x' + p[i:i + 2])
                i += 2
            elif e == 'u':
                parts.append('\\u' + p[i:i + 4])
                i += 4
            elif e.isalpha() and e not in 'tnrfea':
                raise Unsupported('\\' + e + ' in class')
            else:
                parts.append('\\' + e)
        elif c in '[&]':
            parts.append('\\' + c)
            i += 1
        elif c == '-' and p[i + 1] == '[':
            raise Unsupported('class subtraction')
        else:
            parts.append(c)
            i += 1
    out.append(''.join(parts))
    return i


def kstr(s):
    if not re.search(r'[\\"$]', s):
        return '"' + s + '"'
    if '"""' not in s and not s.endswith('"'):
        return '"""' + re.sub(r'\$(?=[A-Za-z_{`])', "${'$'}", s) + '"""'
    out = []
    for ch in s:
        if ch in '\\"$':
            out.append('\\' + ch)
        else:
            out.append(ch)
    return '"' + ''.join(out) + '"'


def emitter(el):
    tag = el.tag
    if tag == 'token':
        return f'TokenEmitter(TokenType.{el.get("type")})'
    if tag == 'bygroups':
        return 'ByGroups(' + ', '.join(emitter(c) for c in el) + ')'
    if tag == 'usingself':
        return f'UsingSelf({kstr(el.get("state"))})'
    if tag == 'using':
        return f'Using({kstr(el.get("lexer"))})'
    raise Unsupported(tag)


def mutator(el):
    tag = el.tag
    if tag == 'push':
        state = el.get('state')
        return 'Push(' + ('' if state is None else ', '.join(kstr(s) for s in state.split(' '))) + ')'
    if tag == 'pop':
        return f'Pop({el.get("depth")})'
    if tag == 'include':
        return f'Include({kstr(el.get("state"))})'
    if tag == 'mutators':
        return 'Mutators(' + ', '.join(mutator(c) for c in el) + ')'
    raise Unsupported(tag)


types = []
style_attrs = {}
dump = subprocess.run(['go', 'run', '.', 'styles', STYLE], cwd=W, check=True, capture_output=True, text=True).stdout
for line in dump.splitlines():
    name, code, out = line.split('\t')
    types.append((name, int(code)))
    m = re.search(r'<span style="display:flex;"><span>(?:<span style="([^"]*)">)?x', out)
    if m.group(1) is not None:
        style_attrs[name] = m.group(1)
pre = re.match(r'<pre style="([^"]*)">', dump.splitlines()[0].split('\t')[2]).group(1)
type_names = {t for t, _ in types}

with open(os.path.join(DEST, 'TokenTypes.kt'), 'w') as f:
    f.write('// Generated by compat/chroma/gen.py from Chroma. Do not edit.\n')
    f.write('@file:Suppress("MagicNumber", "MaxLineLength")\n\npackage co.uzzu.kondor.highlight\n\n')
    f.write('/** Chroma\'s token types. */\ninternal enum class TokenType(val code: Int) {\n')
    for name, code in types:
        f.write(f'    {name}({code}),\n')
    f.write('}\n\n')
    f.write(f'/** The `style` attribute Chroma\'s HTML formatter writes for each token type with the {STYLE} style. */\n')
    f.write(f'internal const val {STYLE.capitalize()}PreStyle = {kstr(pre)}\n\n')
    f.write(f'internal val {STYLE.capitalize()}Styles: Map<TokenType, String> = mapOf(\n')
    for name, _ in types:
        if name in style_attrs:
            f.write(f'    TokenType.{name} to {kstr(style_attrs[name])},\n')
    f.write(')\n')

with open(os.path.join(DEST, 'Lexers.kt'), 'w') as f:
    f.write('// Generated by compat/chroma/gen.py from Chroma\'s XML lexers. Do not edit.\n')
    f.write('@file:Suppress("MaxLineLength", "LargeClass", "LongMethod", "StringShouldBeRawString")\n\npackage co.uzzu.kondor.highlight\n\n')
    names = []
    for lx in LEXERS:
        root = ET.parse(os.path.join(CHROMA, 'lexers/embedded', lx + '.xml')).getroot()
        cfg = root.find('config')
        name = cfg.findtext('name')
        ident = re.sub(r'[^A-Za-z0-9]', '', name.replace('#', 'Sharp')) + 'Lexer'
        names.append(ident)
        dot_all = cfg.findtext('dot_all') == 'true'
        for key in ['not_multiline', 'case_insensitive']:
            if cfg.findtext(key) == 'true':
                raise Unsupported(key)
        def strs(tag):
            return 'listOf(' + ', '.join(kstr(e.text) for e in cfg.findall(tag)) + ')'
        f.write(f'internal val {ident} = RegexLexer(\n')
        f.write(f'    LexerConfig(\n        name = {kstr(name)},\n        aliases = {strs("alias")},\n')
        f.write(f'        filenames = {strs("filename")},\n        aliasFilenames = {strs("alias_filename")},\n')
        f.write(f'        priority = {cfg.findtext("priority") or "0"}f,\n')
        f.write(f'        ensureNl = {"true" if cfg.findtext("ensure_nl") == "true" else "false"},\n    ),\n')
        f.write('    listOf(\n')
        for state in root.find('rules'):
            f.write(f'        State(\n            {kstr(state.get("name"))},\n            listOf(\n')
            for rule in state:
                pat = rule.get('pattern')
                em = None
                mu = None
                for child in rule:
                    if child.tag in ('push', 'pop', 'include', 'mutators', 'combined'):
                        mu = mutator(child)
                    else:
                        em = emitter(child)
                args = [kstr(translate(pat, dot_all)) if pat is not None else 'null', em or 'null', mu or 'null']
                f.write(f'                Rule({", ".join(args)}),\n')
            f.write('            ),\n        ),\n')
        f.write('    ),\n)\n\n')
    f.write('internal val Lexers: List<RegexLexer> = listOf(' + ', '.join(names) + ')\n')
for t in re.findall(r'TokenType\.(\w+)', open(os.path.join(DEST, 'Lexers.kt')).read()):
    assert t in type_names, t
print('ok')
