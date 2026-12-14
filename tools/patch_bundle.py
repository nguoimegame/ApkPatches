"""Patch the base APK of an xapk with the Morphe CLI and keep its split APKs.

The Morphe CLI always merges a bundle (xapk/apks/apkm) into one APK. A car that has the app
installed as base + splits then gets a different kind of install. This script hands the CLI only
the base APK, re-signs the splits with the same key (lowering their minSdkVersion to the patched
base's when it differs) and packs a standard xapk again. See docs/chatgpt.md, "Giữ split".

  set APKPATCHES_KS_PASS=<keystore password>
  python -I tools/patch_bundle.py in.xapk --patches patches/build/libs/patches-1.0.0.mpp \
      --keystore ks.jks --alias chatgpt --out out.xapk

The password is read from APKPATCHES_KS_PASS and only handed to the child processes (the Morphe
CLI takes it as an argument, apksigner reads it from the environment). It is never printed.
Patches can only change the base APK; resources that live in a split cannot be patched.
"""
import argparse
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

PASS_ENV = 'APKPATCHES_KS_PASS'
DEFAULT_CLI = 'D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar'
SIGNATURE_FILE = re.compile(r'^META-INF/(([^/]+\.(SF|RSA|DSA|EC))|SIG-[^/]+|MANIFEST\.MF)$', re.IGNORECASE)
MIN_SDK_ATTR_RES_ID = 0x0101020C  # android.R.attr.minSdkVersion

# ---------------------------------------------------------------- pure helpers (tested)


def find_base(names, package):
    """The base APK among the APK file names of a bundle."""
    for candidate in (package + '.apk', 'base.apk'):
        if candidate in names:
            return candidate
    raise ValueError('no base APK (%s.apk or base.apk) in %s' % (package, names))


def _strings(data):
    """Strings of the string pool of a binary XML file."""
    pool = struct.unpack_from('<HHI', data, 0)[1]
    _, header_size, _, count, _, flags, strings_start, _ = struct.unpack_from('<HHIIIIII', data, pool)
    utf8 = flags & 0x100
    offsets = struct.unpack_from('<%dI' % count, data, pool + header_size)
    base = pool + strings_start
    out = []
    for off in offsets:
        o = base + off
        if utf8:
            o += 2 if data[o] & 0x80 else 1          # length in UTF-16 units
            n = data[o]
            if n & 0x80:
                n = ((n & 0x7f) << 8) | data[o + 1]
                o += 2
            else:
                o += 1
            out.append(data[o:o + n].decode('utf-8', 'replace'))
        else:
            n = struct.unpack_from('<H', data, o)[0]
            o += 2
            if n & 0x8000:
                n = ((n & 0x7fff) << 16) | struct.unpack_from('<H', data, o)[0]
                o += 2
            out.append(data[o:o + 2 * n].decode('utf-16le', 'replace'))
    return out


def _min_sdk_offset(data):
    """Offset of the integer value of uses-sdk@minSdkVersion, or None."""
    if len(data) < 16:
        return None
    xml_header_size = struct.unpack_from('<HHI', data, 0)[1]
    strings = _strings(data)
    res_ids = ()
    o = xml_header_size + struct.unpack_from('<I', data, xml_header_size + 4)[0]
    while o + 8 <= len(data):
        kind, hdr_size, size = struct.unpack_from('<HHI', data, o)
        if size < 8 or o + size > len(data):
            break
        if kind == 0x0180 and size >= hdr_size:         # RES_XML_RESOURCE_MAP_TYPE
            res_count = (size - hdr_size) // 4
            res_ids = struct.unpack_from('<%dI' % res_count, data, o + hdr_size)
        elif kind == 0x0102:                            # RES_XML_START_ELEMENT_TYPE
            name = struct.unpack_from('<i', data, o + hdr_size + 4)[0]
            if 0 <= name < len(strings) and strings[name] == 'uses-sdk':
                attr_start, attr_size, attr_count = struct.unpack_from('<HHH', data, o + hdr_size + 8)
                for k in range(attr_count):
                    a = o + hdr_size + attr_start + attr_size * k
                    if a + 20 > o + size:
                        break
                    attr_name = struct.unpack_from('<i', data, a + 4)[0]
                    data_type = data[a + 15]
                    by_res = 0 <= attr_name < len(res_ids) and res_ids[attr_name] == MIN_SDK_ATTR_RES_ID
                    by_name = 0 <= attr_name < len(strings) and strings[attr_name] == 'minSdkVersion'
                    if (by_res or by_name) and data_type in (0x10, 0x11):  # int dec / hex
                        return a + 16
                return None
        o += size
    return None


