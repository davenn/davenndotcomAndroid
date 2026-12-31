#!/bin/sh
# Tests the flight detection on any computer with Java 17 or newer. No Android needed.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d)
src=app/src/main/java/com/davenn/travelbuddy
javac -d "$out" $src/Fix.java $src/Airports.java $src/Detector.java $src/Drives.java $src/Matcher.java test/DetectorTest.java
java -cp "$out" com.davenn.travelbuddy.DetectorTest app/src/main/assets/airports.txt
rm -r "$out"
