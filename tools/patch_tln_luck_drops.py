"""Prepare the TLN rc38 luck-drop script for KubeJS 2101 in a test pack."""

import argparse
from pathlib import Path


OLD_CALL = b'var p=event.getSource().getEntity()'
FIXED_CALL = b'var p=event.getSource().getActual()'


def patch_luck_drops(source: bytes) -> bytes:
    # KubeJS 2101 exposes DamageSource.getEntity to Rhino as getActual.
    if source.count(OLD_CALL) != 1 or FIXED_CALL in source:
        raise ValueError('Expected exactly one unpatched TLN luck-drop source lookup.')
    return source.replace(OLD_CALL, FIXED_CALL, 1)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Extracted 30_reskillable_luck_drops.js')
    parser.add_argument('output', type=Path, help='New script for a separate test instance')
    args = parser.parse_args()
    try:
        patched = patch_luck_drops(args.source.read_bytes())
        with args.output.open('xb') as output:
            output.write(patched)
    except (OSError, ValueError) as error:
        parser.exit(1, f'{error}\n')


if __name__ == '__main__':
    main()
