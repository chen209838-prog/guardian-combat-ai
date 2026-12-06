import unittest

from patch_tln_combat_balance import patch_combat_balance


ORIGINAL = b'''  function isRealBowArrow(source) {
    var projectile = source.getDirectEntity()
    return projectile instanceof AbstractArrow
  }
        try { msgId = String(source.type().msgId()) } catch (ignored) {}
        // getEntity may be unavailable.
        var attacker = null
        try { attacker = source.getEntity() } catch (ignored) {}
        if (!attacker && kind === 'bow') attacker = source.getDirectEntity().getOwner()
        if (!(attacker instanceof Player)) return
        event.setNewDamage(prior * 2.5)
'''

EXPECTED = b'''  function isRealBowArrow(source) {
    var projectile = source.getImmediate()
    return projectile instanceof AbstractArrow
  }
        try { msgId = String(source.getType()) } catch (ignored) {}
        var attacker = source.getActual()
        if (!(attacker instanceof Player)) return
        event.setNewDamage(prior * 2.5)
'''


class PatchCombatBalanceTest(unittest.TestCase):
    def test_updates_kubejs_accessors_without_changing_the_damage_rule(self):
        self.assertEqual(patch_combat_balance(ORIGINAL), EXPECTED)
        self.assertEqual(patch_combat_balance(ORIGINAL.replace(b'\n', b'\r\n')),
                         EXPECTED.replace(b'\n', b'\r\n'))

    def test_rejects_already_patched_or_unrecognized_input(self):
        for source in (EXPECTED, ORIGINAL + ORIGINAL, ORIGINAL.replace(b'var attacker = null', b'var attacker')):
            with self.subTest(source=source), self.assertRaises(ValueError):
                patch_combat_balance(source)
