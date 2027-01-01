#!/bin/sh
# Tests how a reading is read and shown, on any computer with Java 17 or newer. No Android needed.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d)
javac -encoding UTF-8 -d "$out" app/src/main/java/com/davenn/glucosebuddy/Reading.java test/ReadingTest.java
java -cp "$out" com.davenn.glucosebuddy.ReadingTest
rm -r "$out"
