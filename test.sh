#!/bin/bash
# Checks the home screen's rules on this computer. Uses the JUnit files that come with Gradle, or set JUNIT to their folder.
set -e; cd "$(dirname "$0")"
find_jar() { find ${JUNIT:-~/.gradle $(dirname "$(readlink -f "$(command -v gradle)")")/..} -name "$1" 2>/dev/null | head -1; }
CP="$(find_jar 'junit-4.13*.jar'):$(find_jar 'hamcrest-core-1.3.jar')"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -nowarn -d "$T" -cp "$CP" src/app/carhome/launcher/{Logic,Tyres}.java test/unit/app/carhome/launcher/*.java
java -cp "$T:$CP" org.junit.runner.JUnitCore app.carhome.launcher.LogicTest app.carhome.launcher.TyresTest
