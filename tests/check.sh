#!/bin/bash
set -eu
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -d "$out" brand/Policy.java brand/SubFormat.java tests/Check.java
java -ea -cp "$out" Check
python3 backend/test_server.py
