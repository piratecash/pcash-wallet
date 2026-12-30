import hashlib
import os
import shutil
import subprocess
import uuid
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

root = Path("/build")
os.chdir(root)
image = Path("image")
app = image / "app"
runtime = image / "runtime"
version = os.environ["PACKAGE_VERSION"]
parts = version.split(".")
if len(parts) != 3 or not all(n.isascii() and n.isdecimal() and int(n) <= limit for n, limit in zip(parts, (255, 255, 65535))):
    raise ValueError("Expected MSI version major.minor.build (maximum 255.255.65535)")
exe = image / "P.CASH.exe"
assert exe.is_file()
shutil.copytree("input", app, dirs_exist_ok=True)
shutil.copytree("win-runtime", runtime, dirs_exist_ok=True)
for name in ["msvcp140.dll", "vcruntime140.dll", "vcruntime140_1.dll"]:
    shutil.copy2(runtime / "bin" / name, image / name)
skiko_natives = next(app.glob("skiko-awt-runtime-all-*.jar"))
with zipfile.ZipFile(skiko_natives) as jar:
    for name in ["skiko-windows-x64.dll", "skiko-windows-x64.dll.sha256", "icudtl.dat"]:
        (app / name).write_bytes(jar.read(name))
# Holds the natives of every system; skiko.library.path makes Skiko load the extracted ones instead.
skiko_natives.unlink()
assert hashlib.sha256((app / "skiko-windows-x64.dll").read_bytes()).hexdigest() == (app / "skiko-windows-x64.dll.sha256").read_text().strip()
# Keep in sync with packagedNativeLibraries in desktopApp/build.gradle.kts.
expected_dlls = {
    "sqlcipher_jni.dll", "beam_sdk_kmp.dll", "openpnp-capture.dll", "jnidispatch.dll",
    "monerujo.dll", "zcash_sdk_kmp.dll", "dashjbls.dll", "usb4java.dll", "hidapi.dll",
}
actual_dlls = {f.name for f in (app / "resources").glob("*.dll") if f.is_file()}
if actual_dlls != expected_dlls:
    raise RuntimeError(
        f"Windows DLL mismatch: missing={sorted(expected_dlls - actual_dlls)}, "
        f"unexpected={sorted(actual_dlls - expected_dlls)}"
    )
with zipfile.ZipFile(app / "pcash-desktop.jar") as jar:
    assert "cash/p/terminal/desktop/MainKt.class" in jar.namelist()
jars = [app / "pcash-desktop.jar"] + sorted(p for p in app.glob("*.jar") if p.name != "pcash-desktop.jar")
lines = ["[Application]", "app.mainclass=cash.p.terminal.desktop.MainKt"]
lines += ["app.classpath=$APPDIR\\" + p.name for p in jars]
lines += ["", "[JavaOptions]", "-Djpackage.app-version=" + version,
          "-Dcompose.application.resources.dir=$APPDIR\\resources",
          "-Dcompose.application.configure.swing.globals=true", "-XX:+DisableAttachMechanism",
          "-Dskiko.library.path=$APPDIR", "-Djava.library.path=$APPDIR\\resources"]
lines = ["java-options=" + line if line.startswith("-") else line for line in lines]
(app / "P.CASH.cfg").write_bytes(("\r\n".join(lines) + "\r\n").encode())

def element(parent, tag, **attrs):
    return ET.SubElement(parent, tag, attrs)

def identifier(prefix, path):
    return prefix + hashlib.sha256(path.as_posix().encode()).hexdigest()[:28]

def jpackage_guid(key):
    return str(uuid.UUID(bytes=hashlib.md5(key.encode()).digest(), version=3)).upper()

xml = ET.Element("Wix", xmlns="http://schemas.microsoft.com/wix/2006/wi")
product = element(xml, "Product", Id="*", Manufacturer="Unknown", Language="1033",
                  Name="P.CASH", Version=version, UpgradeCode=jpackage_guid("UpgradeCode/Unknown/P.CASH"))
element(product, "Package", InstallerVersion="500", Compressed="yes", InstallScope="perMachine")
element(product, "MajorUpgrade", DowngradeErrorMessage="A newer version of P.CASH is already installed.")
element(product, "Media", Id="1", Cabinet="pcash.cab", EmbedCab="yes")
element(product, "Icon", Id="PcashIcon", SourceFile="src/desktopApp/icons/p-cash.ico")
element(product, "Property", Id="ARPPRODUCTICON", Value="PcashIcon")
target = element(product, "Directory", Id="TARGETDIR", Name="SourceDir")
programs = element(target, "Directory", Id="ProgramFiles64Folder")
folder = element(programs, "Directory", Id="INSTALLDIR", Name="P.CASH")
element(target, "Directory", Id="ProgramMenuFolder")
feature = element(product, "Feature", Id="Main", Title="P.CASH", Level="1")
dirs = {image: folder}
for path in sorted(image.rglob("*")):
    parent = dirs[path.parent]
    if path.is_dir():
        dirs[path] = element(parent, "Directory", Id=identifier("d", path), Name=path.name)
        continue
    component_id = identifier("c", path)
    component = element(parent, "Component", Id=component_id, Guid=str(uuid.uuid5(uuid.NAMESPACE_URL, "cash.p.terminal/" + str(path))).upper(), Win64="yes")
    file_node = element(component, "File", Id=identifier("f", path), Name=path.name, Source=str(path), KeyPath="yes")
    if path == exe:
        element(file_node, "Shortcut", Id="PcashMenu", Name="P.CASH", Directory="ProgramMenuFolder", Advertise="yes", Icon="PcashIcon", WorkingDirectory="INSTALLDIR")
    element(feature, "ComponentRef", Id=component_id)
ET.ElementTree(xml).write("pcash.wxs", encoding="utf-8", xml_declaration=True)
msi = os.environ["PACKAGE_FILENAME"]
subprocess.run(["wixl", "-a", "x64", "-o", msi, "pcash.wxs"], check=True)
summary = subprocess.check_output(["msiinfo", "suminfo", msi], text=True)
assert "x64;1033" in summary, summary
subprocess.run(["msiextract", "-C", "/build/verify", msi], stdout=subprocess.DEVNULL, check=True)
launcher, = Path("verify").rglob("P.CASH.exe")
for item in image.rglob("*"):
    if item.is_file():
        installed = launcher.parent / item.relative_to(image)
        with installed.open("rb") as extracted, item.open("rb") as original:
            assert hashlib.file_digest(extracted, "sha256").digest() == hashlib.file_digest(original, "sha256").digest(), item
print(summary)
print(f"Verified {sum(f.is_file() for f in image.rglob('*'))} files including {len(jars)} jars", flush=True)
shutil.copy2(msi, Path("/out") / msi)
