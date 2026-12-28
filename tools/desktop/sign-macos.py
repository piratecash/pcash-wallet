"""Sign the JDK, native dependencies and P.CASH inside a staged jpackage image."""
import hashlib
import os
from pathlib import Path
import plistlib
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile


def run(*args):
    subprocess.run(args, check=True)


def sign(paths, *args):
    result = subprocess.run(["/usr/bin/codesign", "--force", "--options", "runtime", "--timestamp",
                             "--sign", key, *args, *paths])
    if result.returncode:
        raise SystemExit("Developer ID signing failed. Check the codesign error above. No upload was made.")
    run("/usr/bin/codesign", "--verify", "--strict", *paths)


def digest(data):
    return hashlib.sha256(data).hexdigest().encode()


MWEB_SIDECAR = "mwebd/macos-arm64/mwebd-sidecar-macos-arm64"


def is_macho(source, entry):
    if entry.file_size < 12 or entry.filename.endswith(".class"):
        return False
    with source.open(entry) as stream:
        header = stream.read(12)
    for order in ("little", "big"):
        magic = int.from_bytes(header[:4], order)
        if magic in (0xFEEDFACE, 0xFEEDFACF):
            return True
        if magic in (0xCAFEBABE, 0xCAFEBABF):
            # A Java class (including DebugProbesKt.bin) shares the FAT magic.
            cpu = int.from_bytes(header[8:12], order)
            return cpu in (7, 0x01000007, 12, 0x0100000C, 0x0200000C)
    return False


def stage_jar(jar, scratch):
    # Keep both slices and drivers with identical filenames separate.
    natives = {}
    with zipfile.ZipFile(jar) as source:
        for entry in source.infolist():
            if not entry.filename.endswith((".dylib", ".jnilib")):
                if not is_macho(source, entry):
                    continue
                # Review newly bundled executables before signing them with our ID.
                if entry.filename != MWEB_SIDECAR or not jar.name.startswith("transport-jvm-"):
                    raise SystemExit(f"Unexpected Mach-O in {jar.name}: {entry.filename}")
            if entry.filename in natives:
                raise SystemExit(f"Duplicate library in {jar.name}")
            lib = scratch / str(len(natives)) / Path(entry.filename).name
            lib.parent.mkdir(parents=True)
            lib.write_bytes(source.read(entry))
            natives[entry.filename] = lib
        if natives and any(n.upper().startswith("META-INF/") and n.upper().endswith((".RSA", ".DSA", ".EC", ".SF"))
                           for n in source.namelist()):
            raise SystemExit(f"Cannot rewrite signed JAR {jar}")
    return natives


def repack_jar(jar, natives, scratch):
    tmp = scratch / "signed.jar"
    with zipfile.ZipFile(jar) as source, zipfile.ZipFile(tmp, "w") as out:
        for entry in source.infolist():
            name = entry.filename
            if name in natives:
                data = natives[name].read_bytes()
            elif name.endswith(".sha256") and name[:-7] in natives:
                data = digest(natives[name[:-7]].read_bytes())
            else:
                data = source.read(entry)
            out.writestr(entry, data)
    with zipfile.ZipFile(tmp) as signed:
        for name, path in natives.items():
            if signed.read(name) != path.read_bytes():
                raise SystemExit(f"Signed file changed in {jar.name}: {name}")
    tmp.replace(jar)


# Bump this scope whenever the native signing policy changes. Binding the input
# hash to the signed identifier prevents a different valid library from being
# substituted by renaming a file in the cache or modifying an unsigned index.
NATIVE_SCOPE = "cash.p.terminal.native.v1"


def native_identifier(path):
    h = hashlib.sha256()
    h.update(os.fsencode(path.name) + b"\0")
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            h.update(chunk)
    return f"{NATIVE_SCOPE}.{h.hexdigest()}"


def requirement(key, team, identifier):
    return ('anchor apple generic and certificate leaf[field.1.2.840.113635.100.6.1.13] exists'
            f' and certificate leaf[subject.OU] = "{team}" and certificate leaf = H"{key}"'
            f' and identifier "{identifier}"')


def valid_native(path, req):
    return subprocess.run(["/usr/bin/codesign", "--verify", "--strict", "--all-architectures",
                           "-R=" + req, path], stderr=subprocess.DEVNULL).returncode == 0


def cache_directory(key, team):
    if os.getenv("PCASH_MACOS_SIGN_CACHE", "1") == "0":
        return None
    root = Path.home() / "Library/Caches"
    for component in ("cash.p.terminal.signing", team, key):
        root /= component
        root.mkdir(mode=0o700, exist_ok=True)
        st = root.lstat()
        if not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077:
            raise SystemExit(f"Unsafe signing cache directory: {root}")
    return root


