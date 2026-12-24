#!/bin/bash
set -eu
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -d "$out" brand/Policy.java tests/Check.java
java -ea -cp "$out" Check
