#!/usr/bin/env bash
# Build, test, and package. Needs only a JDK (17 or newer).
set -euo pipefail
cd "$(dirname "$0")"
rm -rf out && mkdir -p out/classes out/test
javac -d out/classes src/main/java/gateway/*.java
javac -cp out/classes -d out/test src/test/java/gateway/*.java
java -cp out/classes:out/test gateway.AllTests
printf 'Main-Class: gateway.Main\n' > out/manifest.txt
jar cfm out/ai-gateway.jar out/manifest.txt -C out/classes .
echo "Built out/ai-gateway.jar"