def restore_native(entry, path, req):
    # Verify a private snapshot. Never execute, link or install a cache path.
    try:
        fd = os.open(entry, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    except FileNotFoundError:
        return False
    with os.fdopen(fd, "rb") as source:
        st = os.fstat(fd)
        if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid() or st.st_nlink != 1:
            raise SystemExit(f"Unsafe signing cache entry: {entry}")
        with tempfile.TemporaryDirectory(dir=path.parent) as tmp:
            candidate = Path(tmp) / path.name
            with candidate.open("xb") as out:
                shutil.copyfileobj(source, out)
            candidate.chmod(stat.S_IMODE(path.stat().st_mode) & 0o777)
            if not valid_native(candidate, req):
                print(f"Ignoring invalid cache entry for {path.name}", flush=True)
                return False
            candidate.replace(path)
    return True


def sign_native_files(libs, cache, key, team):
    hits = 0
    for index, lib in enumerate(libs, 1):
        identifier = native_identifier(lib)
        req = requirement(key, team, identifier)
        if cache is not None and restore_native(cache / identifier, lib, req):
            hits += 1
            continue
        print(f"[{index}/{len(libs)}] Signing {lib.name}", flush=True)
        sign([lib], "--identifier", identifier)
        if not valid_native(lib, req):
            raise SystemExit(f"Unexpected Developer ID or native identifier: {lib.name}")
        if cache is not None:
            # Commit each signature immediately, independently of later prompts,
            # notarization and the release staging directory's cleanup.
            with tempfile.TemporaryDirectory(dir=cache) as tmp:
                snapshot = Path(tmp) / "signed"
                shutil.copyfile(lib, snapshot)
                snapshot.chmod(0o600)
                snapshot.replace(cache / identifier)
    print(f"Native signatures reused: {hits}/{len(libs)}. Newly signed: {len(libs) - hits}.", flush=True)
    return hits


def sign_libraries(contents, scratch, key, team):
    jars = {}
    libs = []
    for jar in sorted((contents / "app").glob("*.jar")):
        natives = stage_jar(jar, scratch / jar.name)
        if natives:
            jars[jar] = natives
            libs.extend(natives.values())
    for lib in sorted(contents.rglob("*")):
        # The runtime's main executable seals its Info.plist and resources.
        # Sign it with the runtime bundle below, never as a standalone dylib.
        if lib == contents / "runtime/Contents/MacOS/libjli.dylib":
            continue
        if not lib.is_symlink() and lib.is_file() and (lib.suffix in (".dylib", ".jnilib") or lib.name == "jspawnhelper"):
            libs.append(lib)
    sign_native_files(libs, cache_directory(key, team), key, team)
    for jar, natives in jars.items():
        repack_jar(jar, natives, scratch)
    for lib in libs:
        sidecar = Path(str(lib) + ".sha256")
        if sidecar.exists():
            sidecar.write_bytes(digest(lib.read_bytes()))


if __name__ == "__main__":
    app = Path(sys.argv[1])
    contents = app / "Contents"
    resources = contents / "app/resources"
    java = os.environ["JAVA_HOME"]
    bundle = "cash.p.terminal"
    ids = subprocess.check_output(["security", "find-identity", "-v", "-p", "codesigning"], text=True)
    matches = re.findall(r'([A-Fa-f0-9]{40}) "(Developer ID Application: .*? \(([A-Z0-9]{10})\))"', ids)
    choices = [(sha, owner) for sha, name, owner in matches
               if os.getenv("MACOS_SIGN_IDENTITY") in (None, sha, name)
               and os.getenv("MACOS_TEAM_ID", owner) == owner]
    if len(choices) != 1:
        raise SystemExit("Select one Developer ID Application with MACOS_TEAM_ID and MACOS_SIGN_IDENTITY")
    key, team = choices[0]
    group = f"{team}.{bundle}"
    plist = contents / "Info.plist"
    if plistlib.loads(plist.read_bytes())["CFBundleIdentifier"] != bundle:
        raise SystemExit("Incorrect bundle ID")
    jar, = (contents / "app").glob("desktopApp-*.jar")
    main = subprocess.check_output([java + "/bin/javap", "-p", "-c", "-classpath", jar,
                                    "cash.p.terminal.desktop.MainKt"], text=True)
    if "DesktopAppDataKt.initializeProtectedMacStorage:()V" not in main:
        raise SystemExit("Missing protected storage in packaged app")
    run("plutil", "-replace", "LSMinimumSystemVersion", "-string", "15.0", plist)
    run("xcrun", "clang", "-fobjc-arc", "-arch", "arm64", "-mmacosx-version-min=15.0",
        "-I" + java + "/include", "-I" + java + "/include/darwin",
        f'-DPCASH_TEAM="{team}"', "-framework", "Security", "-framework", "Foundation",
        # Keep the random staging directory out of the Mach-O install name.
        "-dynamiclib", "-install_name", "@rpath/libpcash_storage.dylib",
        "tools/desktop/MacStorage.m", "-o", resources / "libpcash_storage.dylib")
    with tempfile.TemporaryDirectory(dir=app.parent) as temp:
        scratch = Path(temp)
        entitlement = "com.apple.security.application-groups"
        rights = plistlib.loads(Path("desktopApp/macos-entitlements.plist").read_bytes())
        # All native libraries now have our Team ID, including those loaded from JARs.
        rights.pop("com.apple.security.cs.disable-library-validation", None)
        rights[entitlement] = [group, group + ".tor"]
        main_rights = scratch / "wallet.plist"
        main_rights.write_bytes(plistlib.dumps(rights))
        tor_rights = scratch / "tor.plist"
        tor_rights.write_bytes(plistlib.dumps({entitlement: [group + ".tor"]}))
        sign_libraries(contents, scratch, key, team)
        tor = resources / "tor/tor"
        sign([tor], "--identifier", bundle + ".tor", "--entitlements", tor_rights)
        sign([contents / "runtime"])
        sign([app], "--identifier", bundle, "--entitlements", main_rights)
        for path, identifier, expected in [(app, bundle, [group, group + ".tor"]),
                                           (tor, bundle + ".tor", [group + ".tor"])]:
            req = requirement(key, team, identifier)
            run("codesign", "--verify", "--strict", "--deep", "-R=" + req, path)
            actual = subprocess.check_output(["codesign", "-d", "--entitlements", "-", "--xml", path])
            if plistlib.loads(actual).get(entitlement) != expected:
                raise SystemExit("Incorrect App Groups on " + str(path))
