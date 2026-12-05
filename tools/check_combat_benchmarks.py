"""Require all six combat benchmarks from a completed dedicated GameTest run."""

import argparse
import math
from pathlib import Path
import re
import sys


EXPECTED_CASES = {
    ("weaponsmith", 40.0, 1),
    ("weaponsmith", 40.0, 2),
    ("weaponsmith", 40.0, 3),
    ("cleric", 20.0, 3),
    ("fletcher", 20.0, 3),
    ("weaponsmith", 20.0, 3),
}
BENCHMARK = re.compile(
    r"VDA_BENCH role=(?P<role>\S+) zombieHP=(?P<zombie_hp>\S+) count=(?P<count>\d+) "
    r"villagerAlive=(?P<alive>true|false) hp=(?P<remaining_hp>\S+) "
    r"zombiesAlive=(?P<remaining>\d+) zombiesKilled=(?P<kills>\d+) "
    r"villagerRemoval=(?P<removal>\S+)"
)
REQUIRED_PASSED = re.compile(
    r"\[minecraft/GameTestServer\]: All [1-9]\d* required tests passed\b"
)
TEST_FAILURE = re.compile(
    r"\[minecraft/GameTestServer\]: [1-9]\d* (?:required|optional) tests? failed\b"
)


def case_label(case: tuple[str, float, int]) -> str:
    role, zombie_hp, count = case
    return f"role={role} zombieHP={zombie_hp:g} count={count}"


def check_log(log: str) -> list[str]:
    errors = []
    seen = set()
    for line in log.splitlines():
        failure = TEST_FAILURE.search(line)
        if failure:
            errors.append(failure.group().split("]: ", 1)[1])
        if not line.startswith("VDA_BENCH"):
            continue

        result = BENCHMARK.fullmatch(line.rstrip())
        if result is None:
            errors.append(f"Malformed benchmark record: {line}")
            continue
        try:
            case = (result["role"], float(result["zombie_hp"]), int(result["count"]))
            remaining_hp = float(result["remaining_hp"])
        except ValueError:
            errors.append(f"Invalid benchmark values: {line}")
            continue
        if case not in EXPECTED_CASES:
            errors.append(f"Unexpected benchmark: {case_label(case)}")
            continue
        if case in seen:
            errors.append(f"Duplicate benchmark: {case_label(case)}")
        seen.add(case)
        if (
            result["alive"] != "true"
            or not math.isfinite(remaining_hp)
            or remaining_hp <= 0
            or result["removal"] != "null"
            or int(result["remaining"]) != 0
            or int(result["kills"]) != case[2]
        ):
            errors.append(f"Benchmark did not pass: {line}")

    for case in sorted(EXPECTED_CASES - seen):
        errors.append(f"Missing benchmark: {case_label(case)}")
    if not REQUIRED_PASSED.search(log):
        errors.append("Missing required GameTest success summary")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    args = parser.parse_args()
    try:
        errors = check_log(args.log.read_text(encoding="utf-8"))
    except (OSError, UnicodeError) as error:
        parser.error(str(error))
    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    print(f"All {len(EXPECTED_CASES)} combat benchmarks passed in {args.log}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
