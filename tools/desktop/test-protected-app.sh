#!/bin/bash
# Optional integration test. Runs only a disposable probe with its own bundle ID, App Groups and entry point.
set -euo pipefail
cd "$(dirname "$0")/../.."
zip=${1:-desktopApp/build/outputs/desktop/macos-arm64/p.cash-apple-arm64.zip}
work=$(mktemp -d /private/tmp/pcash-probe.XXXXXXXX)
trap 'rm -rf "$work"' EXIT
jdk=$(/usr/libexec/java_home -v 21)
ditto -x -k "$zip" "$work"
app="$work/P.CASH.app"
contents="$app/Contents"
codesign --verify --deep --strict "$app"
codesign -d --entitlements - --xml "$app" > "$work/rights.plist"
team=$(codesign -dv --verbose=4 "$app" 2>&1 | sed -n 's/^TeamIdentifier=//p')
[[ $team =~ ^[A-Z0-9]{10}$ ]]
key=$(security find-identity -v -p codesigning | awk -v team="($team)" '/Developer ID Application:/ && index($0,team) {print $2}')
[[ $key =~ ^[0-9A-Fa-f]{40}$ ]]
probe="cash.p.terminal.storagecheck"
mkdir -p "$work/probe"
# Compile a bridge which cannot name either production group or the real legacy directory.
python3 - "$work" "$probe" <<'PY'
from pathlib import Path
import sys
work = Path(sys.argv[1])
code = Path("tools/desktop/MacStorage.m").read_text().replace('@"cash.p.terminal"', '@"' + sys.argv[2] + '"')
a = code.index('NSURL *support = [fm URLForDirectory:')
b = code.index('NSURL *root = [fm', a)
(work / 'Probe.m').write_text(code[:a] + f'NSURL *support = [NSURL fileURLWithPath:@"{work}/probe" isDirectory:YES];\n        ' + code[b:])
PY
grep -Fq "$work/probe" "$work/Probe.m"
if grep -Fq 'NSApplicationSupportDirectory' "$work/Probe.m"; then exit 1; fi
lib="$contents/app/resources/libpcash_storage.dylib"
xcrun clang -Wall -Werror -fobjc-arc -mmacosx-version-min=15.0 -I"$jdk/include" -I"$jdk/include/darwin" \
    "-DPCASH_TEAM=\"$team\"" -framework Security -framework Foundation -dynamiclib "$work/Probe.m" -o "$lib"
codesign -f --sign "$key" --options runtime --timestamp=none "$lib"
cat > "$work/StorageCheck.java" <<'JAVA'
import cash.p.terminal.network.DesktopAppDataKt;
import java.nio.file.*;
public class StorageCheck {
    public static void main(String[] args) throws Exception {
        DesktopAppDataKt.initializeProtectedMacStorage();
        Path wallet = DesktopAppDataKt.secureDesktopAppDataDirectory().toPath();
        Path tor = DesktopAppDataKt.desktopTorDataDirectory().toPath();
        if (!wallet.toString().contains(".storagecheck/") || !tor.toString().contains(".storagecheck.tor/"))
            throw new IllegalStateException("Unexpected container");
        if (!Files.isSameFile(wallet, Path.of(args[0], "p.cash"))) throw new IllegalStateException("Wrong compatibility link");
        Path marker = wallet.resolve("probe-only.txt");
        if ("write".equals(args[1])) Files.writeString(marker, "synthetic");
        if (!Files.readString(marker).equals("synthetic")) throw new IllegalStateException("Marker missing");
        System.loadLibrary("sqlcipher_jni");
        System.load(Path.of(System.getProperty("skiko.library.path"), "libskiko-macos-arm64.dylib").toString());
        System.out.println("Storage check passed: " + wallet);
    }
}
JAVA
"$jdk/bin/javac" -proc:none -cp "$contents/app/*" "$work/StorageCheck.java"
"$jdk/bin/jar" cf "$contents/app/check.jar" -C "$work" StorageCheck.class
cfg="$contents/app/P.CASH.cfg"
sed -i '' -e 's/^app.mainclass=.*/app.mainclass=StorageCheck/' \
    -e '/^\[Application\]$/a\
app.classpath=$APPDIR/check.jar
' "$cfg"
[[ $(grep '^app.mainclass=' "$cfg") == app.mainclass=StorageCheck ]]
plutil -replace CFBundleIdentifier -string "$probe" "$contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :com.apple.security.application-groups:0 $team.$probe" -c "Set :com.apple.security.application-groups:1 $team.$probe.tor" "$work/rights.plist"
codesign --force --options runtime --timestamp=none --sign "$key" --identifier "$probe" --entitlements "$work/rights.plist" "$app"
"$contents/MacOS/P.CASH" "$work/probe" write
"$contents/MacOS/P.CASH" "$work/probe" read
