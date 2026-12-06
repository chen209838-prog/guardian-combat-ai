"""Prepare the TLN rc38 combat balance script for KubeJS 2101."""

import argparse
from pathlib import Path
import re


LEGACY_ATTACKER = re.compile(
    rb"        // [^\r\n]*getEntity[^\r\n]*\r?\n"
    rb"        var attacker = null\r?\n"
    rb".*?"
    rb"(?=        if \(!\(attacker instanceof Player\)\) return)",
    re.DOTALL,
)


def patch_combat_balance(source: bytes) -> bytes:
    # KubeJS maps the Java damage source to getActual, getImmediate and getType.
    if (source.count(b'source.getDirectEntity()') != 2
            or source.count(b'String(source.type().msgId())') != 1
            or source.count(b'source.getEntity()') != 1
            or source.count(b'        if (!(attacker instanceof Player)) return') != 1):
        raise ValueError('Expected the original TLN rc38 combat balance source accessors.')
    newline = b'\r\n' if b'\r\n' in source else b'\n'
    patched, count = LEGACY_ATTACKER.subn(b'        var attacker = source.getActual()' + newline, source)
    if count != 1 or patched.count(b'source.getDirectEntity()') != 1:
        raise ValueError('Expected one TLN rc38 attacker lookup with an arrow fallback.')
    return (patched.replace(b'source.getDirectEntity()', b'source.getImmediate()', 1)
            .replace(b'String(source.type().msgId())', b'String(source.getType())', 1))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Extracted 24_combat_balance.js')
    parser.add_argument('output', type=Path, help='New script for a separate test instance')
    args = parser.parse_args()
    try:
        patched = patch_combat_balance(args.source.read_bytes())
        with args.output.open('xb') as output:
            output.write(patched)
    except (OSError, ValueError) as error:
        parser.exit(1, f'{error}\n')


if __name__ == '__main__':
    main()
