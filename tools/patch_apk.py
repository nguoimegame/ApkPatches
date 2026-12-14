"""Safe wrapper around the Morphe CLI for single-APK outputs (Waze, Google Maps, Vietmap).

Unlike raw `java -jar morphe-desktop-*.jar patch`, this script:
  - reads keystore passwords from APKPATCHES_KS_PASS (never hardcoded or echoed),
  - fails loudly (exit 5) if the CLI skips an incompatible patch or logs SEVERE/failed,
  - verifies the output APK's certificate SHA-256 (optional `--expect-cert` guard, exit 6),
  - writes atomically so a failed run never leaves a broken or wrong-key APK at `--out`.

Examples:
  python -I tools/patch_apk.py Waze_Mod.apk --patches patches/build/libs/patches-1.0.0.mpp \
      --keystore D:/Jaecoo/morphe-data/morphe.keystore --expect-cert ad0c2d82 --out waze.apk

  python -I tools/patch_apk.py GoogleMaps.apk --patches D:/Jaecoo/patches-1.5.0.mpp \
      --patches patches/build/libs/patches-1.0.0.mpp --target-densities hdpi \
      --disable "Navigation speech and TTS startup" \
      --keystore D:/Jaecoo/gmaps-morphe.keystore --expect-cert 69c93cdd --out maps.apk
"""
import argparse
import os
import shutil
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import patch_bundle as pb  # noqa: E402

DEFAULT_ENTRY = 'Morphe'  # the Morphe CLI's public default entry alias and entry password


def build_cli_command(java, cli, patches, keystore, out_apk, input_path, temp_dir,
                      alias=None, password=None, enable=(), exclusive=False, force=False,
                      striplibs=None, disable=()):
    """Assemble the Morphe CLI invocation without exposing secrets outside argv."""
    cmd = [java, '-jar', cli, 'patch']
    if force:
        cmd.append('--force')
    for p in patches:
        # The CLI applies --disable only to the --patches right before it.
        cmd.append('--patches=' + p)
        cmd += ['--disable=' + name for name in disable]
    cmd += ['--enable=' + name for name in enable]
    if exclusive:
        cmd.append('--exclusive')
    if striplibs:
        cmd.append('--striplibs=' + striplibs)
    cmd += ['--keystore=' + keystore]
    if alias:
        cmd.append('--keystore-entry-alias=' + alias)
    if password:
        cmd += ['--keystore-password=' + password, '--keystore-entry-password=' + password]
    cmd += ['--temporary-files-path=' + temp_dir, '--out=' + out_apk, input_path]
    return cmd


