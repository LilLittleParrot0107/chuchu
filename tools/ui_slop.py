#!/usr/bin/env python3
"""Scan Kohi UI source files for UI slop and design-token regressions.

Rules:
  L1 Self-describing label repeating the active screen/tab name in a displayed widget.
  L2 Duplicate status word painted >= 2 times in the same @Composable.
  L3 Double middot separators ("· ·") or adjacent append("...·") / append("·...") hazards.
  L4 Relative age ("0s ago", "just now") concatenated into meta chains with "·".
  L5 Self-ratio or bare size-ratio count ("${x}/${x}", "${a.size}/${b.size}") with no unit.
  L6 Hardcoded Color(0x...) or Color.Black/White/... outside ui/theme/ (override: ui_slop:allow-color).
  L7 Hardcoded FontFamily.Monospace outside ui/theme/ (override: ui_slop:allow-font).
  L8 Raw RoundedCornerShape(...) outside ui/theme/ (override: ui_slop:allow-shape).

Usage:
    python3 tools/ui_slop.py
    python3 tools/ui_slop.py --list
    python3 tools/ui_slop.py --json
"""
import argparse
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UI_DIRS = [
    os.path.join(ROOT, 'android/app/src/main/java/com/jossephus/chuchu/ui'),
]

SCREENS = {
    'CHAT', 'MONEY', 'QUEUE', 'DASHBOARD', 'PROJ', 'OPT', 'POS', 'SPEND', 'WATCH',
    'FILES', 'MACHINE', 'USAGE', 'NEW', 'SEND', 'HOSTS', 'TERMINAL', 'SETTINGS',
}

STATES = {
    'working', 'idle', 'busy', 'done', 'blocked', 'unsure', 'sending',
    'offline', 'paused', 'queued', 'failed',
}

AGE_PAT = re.compile(r'\b\d+\s*(?:s|m|h|d)\s+ago\b|just now|vừa xong|vừa gửi', re.I)
STRING_LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')
HARDCODED_COLOR_RE = re.compile(
    r'\bColor\s*\(\s*0x[0-9A-Fa-f]+'
    r'|\bColor\.(?:Black|White|Gray|Red|Green|Blue|Yellow|Cyan|Magenta|DarkGray|LightGray)\b'
)
MONOSPACE_RE = re.compile(r'\bFontFamily\.Monospace\b')
RAW_ROUNDED_RE = re.compile(r'\bRoundedCornerShape\s*\(')
APPEND_LIT_RE = re.compile(r'\bappend\s*\(\s*"((?:[^"\\]|\\.)*)"\s*\)')
SELF_RATIO_RE = re.compile(r'^\s*\$\{([^}]+)\}\s*/\s*\$\{([^}]+)\}\s*$')

DISPLAY_CALLS = (
    'ChuText(', 'BasicText(', 'StripCell(', 'BlockBar(', 'SectionLabel(',
    'KohiSectionBand(', 'KohiCommandBand(', 'SegmentCell(',
    'KohiCompactAction(', 'ChuButton(', 'FilterPill(', 'TuiBadge(',
    'DetailSection(', 'KohiNoticeBand(', 'KohiFeedbackBand(',
    'SettingsSectionHeader(', 'label =', 'text =', 'title =', 'placeholder =',
)


def kt_files():
    for d in UI_DIRS:
        for base, _, names in os.walk(d):
            for n in sorted(names):
                if n.endswith('.kt'):
                    yield os.path.join(base, n)


def _strip_line_comment(line):
    """Remove trailing // comment outside string literals."""
    in_str = False
    esc = False
    i = 0
    while i < len(line):
        ch = line[i]
        if esc:
            esc = False
        elif ch == '\\' and in_str:
            esc = True
        elif ch == '"':
            in_str = not in_str
        elif ch == '/' and not in_str and i + 1 < len(line) and line[i + 1] == '/':
            return line[:i]
        i += 1
    return line


def _read_lines(path):
    try:
        with open(path, encoding='utf-8') as f:
            return f.readlines()
    except OSError:
        return []


def raw_string_literals(lines):
    """[(line_no, text)] for all non-comment string literals, including symbol-only ones."""
    out = []
    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith(('//', '*', '/*', 'import ', 'package ')):
            continue
        code = _strip_line_comment(line)
        for m in STRING_LIT.finditer(code):
            out.append((i, m.group(1)))
    return out


