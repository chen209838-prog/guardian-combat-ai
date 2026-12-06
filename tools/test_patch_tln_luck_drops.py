import unittest

from patch_tln_luck_drops import patch_luck_drops


class PatchLuckDropsTest(unittest.TestCase):
    def test_changes_only_the_kubejs_source_accessor(self):
        original = (
            b'NativeEvents.onEvent(LivingDropsEvent,event=>{\r\n'
            b'  var p=event.getSource().getEntity()\r\n'
            b'  if(!(p instanceof ServerPlayer) || p.isCreative())return\r\n'
            b'})\r\n'
        )
        self.assertEqual(
            patch_luck_drops(original),
            original.replace(b'.getEntity()', b'.getActual()'),
        )

    def test_rejects_changed_or_ambiguous_scripts(self):
        matches = b'var p=event.getSource().getEntity()'
        for script in (b'', matches + b'\n' + matches, patch_luck_drops(matches)):
            with self.subTest(script=script), self.assertRaises(ValueError):
                patch_luck_drops(script)
