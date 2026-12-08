#!/bin/bash
set -euo pipefail
mkdir -p /build/src /build/input
cd /build/src
tar -xf -
./gradlew -I /tools/windows.init.gradle :desktopApp:stageWindowsClasspath --no-daemon --no-watch-fs --build-cache \
    --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process '-Dorg.gradle.jvmargs=-Xmx5g' --console=plain
cd /build
jlink --module-path /opt/winjdk/jmods \
    --add-modules java.desktop,java.compiler,java.instrument,java.management,java.naming,java.sql,jdk.crypto.ec,jdk.localedata,jdk.unsupported \
    --no-header-files --no-man-pages --strip-debug --output /build/win-runtime
mkdir -p image verify
python3 - <<'PY'
import zipfile
from pathlib import Path
with zipfile.ZipFile('/opt/winjdk/jmods/jdk.jpackage.jmod') as jmod:
    Path('image/P.CASH.exe').write_bytes(jmod.read('classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe'))
PY
node /tools/brand.mjs
python3 /tools/package.py
