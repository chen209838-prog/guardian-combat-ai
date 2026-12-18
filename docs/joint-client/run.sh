#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../../.." && pwd)
work=$(mktemp -d)
echo "Test project: $work"
cp -R "$root/thl2026/neoforge/"{src,build.gradle,settings.gradle,gradle.properties} "$work/"
cp "$here/FieldCheck.java" "$work/src/main/java/dev/tln/ci/"
cp -R "$root/guardian-combat-ai/src/main" "$work/guardian"
cd "$work"
cat >> build.gradle <<'GRADLE'

sourceSets {
    guardian {
        java.srcDir 'guardian/java'
        resources.srcDir 'guardian/resources'
        compileClasspath += sourceSets.main.compileClasspath
    }
}
neoForge {
    mods { guardian_combat_ai { sourceSet sourceSets.guardian } }
    runs {
        client {
            client()
            systemProperty 'tln.ci.nativeLab', 'true'
            jvmArgument '-Xmx2600m'
        }
    }
}
jar { exclude '**/FieldCheck*.class' }
GRADLE
exec gradle "${@:-runClient}"