def build_sign_command(java, signer_jar, cli, keystore, in_apk, out_apk, alias=None, password=None):
    """(argv, extra environment) to sign with the key the Morphe CLI signs with.

    Without an alias the keystore is the CLI's default: BKS, no store password, entry `Morphe` with
    its built-in password. Java has no BKS support, so BouncyCastle comes from the CLI jar.
    """
    cmd = [java, '-cp', os.pathsep.join([signer_jar, cli]), 'com.android.apksigner.ApkSignerTool',
           'sign', '--ks', keystore]
    if not alias:
        cmd += ['--ks-type', 'BKS',
                '--ks-provider-class', 'org.bouncycastle.jce.provider.BouncyCastleProvider']
    cmd += ['--ks-key-alias', alias or DEFAULT_ENTRY,
            '--ks-pass', 'env:PATCH_APK_STORE_PASS', '--key-pass', 'env:PATCH_APK_ENTRY_PASS',
            '--v4-signing-enabled', 'false', '--out', out_apk, in_apk]
    return cmd, {'PATCH_APK_STORE_PASS': password or '',
                 'PATCH_APK_ENTRY_PASS': password or DEFAULT_ENTRY}


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('input', help='input .apk (or .xapk when merging into one APK)')
    ap.add_argument('--patches', action='append', required=True, help='.mpp file (repeatable)')
    ap.add_argument('--enable', action='append', default=[], help='patch name to enable explicitly (repeatable)')
    ap.add_argument('--disable', action='append', default=[], help='patch name to leave out (repeatable)')
    ap.add_argument('--exclusive', action='store_true', help='disable patches not named via --enable')
    ap.add_argument('-f', '--force', action='store_true',
                    help='bypass target version string check while still requiring every patch to apply')
    ap.add_argument('--striplibs', help='comma-separated ABIs to keep (e.g. arm64-v8a)')
    ap.add_argument('--target-densities', help='comma-separated screen densities to keep via aapt2 optimize (e.g. hdpi)')
    ap.add_argument('--keystore', required=True)
    ap.add_argument('--alias', help='keystore entry alias (required for JKS/PKCS12; omit for Morphe BKS default)')
    ap.add_argument('--expect-cert', help='expected certificate SHA-256 hex prefix (guards in-place updates)')
    ap.add_argument('--out', required=True)
    ap.add_argument('--cli', default=pb.DEFAULT_CLI, help='morphe-desktop jar')
    ap.add_argument('--work', help='work folder (default: a new temp folder, removed at the end)')
    args = ap.parse_args(argv)

    password = os.environ.get(pb.PASS_ENV)
    if args.alias and not password:
        print('Set %s to the keystore password when using --alias.' % pb.PASS_ENV, file=sys.stderr)
        return 2

    if args.expect_cert:
        try:
            pb.cert_matches('00', args.expect_cert)
        except ValueError as e:
            print(str(e), file=sys.stderr)
            return 2

    for label, required_file in [('input', args.input), ('keystore', args.keystore), ('Morphe CLI', args.cli)] + [
        ('patches', p) for p in args.patches
    ]:
        if not os.path.isfile(required_file):
            print('Missing %s file: %s' % (label, required_file), file=sys.stderr)
            return 2

    tools, java = pb._build_tools(), pb._java()
    work = args.work or tempfile.mkdtemp(prefix='patch_apk_')
    os.makedirs(work, exist_ok=True)
    out_dir = os.path.dirname(os.path.abspath(args.out))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    out_tmp = args.out + '.tmp'
    try:
        # The CLI gets the untouched input: patches may read its certificate (gmaps-patches 1.4.1+
        # does), and `aapt2 optimize` drops the signature. So densities are stripped afterwards.
        cli_out = os.path.join(work, 'patched.apk') if args.target_densities else out_tmp
        cmd = build_cli_command(
            java=java,
            cli=args.cli,
            patches=args.patches,
            keystore=args.keystore,
            out_apk=cli_out,
            input_path=args.input,
            temp_dir=os.path.join(work, 'cli-tmp'),
            alias=args.alias,
            password=password,
            enable=args.enable,
            disable=args.disable,
            exclusive=args.exclusive,
            force=args.force,
            striplibs=args.striplibs,
        )
        log = pb._run(cmd, 'Morphe CLI')
        for line in log.splitlines():
            if any(word in line for word in ('Applied', 'Rewrote', 'Skipping', 'WARN', 'SEVERE')):
                print(line)
        problems = pb.check_cli_log(log)
        if problems:
            if os.path.exists(out_tmp):
                os.remove(out_tmp)
            print('The Morphe CLI did not apply every patch: %s' % problems, file=sys.stderr)
            return 5

        if args.target_densities:
            stripped = os.path.join(work, 'stripped.apk')
            pb._run([pb._exe(tools, 'aapt2'), 'optimize', '--target-densities', args.target_densities,
                     '-o', stripped, cli_out], 'aapt2 optimize')
            sign_cmd, sign_env = build_sign_command(
                java, os.path.join(tools, 'lib', 'apksigner.jar'), args.cli, args.keystore,
                stripped, out_tmp, alias=args.alias, password=password)
            pb._run(sign_cmd, 'apksigner sign', env=sign_env)

        digest, pkg_info = pb._cert_and_badging(out_tmp, tools, java)
        if not digest or not pkg_info:
            if os.path.exists(out_tmp):
                os.remove(out_tmp)
            print('Could not verify certificate or badging of patched APK.', file=sys.stderr)
            return 4

        if args.expect_cert and not pb.cert_matches(digest, args.expect_cert):
            os.remove(out_tmp)
            print('Certificate mismatch: got %s, expected prefix %s' % (digest, args.expect_cert), file=sys.stderr)
            return 6

        min_sdk = pb.read_min_sdk(pb._manifest_of(out_tmp))
        os.replace(out_tmp, args.out)
        pkg, code = pkg_info
        print('wrote %s: %s %s, minSdk %s, certificate SHA-256 %s'
              % (args.out, pkg, code, min_sdk, digest))
        return 0
    finally:
        if os.path.exists(out_tmp):
            os.remove(out_tmp)
        if not args.work:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == '__main__':
    sys.exit(main())