def read_min_sdk(manifest):
    off = _min_sdk_offset(manifest)
    return None if off is None else struct.unpack_from('<I', manifest, off)[0]


def set_min_sdk(manifest, value):
    off = _min_sdk_offset(manifest)
    if off is None:
        return manifest
    out = bytearray(manifest)
    struct.pack_into('<I', out, off, value)
    return bytes(out)


def update_xapk_manifest(text, min_sdk):
    data = json.loads(text)
    data['min_sdk_version'] = str(min_sdk)
    return json.dumps(data, ensure_ascii=False)


def parse_resource_dump(text):
    """{'0x7f......': 'type/name'} from `aapt2 dump resources`."""
    found = {}
    for m in re.finditer(r'^\s+resource (0x[0-9a-f]{8}) (\S+)', text, re.MULTILINE):
        found[m.group(1)] = m.group(2)
    return found


def _type(name):
    return name.split('/', 1)[0]


def check_resource_ids(before, after):
    """Ids of the original base that are gone or hold another type after patching.

    Splits find the base's resources by id, so a renamed resource is fine: the decoder renames
    names aapt2 cannot take back (`string/1`, names that differ only in case) to type_0x<id>.
    """
    return sorted('%s %s' % (rid, name) for rid, name in before.items()
                  if rid not in after or _type(after[rid]) != _type(name))

def check_cli_log(log):
    """Problems in a Morphe CLI log. The CLI exits 0 when it drops a patch that does not fit the
    app version ("Skipping ... incompatible") or when an individual patch throws PatchException."""
    problems = []
    for line in log.splitlines():
        stripped = line.strip()
        if 'Skipping disabled:' in stripped:
            continue                                    # off by default or by --disable: intended
        if 'Skipping' in stripped:
            problems.append('skipped: ' + stripped)
        elif re.search(r'\b(SEVERE|ERROR)\b|failed:', stripped):
            problems.append('error: ' + stripped)
    applied = re.findall(r'Applied: (.+)', log)
    if not applied:
        problems.append('no patch was applied')
    announced = re.search(r'Applying (\d+) patch', log)
    if announced and int(announced.group(1)) != len(applied):
        problems.append('announced %s patches, applied %d' % (announced.group(1), len(applied)))
    return problems


def build_tools_sort_key(name):
    """Semantic sort key so 36.0.0 ranks above 9.0.0 and above 36.0.0-rc1."""
    m = re.match(r'^(\d+)\.(\d+)\.(\d+)(?:-(.+))?$', name)
    if not m:
        return (0, 0, 0, 0, name)
    major, minor, patch, pre = int(m.group(1)), int(m.group(2)), int(m.group(3)), m.group(4)
    return (major, minor, patch, 1 if pre is None else 0, pre or '')


def cert_matches(actual_sha256, expected_prefix):
    """True when actual_sha256 starts with expected_prefix (case-insensitive, ':'/spaces ignored)."""
    norm = re.sub(r'[:\s]+', '', expected_prefix or '').lower()
    if not norm or not re.fullmatch(r'[0-9a-f]+', norm):
        raise ValueError('expected certificate digest must be non-empty hex: %r' % (expected_prefix,))
    if not actual_sha256:
        return False
    return actual_sha256.lower().startswith(norm)

# ---------------------------------------------------------------- running the tools


def _build_tools():
    sdk = os.environ.get('ANDROID_HOME') or os.path.join(os.environ.get('LOCALAPPDATA', ''), 'Android', 'Sdk')
    root = os.path.join(sdk, 'build-tools')
    versions = sorted(
        (d for d in os.listdir(root) if os.path.isdir(os.path.join(root, d))),
        key=build_tools_sort_key,
    ) if os.path.isdir(root) else []
    if not versions:
        sys.exit('Android build-tools not found under %s (set ANDROID_HOME)' % root)
    return os.path.join(root, versions[-1])


def _exe(folder, name):
    for candidate in (name + '.exe', name):
        path = os.path.join(folder, candidate)
        if os.path.isfile(path):
            return path
    sys.exit('%s not found in %s' % (name, folder))


