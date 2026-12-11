#!/usr/bin/env bash
# KS-0008 (AC-2, AC-3): run the `tests` workflow's job commands on a clean Linux copy in Docker.
#
# The copy is the working tree as git would commit it: tracked and new (not ignored) files, with the
# file modes from git's index, text files with the line endings git stores (LF, except files whose
# attributes say eol=crlf), and no build output or node_modules. It is packed into a tar and
# unpacked inside the container, because a Windows bind mount would lose the executable bits.
#
# 1. kb-server:   eclipse-temurin:25-jdk, `./gradlew check` (no chmod)  -> must exit 0
# 2. kb-explorer: node:22,               `npm ci && npm test`           -> must exit 0
# 3. both again with one injected failing test                         -> must exit non-zero
#
# Run from the repository root in Git Bash: bash specs/changes/KS-0008-*/ci-linux-run.sh
# Output: ci-linux-run.log next to this script. Exit code 0 when all four outcomes are as expected.
set -u
export MSYS_NO_PATHCONV=1

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(git rev-parse --show-toplevel)"
LOG="$HERE/ci-linux-run.log"
WORK="$(mktemp -d)"
TAR="$WORK/snapshot.tar"
# Windows paths for Windows programs (python, docker): MSYS_NO_PATHCONV turns off Git Bash's conversion.
TARW="$(cygpath -w "$TAR" 2>/dev/null || echo "$TAR")"
ROOTW="$(cygpath -w "$ROOT" 2>/dev/null || echo "$ROOT")"
trap 'rm -rf "$WORK"' EXIT

exec > >(tee "$LOG") 2>&1
echo "KS-0008 Linux CI run, $(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "commit base: $(git -C "$ROOT" rev-parse --short HEAD) (plus the uncommitted working tree)"

python - "$ROOTW" "$TARW" <<'PY'
import io, os, subprocess, sys, tarfile
root, out = sys.argv[1], sys.argv[2]
def git(*args, input=None):
    return subprocess.run(['git', '-C', root, *args], input=input, capture_output=True, check=True).stdout
modes = {}
for entry in git('ls-files', '-s', '-z').split(b'\0'):
    if entry:
        meta, path = entry.split(b'\t', 1)
        modes[path.decode()] = int(meta.split()[0], 8)
files = [p.decode() for p in git('ls-files', '--cached', '--others', '--exclude-standard', '-z').split(b'\0') if p]
skip = ('build/', 'node_modules/', '.kb-index/', 'dist/', '.gradle/')
# Line endings as committed: git (core.autocrlf / eol attributes) stores text with LF unless eol=crlf.
attrs = git('check-attr', '-z', '--stdin', 'eol', input=b'\0'.join(p.encode() for p in files)) if files else b''
parts = attrs.split(b'\0')
crlf = {parts[i].decode() for i in range(0, len(parts) - 2, 3) if parts[i + 2] == b'crlf'}
count = normalised = 0
with tarfile.open(out, 'w') as tar:
    for path in sorted(set(files)):
        full = os.path.join(root, path)
        if any(f'/{s}' in f'/{path}' for s in skip) or not os.path.isfile(full):
            continue
        data = open(full, 'rb').read()
        if path not in crlf and b'\0' not in data[:8000] and b'\r\n' in data:
            data = data.replace(b'\r\n', b'\n')
            normalised += 1
        info = tarfile.TarInfo(path)
        info.size = len(data)
        info.mode = 0o755 if modes.get(path, 0o100644) & 0o111 else 0o644
        tar.addfile(info, io.BytesIO(data))
        count += 1
print(f'snapshot: {count} files, {normalised} with CRLF stored as LF, {len(crlf)} kept CRLF (eol=crlf); '
      f'kb-server/gradlew mode {oct(modes.get("kb-server/gradlew", 0))}')
PY
[ -s "$TAR" ] || { echo "RESULT: FAIL (no snapshot written)"; exit 1; }

run() { # image, title, shell commands (run in /work). Runs as root, like the snapshot's owner; the
       # execute bit is still required, so the gradlew check below stays meaningful.
  local image="$1" title="$2" script="$3"
  echo
  echo "=== $title ($image) ==="
  docker run --rm -v "$TARW:/snapshot.tar:ro" -v ks8-gradle:/root/.gradle -v ks8-npm:/root/.npm "$image" \
    bash -c "set -e; mkdir /work && tar -xf /snapshot.tar -C /work && cd /work && $script"
  local status=$?
  echo "=== $title: exit $status ==="
  return $status
}

TOTALS='for f in build/test-results/test/*.xml; do grep -o "<testsuite [^>]*" "$f"; done | grep -oE "(tests|failures|errors|skipped)=\"[0-9]+\"" | awk -F\" "{a[\$1]+=\$2} END{print \"JUnit totals:\", \"tests=\" a[\"tests=\"], \"failures=\" a[\"failures=\"], \"errors=\" a[\"errors=\"], \"skipped=\" a[\"skipped=\"]}"'
FAIL_JAVA='mkdir -p src/test/java/io/kbserver && printf "package io.kbserver;\nclass CiMustFailTest { @org.junit.jupiter.api.Test void fails() { org.junit.jupiter.api.Assertions.fail(\"KS-0008 injected failure\"); } }\n" > src/test/java/io/kbserver/CiMustFailTest.java'
FAIL_TS='printf "import { test } from \"node:test\";\nimport assert from \"node:assert/strict\";\ntest(\"KS-0008 injected failure\", () => assert.fail(\"injected\"));\n" > src/ci-must-fail.test.ts'

ok=0
run eclipse-temurin:25-jdk "kb-server green: ./gradlew check" "cd kb-server && ls -l gradlew && java -version 2>&1 | head -1 && (./gradlew check --no-daemon; s=\$?; $TOTALS; exit \$s)" || ok=1
run node:22 "kb-explorer green: npm ci && npm test" "cd kb-explorer && node --version && npm ci && npm test" || ok=1
if run eclipse-temurin:25-jdk "kb-server must fail: ./gradlew check with an injected failing test" "cd kb-server && $FAIL_JAVA && ./gradlew check --no-daemon -q"; then
  echo "UNEXPECTED: kb-server passed with a failing test"; ok=1
else
  echo "expected: kb-server failed with the injected failing test"
fi
if run node:22 "kb-explorer must fail: npm ci && npm test with an injected failing test" "cd kb-explorer && $FAIL_TS && npm ci --silent && npm test"; then
  echo "UNEXPECTED: kb-explorer passed with a failing test"; ok=1
else
  echo "expected: kb-explorer failed with the injected failing test"
fi
echo
[ $ok -eq 0 ] && echo "RESULT: PASS (green runs exit 0, injected failures exit non-zero)" || echo "RESULT: FAIL"
exit $ok
