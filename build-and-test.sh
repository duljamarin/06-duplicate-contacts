#!/usr/bin/env bash
# Builds and tests without Maven (it is not installed here), then runs the deduper on the sample.
# With Maven available, `mvn test` does the same thing using the pom.
set -euo pipefail
cd "$(dirname "$0")"

JUNIT_VERSION=1.11.4
JUNIT_JAR=lib/junit-platform-console-standalone.jar
CP_SEP=":"
[[ "${OS:-}" == "Windows_NT" ]] && CP_SEP=";"

if [[ ! -f "$JUNIT_JAR" ]]; then
  mkdir -p lib
  echo "downloading the JUnit console launcher..."
  curl -sSL -o "$JUNIT_JAR" \
    "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/${JUNIT_VERSION}/junit-platform-console-standalone-${JUNIT_VERSION}.jar"
fi

rm -rf target/classes target/test-classes
mkdir -p target/classes target/test-classes

echo "compiling..."
javac -encoding UTF-8 -d target/classes $(find src/main/java -name '*.java')
javac -encoding UTF-8 -cp "target/classes${CP_SEP}${JUNIT_JAR}" -d target/test-classes \
  $(find src/test/java -name '*.java')

echo "testing..."
java -Dstdout.encoding=UTF-8 -jar "$JUNIT_JAR" execute \
  -cp "target/classes${CP_SEP}target/test-classes${CP_SEP}src/test/resources" \
  --select-package=com.contacts.dedupe --details=summary

echo
echo "running on the sample address book..."
java -Dstdout.encoding=UTF-8 -cp target/classes com.contacts.dedupe.Main \
  06-duplicate-contacts/contacts.csv
