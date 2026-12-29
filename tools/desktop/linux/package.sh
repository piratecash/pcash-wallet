#!/usr/bin/env bash
set -euo pipefail
mkdir -p /build/src
cd /build/src
tar -xf -
./gradlew :desktopApp:packageDeb "-PdesktopPackageVersion=$PACKAGE_VERSION" \
    --build-cache --no-daemon --no-watch-fs --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process '-Dorg.gradle.jvmargs=-Xmx5g -Dfile.encoding=UTF-8'

deb=(desktopApp/build/compose/binaries/main/deb/*.deb)
[[ ${#deb[@]} == 1 && -f "${deb[0]}" ]]
[[ $(dpkg-deb -f "${deb[0]}" Architecture) == amd64 ]]
[[ $(dpkg-deb -f "${deb[0]}" Version) == "$PACKAGE_VERSION" ]]
[[ $(dpkg-deb -f "${deb[0]}" Depends) == *fonts-noto-color-emoji* ]]

# Compose's DEB task skips the createDistributable hook that makes Tor executable.
tor_dir=opt/p.cash/lib/app/resources/tor
output="/out/$PACKAGE_FILENAME"
dpkg-deb --raw-extract "${deb[0]}" /build/unpacked
if [[ -x /build/unpacked/$tor_dir/tor ]]; then
    cp "${deb[0]}" "$output"
else
    chmod 0755 "/build/unpacked/$tor_dir/tor"
    dpkg-deb -Zzstd --build /build/unpacked "$output"
fi
mkdir /build/check
dpkg-deb --fsys-tarfile "$output" | tar -xf - -C /build/check "./$tor_dir"
LD_LIBRARY_PATH="/build/check/$tor_dir" "/build/check/$tor_dir/tor" --version
