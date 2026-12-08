import fs from 'node:fs';
import { NtExecutable, NtExecutableResource } from 'pe-library';
import { Data, Resource } from 'resedit';

const launcher = '/build/image/P.CASH.exe';
const exe = NtExecutable.from(fs.readFileSync(launcher), { ignoreCert: true });
const res = NtExecutableResource.from(exe);
const ico = Data.IconFile.from(fs.readFileSync('/build/src/desktopApp/icons/p-cash.ico'));
Resource.IconGroupEntry.replaceIconsForResource(res.entries, 1, 1033, ico.icons.map(i => i.data));
const [major, minor, patch] = process.env.PACKAGE_VERSION.split('.').map(Number);
const vi = Resource.VersionInfo.fromEntries(res.entries)[0];
vi.setFileVersion(major, minor, patch, 0, 1033);
vi.setProductVersion(major, minor, patch, 0, 1033);
vi.setStringValues({ lang: 1033, codepage: 1200 }, {
  ProductName: 'P.CASH', FileDescription: 'P.CASH', OriginalFilename: 'P.CASH.exe', InternalName: 'P.CASH'
});
vi.outputToResourceEntries(res.entries);
res.outputResource(exe);
fs.writeFileSync(launcher, Buffer.from(exe.generate()));
