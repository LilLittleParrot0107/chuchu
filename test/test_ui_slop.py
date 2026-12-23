#!/usr/bin/env python3
"""Tests for tools/ui_slop.py covering rules L1-L8 and false-positive guards."""
import os
import sys
import tempfile
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, 'tools'))

import ui_slop  # noqa: E402


def scan_source(src, rel='android/app/src/main/java/com/jossephus/chuchu/ui/screens/Sample.kt'):
    with tempfile.NamedTemporaryFile('w', suffix='.kt', delete=False,
                                     encoding='utf-8') as f:
        f.write(src)
        path = f.name
    try:
        return ui_slop.check(path, rel)
    finally:
        os.unlink(path)


class CatchesRealRegressions(unittest.TestCase):

    def test_label_repeating_screen_name(self):
        found = scan_source('''
@Composable
fun Header() {
    ChuText("· CHAT", style = type.labelSmall, color = colors.textSecondary)
}
''')
        self.assertTrue(any(f['rule'] == 'L1' for f in found), found)

    def test_age_folded_into_meta_chain(self):
        found = scan_source('''
@Composable
fun MetaRow() {
    ChuText("DSH · working · 0s ago · ~/chuchu", style = type.labelSmall)
}
''')
        self.assertTrue(any(f['rule'] == 'L4' for f in found), found)

    def test_state_painted_twice_in_one_composable(self):
        found = scan_source('''
@Composable
fun Meta() {
    ChuText("working", style = type.labelSmall, color = colors.warning)
    StripCell("working", "1", colors.warning)
}
''')
        self.assertTrue(any(f['rule'] == 'L2' for f in found), found)

    def test_double_separator_literal_and_append(self):
        found = scan_source('''
@Composable
fun Band() {
    ChuText("TITLE · · CHAT", style = type.label)
    val s = buildString {
        append("a ·")
        append("· b")
    }
}
''')
        l3 = [f for f in found if f['rule'] == 'L3']
        self.assertGreaterEqual(len(l3), 2, found)

    def test_raw_double_middot_without_alpha(self):
        found = scan_source('''
@Composable
fun Band() {
    ChuText("· ·", style = type.label)
}
''')
        self.assertTrue(any(f['rule'] == 'L3' for f in found), found)

    def test_self_ratio_and_size_ratio(self):
        found = scan_source('''
@Composable
fun Header() {
    ChuText("${entries.size}/${tabs.size}", style = type.labelSmall)
    ChuText("${x}/${x}", style = type.labelSmall)
}
''')
        l5 = [f for f in found if f['rule'] == 'L5']
        self.assertEqual(2, len(l5), found)

    def test_hardcoded_color_monospace_and_shape(self):
        found = scan_source('''
@Composable
fun Card() {
    Box(Modifier.background(Color(0xFF112233), RoundedCornerShape(4.dp))) {
        ChuText("hi", style = type.body.copy(fontFamily = FontFamily.Monospace))
    }
}
''')
        rules = {f['rule'] for f in found}
        self.assertTrue({'L6', 'L7', 'L8'}.issubset(rules), found)


class DoesNotCryWolf(unittest.TestCase):

    def test_enum_keys_and_comparisons_are_not_labels(self):
        found = scan_source('''
private const val SEG_CHAT = "chat"
private fun f(mode: String) = mode == "WATCH" || mode != "OPT" || mode.equals("CHAT")
''')
        self.assertEqual([], found)

    def test_tab_name_is_not_slop(self):
        found = scan_source('''
enum class Group(val tab: String) {
    WATCH("WATCH", 2..2),
    OPT("OPT", 3..3),
}
''')
        self.assertEqual([], found)

    def test_when_branch_is_data(self):
        found = scan_source('''
private fun color(v: String?) = when (v) {
    "ENTRY" -> colors.success
    "WATCH" -> colors.warning
    else -> null
}
''')
        self.assertEqual([], found)

    def test_section_label_and_fallback_are_not_slop(self):
        found = scan_source('''
@Composable
fun Page() {
    SectionLabel("USAGE")
    SettingsSectionHeader("SETTINGS")
    KohiSectionBand(label = s.host.ifBlank { "MACHINE" })
    ChuText("·", style = type.labelSmall)
}
''')
        self.assertEqual([], found)

    def test_state_word_inside_a_sentence_is_not_a_label(self):
        found = scan_source('''
@Composable
fun Notice() {
    KohiNoticeBand(text = "REFRESH FAILED · LAST DATA KEPT")
    KohiNoticeBand(text = "SCAN FAILED")
}
''')
        self.assertFalse(any(f['rule'] == 'L2' for f in found), found)

    def test_theme_files_and_allow_comments_are_exempt(self):
        theme_found = scan_source('''
val c = Color(0xFF112233)
val f = FontFamily.Monospace
val s = RoundedCornerShape(4.dp)
''', rel='android/app/src/main/java/com/jossephus/chuchu/ui/theme/MyTheme.kt')
        self.assertEqual([], theme_found)

        allow_found = scan_source('''
Box(
    Modifier
        .background(Color.Black.copy(alpha = 0.5f)) // ui_slop:allow-color
        .clip(RoundedCornerShape(10.dp)) // ui_slop:allow-shape
)
''')
        self.assertEqual([], allow_found)

    def test_transparent_and_unspecified_are_allowed(self):
        found = scan_source('''
val a = Color.Transparent
val b = Color.Unspecified
''')
        self.assertEqual([], found)

    def test_whole_app_is_clean(self):
        found = []
        for path in ui_slop.kt_files():
            found.extend(ui_slop.check(path, os.path.relpath(path, ROOT)))
        self.assertEqual(
            [], found,
            'UI slop found:\n' + '\n'.join(
                f"  {f['rule']} {f['file']}:{f['line']} {f['text']!r} — {f['why']}"
                for f in found),
        )


if __name__ == '__main__':
    unittest.main(verbosity=2)