def display_strings(lines):
    """[(line_no, text)] for string literals that look like UI text."""
    out = []
    for i, s in raw_string_literals(lines):
        if not s.strip():
            continue
        if ' ' not in s and re.search(r'[_./:@]', s):
            continue
        if not re.search(r'[A-Za-zÀ-ỹ]', s):
            continue
        out.append((i, s))
    return out


def _line_context(lines, line, span=2):
    lo = max(0, line - 1 - span)
    hi = min(len(lines), line + span)
    return ''.join(lines[lo:hi])


def _is_displayed(lines, line):
    ctx = _line_context(lines, line, span=1)
    return any(c in ctx for c in DISPLAY_CALLS)


def _has_allow(lines, line, marker):
    own = lines[line - 1] if 1 <= line <= len(lines) else ''
    prev = lines[line - 2] if 2 <= line <= len(lines) else ''
    return marker in own or marker in prev


def _is_in_theme(rel):
    norm = rel.replace('\\', '/')
    return '/ui/theme/' in norm or norm.endswith('/ChuShapes.kt')


def _composable_ranges(lines):
    out = []
    i = 0
    while i < len(lines):
        if lines[i].strip() == '@Composable':
            j = i + 1
            while j < len(lines) and 'fun ' not in lines[j]:
                j += 1
            if j >= len(lines):
                break
            depth = 0
            started = False
            k = j
            while k < len(lines):
                code = _strip_line_comment(lines[k])
                depth += code.count('{') - code.count('}')
                if '{' in code:
                    started = True
                if started and depth <= 0:
                    break
                k += 1
            out.append((i + 1, min(k + 1, len(lines))))
            i = k + 1
        else:
            i += 1
    return out


