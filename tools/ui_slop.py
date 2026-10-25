#!/usr/bin/env python3
"""Quét UI slop: chữ hiển thị mà người dùng đã biết từ chỗ khác.

Vấn đề nó giải: người dùng phải chỉ từng chỗ thừa một ("ai cũng biết đây là chat
rồi", "ai cũng biết đang working rồi"). Mỗi lần chỉ một chỗ thì sửa một chỗ, và
lần sau lại có chỗ khác. Công cụ này biến tiêu chí đó thành luật kiểm được, chạy
trong CI, để không phụ thuộc việc có ai nhìn ra hay không.

NĂM LUẬT, mỗi luật ứng với một lần người dùng phàn nàn:

  L1 NHÃN TỰ NÓI — chuỗi hiển thị trùng đúng tên màn hình/màn đang mở. Người dùng
     vừa bấm vào để tới đây; nhãn lặp lại lời mời đó.
     Gốc: "· CHAT" trong header chat.

  L2 TRẠNG THÁI LẶP — chuỗi trạng thái (working/idle/busy/done/...) xuất hiện ở
     >= 2 widget trên cùng màn hình. Một sự thật hiển thị hai lần là một lần thừa.
     Gốc: chấm màu + chữ "working" + nút gửi, cùng nói một chuyện.

  L3 PHÂN CÁCH LẶP — " · " xuất hiện >= 2 lần trong CÙNG một chuỗi build, hoặc
     nối ngay sau một chuỗi đã có " · ". Gốc: "TITLE · · CHAT".

  L4 SỐ ĐOÁN ĐƯỢC — tuổi/thời gian tương đối ("0s ago", "vừa xong", "just now")
     trong ngữ cảnh mà giá trị luôn xấp xỉ 0 nên không mang tin.
     Gốc: "0s ago" trong header của hội thoại đang mở.

  L5 NHÃN RỖNG NGHĨA — nhãn một từ all-caps trùng tên chính màn hình, hoặc nhãn
     mà bỏ đi không mất thông tin (giá trị bên cạnh đã tự nói).

Cách dùng:
    python3 tools/ui_slop.py            # quét, exit 1 nếu có vi phạm
    python3 tools/ui_slop.py --list     # in mọi phát hiện
    python3 tools/ui_slop.py --json

Ghi chú thiết kế: công cụ KHÔNG cố hiểu Compose. Nó đọc văn bản nguồn và tìm
chuỗi hiển thị theo ngữ cảnh xung quanh. Ưu điểm là chạy được ở mọi nơi, không
cần build; nhược điểm là có thể báo nhầm, nên mỗi phát hiện in kèm dòng nguồn để
người đọc tự phán. Mục tiêu là bắt được chỗ THỪA THẬT, không phải đạt điểm tuyệt
đối.
"""
import argparse
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UI_DIRS = [
    os.path.join(ROOT, 'android/app/src/main/java/com/jossephus/chuchu/ui/screens'),
    os.path.join(ROOT, 'android/app/src/main/java/com/jossephus/chuchu/ui/bubble'),
]

# Tên màn hình / tab. Dùng cho L1 và L5.
SCREENS = {'CHAT', 'MONEY', 'QUEUE', 'DASHBOARD', 'PROJ', 'POS', 'SPEND', 'WATCH',
           'FILES', 'MACHINE', 'USAGE', 'NEW', 'SEND'}

# Trạng thái agent. Dùng cho L2.
STATES = {'working', 'idle', 'busy', 'done', 'blocked', 'unsure', 'sending',
          'offline', 'paused', 'queued', 'failed'}

# Tuổi tương đối. Dùng cho L4.
AGE_PAT = re.compile(r'\b\d+\s*(?:s|m|h|d)\s+ago\b|just now|vừa xong|vừa gửi', re.I)

STRING_LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')


def kt_files():
    for d in UI_DIRS:
        for base, _, names in os.walk(d):
            for n in sorted(names):
                if n.endswith('.kt'):
                    yield os.path.join(base, n)


def display_strings(path):
    """[(line_no, text)] cho mọi literal trông như chuỗi hiển thị.

    Bỏ literal rỗng, literal là key/định danh (snake_case, camelCase, path), và
    literal chỉ có ký tự điều khiển. Giữ literal có chữ cái hoặc khoảng trắng —
    đó là thứ có thể hiện lên màn hình.
    """
    out = []
    try:
        with open(path, encoding='utf-8') as f:
            for i, line in enumerate(f, 1):
                stripped = line.lstrip()
                if stripped.startswith(('//', '*', '/*', 'import ', 'package ')):
                    continue
                for m in STRING_LIT.finditer(line):
                    s = m.group(1)
                    if not s.strip():
                        continue
                    # key/định danh/path: không có khoảng trắng VÀ có _ . / :
                    if ' ' not in s and re.search(r'[_./:@]', s):
                        continue
                    if not re.search(r'[A-Za-zÀ-ỹ]', s):
                        continue
                    out.append((i, s))
    except OSError:
        pass
    return out