def _java():
    home = os.environ.get('JAVA_HOME')
    if home:
        return _exe(os.path.join(home, 'bin'), 'java')
    return shutil.which('java') or sys.exit('java not found (set JAVA_HOME)')


def _run(cmd, what, env=None):
    """Run a tool and return its output; env is added to this process's environment."""
    result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                            encoding='utf-8', errors='replace',
                            env={**os.environ, **env} if env else None)
    if result.returncode != 0:
        sys.stdout.write(result.stdout[-4000:])
        sys.exit('%s failed (exit %d)' % (what, result.returncode))
    return result.stdout


def _manifest_of(apk):
    with zipfile.ZipFile(apk) as z:
        return z.read('AndroidManifest.xml')


def _rewrite_split(src, dst, min_sdk):
    """Copy a split without its old signature, with minSdkVersion set to min_sdk if it differs."""
    changed = False
    with zipfile.ZipFile(src) as zi, zipfile.ZipFile(dst, 'w') as zo:
        for info in zi.infolist():
            if SIGNATURE_FILE.match(info.filename):
                continue
            data = zi.read(info.filename)
            if info.filename == 'AndroidManifest.xml' and min_sdk is not None:
                current = read_min_sdk(data)
                if current is not None and current != min_sdk:
                    data = set_min_sdk(data, min_sdk)
                    changed = True
            zo.writestr(info, data, compress_type=info.compress_type)
    return changed