def check(path, rel):
    findings = []
    lines = _read_lines(path)
    raw_lits = raw_string_literals(lines)
    strings = display_strings(lines)
    in_theme = _is_in_theme(rel)

    # L1: displayed label repeating screen/tab name.
    for line, s in strings:
        raw = s.strip()
        core = raw.lstrip('·').strip()
        if core.upper() not in SCREENS:
            continue
        if not re.search(r'[A-Z]', core):
            continue
        if not re.fullmatch(r'[·\s]*' + re.escape(core.upper()) + r'[·\s]*', raw.upper()):
            continue
        SPAN = 3
        ctx = _line_context(lines, line, span=SPAN)
        if re.search(r'\benum class\b|\bval tab: String\b', ctx):
            continue
        own = lines[line - 1] if 1 <= line <= len(lines) else ''
        if re.search(r'^\s*"[^"]*"\s*->', own):
            continue
        if re.search(r'\s(?:==|!=)\s|\.equals\s*\(|\s+to\s+|\bconst val\b', own):
            continue
        if re.search(r'^\s*[A-Z][A-Z0-9_]*\s*\(\s*"[^"]*"', own):
            continue
        if re.search(r'\btitle\s*=', own):
            continue
        if re.search(r'(SegmentCell|SubTab|SectionBand|SectionLabel|SettingsSectionHeader|label\s*=)\s*\(?\s*"', own):
            continue
        if 'ifBlank' in own or '?:' in own:
            continue
        if not _is_displayed(lines, line):
            continue
        findings.append({
            'rule': 'L1', 'line': line, 'text': s,
            'why': f'label "{core}" repeats active screen/tab name',
        })

    # L2: same status word painted >= 2 times in one @Composable.
    for (lo, hi) in _composable_ranges(lines):
        hits = {}
        for line, stext in strings:
            if not (lo <= line <= hi):
                continue
            if not _is_displayed(lines, line):
                continue
            low = stext.strip().lower()
            for st in STATES:
                if low == st or re.fullmatch(r'[·\s]*' + st + r'[·\s]*', low):
                    hits.setdefault(st, []).append(line)
                    break
        for st, hit_lines in hits.items():
            if len(hit_lines) >= 2:
                findings.append({
                    'rule': 'L2', 'line': hit_lines[0], 'text': st,
                    'why': f'status "{st}" painted {len(hit_lines)} times in same composable '
                           f'(lines {", ".join(map(str, hit_lines[:4]))})',
                })

    # L3: double middot separators in raw literals or adjacent append() calls.
    for line, s in raw_lits:
        if re.search(r'·\s*·', s):
            findings.append({
                'rule': 'L3', 'line': line, 'text': s,
                'why': 'repeated middot separator inside string literal',
            })
    prev_append = None
    for i, line in enumerate(lines, 1):
        code = _strip_line_comment(line)
        if code.lstrip().startswith(('import ', 'package ')):
            prev_append = None
            continue
        m = APPEND_LIT_RE.search(code)
        if m:
            txt = m.group(1)
            if prev_append is not None:
                prev_line, prev_txt = prev_append
                if i - prev_line <= 3 and prev_txt.rstrip().endswith('·') and txt.lstrip().startswith('·'):
                    findings.append({
                        'rule': 'L3', 'line': i, 'text': prev_txt + txt,
                        'why': 'adjacent append() calls join into double middot separator',
                    })
            prev_append = (i, txt)

    # L4: relative age folded into a "·" meta chain.
    for line, s in strings:
        if AGE_PAT.search(s) and '·' in s:
            findings.append({
                'rule': 'L4', 'line': line, 'text': s,
                'why': 'relative age folded into meta chain',
            })

    # L5: identical self-ratio or bare size-ratio count in a displayed string.
    for line, s in raw_lits:
        m = SELF_RATIO_RE.match(s)
        if not m:
            continue
        left, right = m.group(1).strip(), m.group(2).strip()
        if not _is_displayed(lines, line):
            continue
        if left == right or (left.endswith('.size') and right.endswith('.size')):
            findings.append({
                'rule': 'L5', 'line': line, 'text': s,
                'why': f'self-ratio or bare size count "{left}/{right}" carries no unit or contrast',
            })

    # L6/L7/L8: design-token hygiene outside ui/theme/.
    if not in_theme:
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if stripped.startswith(('//', '*', '/*', 'import ', 'package ')):
                continue
            code = _strip_line_comment(line)
            if HARDCODED_COLOR_RE.search(code) and not _has_allow(lines, i, 'ui_slop:allow-color'):
                findings.append({
                    'rule': 'L6', 'line': i, 'text': code.strip(),
                    'why': 'hardcoded color outside ui/theme/ (use ChuColors or // ui_slop:allow-color)',
                })
            if MONOSPACE_RE.search(code) and not _has_allow(lines, i, 'ui_slop:allow-font'):
                findings.append({
                    'rule': 'L7', 'line': i, 'text': code.strip(),
                    'why': 'FontFamily.Monospace outside ui/theme/ (use theme font + fontFeatureSettings = "tnum")',
                })
            if RAW_ROUNDED_RE.search(code) and not _has_allow(lines, i, 'ui_slop:allow-shape'):
                findings.append({
                    'rule': 'L8', 'line': i, 'text': code.strip(),
                    'why': 'raw RoundedCornerShape() outside ui/theme/ (use ChuShapes or // ui_slop:allow-shape)',
                })

    return [dict(f, file=rel) for f in findings]


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument('--json', action='store_true')
    ap.add_argument('--list', action='store_true')
    args = ap.parse_args(argv)

    all_findings = []
    scanned = 0
    for path in kt_files():
        scanned += 1
        rel = os.path.relpath(path, ROOT)
        all_findings.extend(check(path, rel))

    by_rule = {}
    for f in all_findings:
        by_rule[f['rule']] = by_rule.get(f['rule'], 0) + 1

    if args.json:
        print(json.dumps({'scanned': scanned, 'findings': all_findings,
                          'by_rule': by_rule}, ensure_ascii=False, indent=1))
        return 1 if all_findings else 0

    print(f'scanned {scanned} files · {len(all_findings)} findings')
    for rule in sorted(by_rule):
        print(f'  {rule}: {by_rule[rule]}')
    if args.list or all_findings:
        print()
        for f in sorted(all_findings, key=lambda x: (x['rule'], x['file'], x['line'])):
            print(f"  {f['rule']} {f['file']}:{f['line']}")
            print(f"      {f['text']!r}")
            print(f"      {f['why']}")
    return 1 if all_findings else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