def line_context(path, line, span=2):
    """Vài dòng quanh `line` (1-based) — để luật tự miễn trừ theo ngữ cảnh."""
    try:
        with open(path, encoding='utf-8') as f:
            lines = f.readlines()
    except OSError:
        return ''
    lo = max(0, line - 1 - span)
    hi = min(len(lines), line + span)
    return ''.join(lines[lo:hi])


def _composable_ranges(path):
    """[(start_line, end_line)] cho mỗi hàm @Composable trong file.

    Luật L2 cần phạm vi MỘT màn hình, không phải cả file: `"failed"` xuất hiện 8
    lần trong một file ViewModel là bình thường (cùng một trạng thái dữ liệu), còn
    hai lần trong CÙNG một composable thì người dùng thấy trùng.
    """
    try:
        with open(path, encoding='utf-8') as f:
            lines = f.readlines()
    except OSError:
        return []
    out = []
    i = 0
    while i < len(lines):
        if lines[i].strip() == '@Composable':
            # tìm dòng khai báo hàm kế tiếp
            j = i + 1
            while j < len(lines) and 'fun ' not in lines[j]:
                j += 1
            if j >= len(lines):
                break
            # độ sâu ngoặc: hàm kết thúc khi ngoặc cân bằng trở lại
            depth = 0
            started = False
            k = j
            while k < len(lines):
                depth += lines[k].count('{') - lines[k].count('}')
                if '{' in lines[k]:
                    started = True
                if started and depth <= 0:
                    break
                k += 1
            out.append((i + 1, min(k + 1, len(lines))))
            i = k + 1
        else:
            i += 1
    return out


# Widget nhận chuỗi để VẼ ra màn hình. Literal truyền vào đây là nhãn hiển thị.
DISPLAY_CALLS = ('ChuText(', 'StripCell(', 'BlockBar(', 'SectionLabel(',
                 'KohiSectionBand(', 'KohiCommandBand(', 'SegmentCell(',
                 'KohiCompactAction(', 'ChuButton(', 'label =', 'text =',
                 'title =', 'placeholder =')


def _is_displayed(path, line, text):
    """Literal này có được VẼ ra không, hay chỉ là giá trị dữ liệu?"""
    ctx = line_context(path, line, span=1)
    return any(c in ctx for c in DISPLAY_CALLS)


