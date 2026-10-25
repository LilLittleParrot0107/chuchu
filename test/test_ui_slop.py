#!/usr/bin/env python3
"""Test cho tools/ui_slop.py — công cụ phải bắt được lỗi thật và KHÔNG báo nhầm.

Công cụ quét UI slop chỉ có giá trị nếu hai điều đúng:
  1. Nó bắt được đúng những lỗi đã xảy ra (nếu không thì nó là đồ trang trí).
  2. Nó không báo nhầm trên code đang sạch (nếu không thì người ta tắt nó đi).

Mỗi mẫu dưới đây là một lỗi THẬT đã xảy ra trong dự án này, kèm ngữ cảnh đầy đủ
để không bị miễn trừ nhầm. Bộ đếm "không báo nhầm" chạy trên chính mã nguồn app.

    python3 test/test_ui_slop.py
"""
import os
import sys
import tempfile
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, 'tools'))

import ui_slop  # noqa: E402


def scan_source(src):
    """Chạy công cụ trên một đoạn Kotlin trong file tạm."""
    with tempfile.NamedTemporaryFile('w', suffix='.kt', delete=False,
                                     encoding='utf-8') as f:
        f.write(src)
        path = f.name
    try:
        return ui_slop.check(path, 'sample.kt')
    finally:
        os.unlink(path)


class CatchesRealRegressions(unittest.TestCase):
    """Mỗi test là một lỗi đã thật sự xảy ra và đã được người dùng báo."""

    def test_label_repeating_screen_name(self):
        """26/10: header chat có '· CHAT' — người dùng: "ai cũng biết đây là chat"."""
        found = scan_source('''
@Composable
fun Header() {
    ChuText("· CHAT", style = type.labelSmall, color = colors.textSecondary)
}
''')
        self.assertTrue(any(f['rule'] == 'L1' for f in found), found)

    def test_age_folded_into_meta_chain(self):
        """26/10: 'DSH · working · 0s ago · ~/chuchu' — bốn thứ, ba thứ thừa."""
        found = scan_source('''
@Composable
fun MetaRow() {
    ChuText("DSH · working · 0s ago · ~/chuchu", style = type.labelSmall)
}
''')
        self.assertTrue(any(f['rule'] == 'L4' for f in found), found)

    def test_state_painted_twice_in_one_composable(self):
        """26/10: chấm màu + chữ 'working' trong cùng một hàng meta."""
        found = scan_source('''
@Composable
fun Meta() {
    ChuText("working", style = type.labelSmall, color = colors.warning)
    StripCell("working", "1", colors.warning)
}
''')
        self.assertTrue(any(f['rule'] == 'L2' for f in found), found)

    def test_double_separator(self):
        """26/10: 'TITLE · · CHAT' — dấu phân cách ghép hai lần."""
        found = scan_source('''
@Composable
fun Band() {
    ChuText("TITLE · · CHAT", style = type.label)
}
''')
        self.assertTrue(any(f['rule'] == 'L3' for f in found), found)


class DoesNotCryWolf(unittest.TestCase):
    """Code đang sạch phải không sinh phát hiện — nếu không công cụ sẽ bị tắt."""

    def test_enum_keys_are_not_labels(self):
        """`const val SEG_CHAT = "chat"` là key, không phải nhãn hiển thị."""
        found = scan_source('''
private const val SEG_CHAT = "chat"
''')
        self.assertEqual([], found)

    def test_tab_name_is_not_slop(self):
        """Tên tab phải hiện để biết đang ở đâu."""
        found = scan_source('''
enum class Group(val tab: String) {
    WATCH("WATCH", 2..2),
    PROJ("PROJ", 3..5),
}
''')
        self.assertEqual([], found)

    def test_when_branch_is_data(self):
        """`"WATCH" -> colors.warning` là giá trị dữ liệu."""
        found = scan_source('''
private fun color(v: String?) = when (v) {
    "ENTRY" -> colors.success
    "WATCH" -> colors.warning
    else -> null
}
''')
        self.assertEqual([], found)

    def test_section_label_is_not_slop(self):
        """`SectionLabel("USAGE")` đặt tên cho vùng nội dung — nhãn duy nhất của nó."""
        found = scan_source('''
@Composable
fun Page() {
    SectionLabel("USAGE")
    UsagePage(readout)
}
''')
        self.assertEqual([], found)

    def test_fallback_label_is_not_slop(self):
        """`ifBlank { "MACHINE" }` là nhãn dùng khi dữ liệu trống."""
        found = scan_source('''
@Composable
fun Host() {
    KohiSectionBand(label = s.host.ifBlank { "MACHINE" })
}
''')
        self.assertEqual([], found)

    def test_state_word_inside_a_sentence_is_not_a_label(self):
        """'REFRESH FAILED — LAST DATA KEPT' là câu, không phải hai nhãn trạng thái."""
        found = scan_source('''
@Composable
fun Notice() {
    KohiNoticeBand(text = "REFRESH FAILED · LAST DATA KEPT")
    KohiNoticeBand(text = "SCAN FAILED")
}
''')
        self.assertFalse(any(f['rule'] == 'L2' for f in found), found)

    def test_whole_app_is_clean(self):
        """Mã nguồn hiện tại không còn vi phạm — nếu có, đây là hồi quy."""
        found = []
        for path in ui_slop.kt_files():
            found.extend(ui_slop.check(path, os.path.relpath(path, ROOT)))
        self.assertEqual(
            [], found,
            'UI slop quay lại:\n' + '\n'.join(
                f"  {f['rule']} {f['file']}:{f['line']} {f['text']!r} — {f['why']}"
                for f in found),
        )


if __name__ == '__main__':
    unittest.main(verbosity=2)