def _cert_and_badging(apk, tools, java):
    signer = os.path.join(tools, 'lib', 'apksigner.jar')
    certs = _run([java, '-jar', signer, 'verify', '--print-certs', apk], 'apksigner verify ' + apk)
    digest = re.search(r'certificate SHA-256 digest: ([0-9a-f]+)', certs)
    badging = _run([_exe(tools, 'aapt2'), 'dump', 'badging', apk], 'aapt2 badging ' + apk)
    pkg = re.search(r"package: name='([^']+)' versionCode='(\d+)'", badging)
    return (digest.group(1) if digest else None), (pkg.groups() if pkg else None)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('xapk')
    ap.add_argument('--patches', action='append', required=True, help='.mpp file (repeatable)')
    ap.add_argument('--enable', action='append', default=[], help='patch name to enable explicitly (repeatable)')
    ap.add_argument('--exclusive', action='store_true', help='disable patches not named via --enable')
    ap.add_argument('-f', '--force', action='store_true',
                    help='bypass target version string check while still requiring every patch to apply')
    ap.add_argument('--keystore', required=True)
    ap.add_argument('--alias', required=True)
    ap.add_argument('--out', required=True)
    ap.add_argument('--expect-cert', help='expected certificate SHA-256 hex prefix (guards in-place updates)')
    ap.add_argument('--cli', default=DEFAULT_CLI, help='morphe-desktop jar')
    ap.add_argument('--work', help='work folder (default: a new temp folder, removed at the end)')
    args = ap.parse_args(argv)

    password = os.environ.get(PASS_ENV)
    if not password:
        print('Set %s to the keystore password.' % PASS_ENV, file=sys.stderr)
        return 2

    for label, required_file in [('bundle', args.xapk), ('keystore', args.keystore), ('Morphe CLI', args.cli)] + [
        ('patches', p) for p in args.patches
    ]:
        if not os.path.isfile(required_file):
            print('Missing %s file: %s' % (label, required_file), file=sys.stderr)
            return 2

    tools, java = _build_tools(), _java()
    aapt2 = _exe(tools, 'aapt2')
    work = args.work or tempfile.mkdtemp(prefix='patch_bundle_')
    os.makedirs(work, exist_ok=True)
    try:
        with zipfile.ZipFile(args.xapk) as bundle:
            entries = bundle.infolist()
            names = [e.filename for e in entries]
            meta_text = bundle.read('manifest.json').decode('utf-8') if 'manifest.json' in names else None
            package = json.loads(meta_text)['package_name'] if meta_text else None
            apks = [n for n in names if n.endswith('.apk') and '/' not in n]
            base = find_base(apks, package or '')
            for n in apks:
                bundle.extract(n, os.path.join(work, 'in'))

        src = lambda n: os.path.join(work, 'in', n)  # noqa: E731
        patched = {}

        # 1-2. Patch the base on its own.
        before = parse_resource_dump(_run([aapt2, 'dump', 'resources', src(base)], 'aapt2 dump (before)'))
        patched_base = os.path.join(work, 'base-patched.apk')
        cmd = [java, '-jar', args.cli, 'patch']
        if args.force:
            cmd.append('--force')
        cmd += ['--patches=' + p for p in args.patches]
        cmd += ['--enable=' + name for name in args.enable]
        if args.exclusive:
            cmd.append('--exclusive')
        cmd += ['--keystore=' + args.keystore, '--keystore-entry-alias=' + args.alias,
                '--keystore-password=' + password, '--keystore-entry-password=' + password,
                '--temporary-files-path=' + os.path.join(work, 'cli-tmp'),
                '--out=' + patched_base, src(base)]
        log = _run(cmd, 'Morphe CLI')
        for line in log.splitlines():
            if any(word in line for word in ('Applied', 'Rewrote', 'Skipping', 'WARN', 'SEVERE')):
                print(line)
        problems = check_cli_log(log)
        if problems:
            print('The Morphe CLI did not apply every patch: %s' % problems, file=sys.stderr)
            return 5
        after = parse_resource_dump(_run([aapt2, 'dump', 'resources', patched_base], 'aapt2 dump (after)'))
        moved = check_resource_ids(before, after)
        if moved:
            print('Resource ids changed in the patched base; the splits would point at the wrong '
                  'resources. First ones: %s' % moved[:20], file=sys.stderr)
            return 3
        patched[base] = patched_base

        # 3. Splits: same minSdk as the patched base, same key.
        min_sdk = read_min_sdk(_manifest_of(patched_base))
        signer = os.path.join(tools, 'lib', 'apksigner.jar')
        env_pass = 'env:' + PASS_ENV
        for n in apks:
            if n == base:
                continue
            raw = os.path.join(work, 'split-raw-' + n)
            aligned = os.path.join(work, 'split-' + n)
            if _rewrite_split(src(n), raw, min_sdk):
                print('%s: minSdkVersion -> %d' % (n, min_sdk))
            _run([_exe(tools, 'zipalign'), '-f', '-p', '4', raw, aligned], 'zipalign ' + n)
            _run([java, '-jar', signer, 'sign', '--ks', args.keystore, '--ks-key-alias', args.alias,
                  '--ks-pass', env_pass, '--key-pass', env_pass, aligned], 'apksigner sign ' + n)
            patched[n] = aligned

        # 4. Pack the xapk again, same entry order, other files kept.
        out_dir = os.path.dirname(os.path.abspath(args.out))
        if out_dir:
            os.makedirs(out_dir, exist_ok=True)
        out_tmp = args.out + '.tmp'
        with zipfile.ZipFile(args.xapk) as bundle, zipfile.ZipFile(out_tmp, 'w') as out:
            for e in entries:
                if e.filename in patched:
                    with open(patched[e.filename], 'rb') as f:
                        out.writestr(e, f.read(), compress_type=e.compress_type)
                elif e.filename == 'manifest.json' and min_sdk is not None:
                    out.writestr(e, update_xapk_manifest(meta_text, min_sdk), compress_type=e.compress_type)
                else:
                    out.writestr(e, bundle.read(e.filename), compress_type=e.compress_type)

        # 5. Every APK: same certificate, package and versionCode.
        seen = {}
        for n, path in patched.items():
            seen[n] = _cert_and_badging(path, tools, java)
        if len({v for v in seen.values()}) != 1 or None in {v[0] for v in seen.values()}:
            os.remove(out_tmp)
            for n, v in sorted(seen.items()):
                print('  %s: %s' % (n, v), file=sys.stderr)
            print('APKs in the bundle differ in certificate, package or versionCode.', file=sys.stderr)
            return 4
        digest, (pkg, code) = next(iter(seen.values()))
        if args.expect_cert and not cert_matches(digest, args.expect_cert):
            os.remove(out_tmp)
            print('Certificate mismatch: got %s, expected prefix %s' % (digest, args.expect_cert), file=sys.stderr)
            return 6
        os.replace(out_tmp, args.out)
        print('wrote %s: %s %s, %d APKs, minSdk %s, certificate SHA-256 %s'
              % (args.out, pkg, code, len(patched), min_sdk, digest))
        return 0
    finally:
        if not args.work:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == '__main__':
    sys.exit(main())