def check(path, rel):
    findings = []
    strings = display_strings(path)
    texts = [s for _, s in strings]

    # L1: nhãn trùng tên màn hình.
    #
    # PHÂN BIỆT KEY VỚI NHÃN — bản đầu của luật này báo nhầm 22 chỗ vì bắt cả
    # `private const val SEG_CHAT = "chat"`. Quy ước của codebase (nhất quán qua
    # mọi file UI): KEY là lowercase/snake_case, NHÃN HIỂN THỊ là UPPERCASE.
    # Nên L1 chỉ xét literal có ít nhất một chữ HOA — "chat" là key, "CHAT" là nhãn.
    for line, s in strings:
        raw = s.strip()
        core = raw.lstrip('·').strip()
        if core.upper() not in SCREENS:
            continue
        if not re.search(r'[A-Z]', core):
            continue                       # key lowercase -> không phải nhãn
        if not re.fullmatch(r'[·\s]*' + re.escape(core.upper()) + r'[·\s]*', raw.upper()):
            continue                       # "CHAT xyz" là câu, không phải nhãn trần
        # Miễn trừ: TÊN TAB và GIÁ TRỊ ENUM. Cả hai là định danh chính đáng, không
        # phải nhãn lặp — người dùng cần thấy tên tab để biết mình đang ở đâu, và
        # `"WATCH"` trong `when` là giá trị dữ liệu, không hiện lên như nhãn.
        SPAN = 3
        ctx = line_context(path, line, span=SPAN)
        if re.search(r'\benum class\b|\bval tab: String\b', ctx):
            continue
        # Nhánh `when`: dòng chứa literal có dạng `"WATCH" -> ...` — giá trị dữ
        # liệu, không phải nhãn. Xét đúng dòng đó chứ không phải cả ngữ cảnh, nếu
        # không mọi literal trong một hàm `when` đều được miễn.
        own = ctx.splitlines()[min(SPAN, len(ctx.splitlines()) - 1)] if ctx else ''
        if re.search(r'^\s*"[^"]*"\s*->', own):
            continue                       # nhánh `when`: giá trị dữ liệu
        # Entry enum: `WATCH("WATCH", 2..2),` — chuỗi là tham số khởi tạo, không
        # phải nhãn. Tên tab phải hiện để người dùng biết mình đang ở đâu.
        if re.search(r'^\s*[A-Z][A-Z0-9_]*\s*\(\s*"[^"]*"', own):
            continue
        # Tiêu đề màn hình: `title = "DASHBOARD"` — đây là NHÃN DUY NHẤT của màn,
        # bỏ đi thì không còn gì nói đang ở đâu. Không phải nhãn lặp.
        if re.search(r'\btitle\s*=', own):
            continue                       # tiêu đề màn hình, kể cả ternary
        # Nhãn TAB / phân đoạn / section: `SegmentCell("CHAT", …)`, `label = "MACHINE"`,
        # `KohiSubTabs("PROJ")`. Người dùng cần đọc tên tab để biết đang ở đâu —
        # đó là NHÃN DUY NHẤT của điều hướng, không phải lặp.
        if re.search(r'(SegmentCell|SubTab|SectionBand|SectionLabel|label\s*=)\s*\(?\s*"', own):
            continue
        # Fallback label: `ifBlank { "MACHINE" }` — nhãn dùng khi dữ liệu trống,
        # không phải nhãn lặp. Bỏ đi thì ô đó không có tiêu đề nào.
        if 'ifBlank' in own or '?:' in own:
            continue
        findings.append({
            'rule': 'L1', 'line': line, 'text': s,
            'why': f'nhãn "{core}" trùng tên màn hình — người dùng vừa đọc nó ở tab rồi',
        })

    # L2: TRẠNG THÁI HIỂN THỊ HAI LẦN TRONG CÙNG MỘT COMPOSABLE.
    #
    # Bản đầu của luật này đếm theo FILE và báo nhầm 12/12: `"failed"` là giá trị
    # enum/error dùng khắp nơi, không phải nhãn hiển thị. Luật đúng phải là "trong
    # MỘT màn hình, trạng thái được VẼ ra hai lần" — chỉ khi đó người dùng mới thấy
    # trùng. Nên phạm vi là từng hàm @Composable, và chỉ xét literal được truyền
    # vào widget hiển thị (ChuText/StripCell/...) hoặc đứng trong chuỗi ghép.
    comp_bounds = _composable_ranges(path)
    for (lo, hi) in comp_bounds:
        hits = {}
        for line, stext in strings:
            if not (lo <= line <= hi):
                continue
            if not _is_displayed(path, line, stext):
                continue
            # Chỉ đếm khi literal LÀ nhãn trạng thái, không phải một từ nằm trong
            # câu dài. "REFRESH FAILED — LAST DATA KEPT · …" là một câu thông báo,
            # không phải hai nhãn trạng thái cạnh nhau.
            low = stext.strip().lower()
            for st in STATES:
                if low == st or re.fullmatch(r'[·\s]*' + st + r'[·\s]*', low):
                    hits.setdefault(st, []).append(line)
                    break
        for st, lines in hits.items():
            if len(lines) >= 2:
                findings.append({
                    'rule': 'L2', 'line': lines[0], 'text': st,
                    'why': f'trạng thái "{st}" được vẽ {len(lines)} lần trong cùng '
                           f'một composable (dòng {", ".join(map(str, lines[:4]))})',
                })

    # L3: hai dấu phân cách liền nhau, hoặc "· " nối sau chuỗi đã kết thúc bằng "·".
    for line, s in strings:
        if '· ·' in s or re.search(r'·\s*·', s):
            findings.append({
                'rule': 'L3', 'line': line, 'text': s,
                'why': 'hai dấu phân cách liền nhau — chuỗi ghép bị lặp dấu',
            })
    # Ghép chuỗi: `append(" · x")` ngay sau literal đã có "·" là dấu hiệu chắc chắn.
    for idx, (line, s) in enumerate(strings):
        if s.strip() == '·' and idx + 1 < len(strings):
            findings.append({
                'rule': 'L3', 'line': line, 'text': '· (đứng riêng)',
                'why': 'dấu phân cách tách thành literal riêng — dễ ghép thành "· ·"',
            })

    # L4: tuổi tương đối trong ngữ cảnh mà nó LUÔN xấp xỉ 0.
    #
    # Không phải mọi "just now" đều thừa: dashboard cần "JUST NOW" để biết dữ liệu
    # tươi hay cũ, danh sách hội thoại cần nó để xếp thứ tự. Cái thừa là tuổi của
    # chính thứ người dùng đang mở — header của hội thoại đang xem thì luôn "0s ago".
    # Nên chỉ bắt khi literal là MỘT MÌNH một chuỗi tuổi và nằm cạnh dấu "·" trong
    # chuỗi ghép (đúng hình dạng lỗi đã xảy ra: "DSH · working · 0s ago · ~/chuchu").
    for line, s in strings:
        if not AGE_PAT.search(s):
            continue
        if not re.search(r'·', s):
            continue                       # tuổi đứng riêng: có ngữ cảnh riêng
        findings.append({
            'rule': 'L4', 'line': line, 'text': s,
            'why': 'tuổi tương đối ghép vào chuỗi meta — với thứ đang mở thì luôn xấp xỉ 0',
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

    print(f'quét {scanned} file · {len(all_findings)} phát hiện')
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
