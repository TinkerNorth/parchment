# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.source_lex comment stripping and comma splitting."""

from __future__ import annotations

import unittest

from parchment_verify.source_lex import (
    split_token_commas,
    split_top_level_commas,
    strip_comments_and_strings,
    strip_kotlin_comments,
)


class SourceLexTest(unittest.TestCase):
    def test_strip_kotlin_comments_handles_nested_blocks_and_preserves_strings(self) -> None:
        src = (
            'val url = "https://example.com /* keep */" // trailing\n'
            'val raw = """line1 // keep\n/* keep */"""\n'
            "/* outer /* nested */ still comment\n"
            "*/val after = 1\n"
        )
        stripped = strip_kotlin_comments(src)
        self.assertIn('"https://example.com /* keep */"', stripped)
        self.assertIn('"""line1 // keep\n/* keep */"""', stripped)
        self.assertNotIn("trailing", stripped)
        self.assertNotIn("still comment", stripped)
        self.assertIn("val after = 1", stripped)
        self.assertEqual(stripped.count("\n"), src.count("\n"))

    def test_strip_comments_and_strings_hollows_literals_and_preserves_newlines(self) -> None:
        src = '/* c1\nc2 */\nval s = "hello\\nworld"\nval c = \'x\'\n'
        stripped = strip_comments_and_strings(src, is_kotlin=True)
        self.assertEqual(stripped.count("\n"), src.count("\n"))
        self.assertNotIn("hello", stripped)
        self.assertNotIn("c1", stripped)
        self.assertIn('val s = ""', stripped)
        self.assertIn("val c = ''", stripped)

    def test_split_top_level_commas_and_token_commas(self) -> None:
        text = 'a: Map<String, List<Int>>, b: String = "x, y", c: Pair<Int, Int>'
        parts = split_top_level_commas(text, track_angles=True, track_strings=True, strip_items=True)
        self.assertEqual(parts, ["a: Map<String, List<Int>>", 'b: String = "x, y"', "c: Pair<Int, Int>"])

        tokens = ["a", "<", "X", ",", "Y", ">", ",", "b", "(", "1", ",", "2", ")", ",", "c"]
        grouped = split_token_commas(tokens, text_getter=lambda s: s)
        self.assertEqual(grouped, [["a", "<", "X", ",", "Y", ">"], ["b", "(", "1", ",", "2", ")"], ["c"]])


if __name__ == "__main__":
    unittest.main()
