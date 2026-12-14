"""Tests for tools/patch_apk.py."""
import os
import sys
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import patch_apk as pa  # noqa: E402


class BuildCliCommandTest(unittest.TestCase):
    def test_bks_default_command_omits_alias_and_password(self):
        cmd = pa.build_cli_command(
            java='java',
            cli='morphe.jar',
            patches=['a.mpp', 'b.mpp'],
            keystore='morphe.keystore',
            out_apk='out.apk.tmp',
            input_path='in.apk',
            temp_dir='tmp',
        )
        self.assertEqual(cmd, [
            'java', '-jar', 'morphe.jar', 'patch',
            '--patches=a.mpp', '--patches=b.mpp',
            '--keystore=morphe.keystore',
            '--temporary-files-path=tmp',
            '--out=out.apk.tmp',
            'in.apk',
        ])

    def test_jks_command_includes_alias_password_and_enable_exclusive(self):
        cmd = pa.build_cli_command(
            java='java',
            cli='morphe.jar',
            patches=['p.mpp'],
            keystore='ks.jks',
            out_apk='out.apk.tmp',
            input_path='vm.xapk',
            temp_dir='tmp',
            alias='vietmap-patch',
            password='secret',
            enable=['Vietmap navinfo'],
            exclusive=True,
        )
        self.assertIn('--enable=Vietmap navinfo', cmd)
        self.assertIn('--exclusive', cmd)
        self.assertIn('--keystore-entry-alias=vietmap-patch', cmd)
        self.assertIn('--keystore-password=secret', cmd)
        self.assertIn('--keystore-entry-password=secret', cmd)

    def test_force_and_striplibs_passed_to_morphe_cli(self):
        cmd = pa.build_cli_command(
            java='java',
            cli='morphe.jar',
            patches=['p.mpp'],
            keystore='morphe.keystore',
            out_apk='out.apk.tmp',
            input_path='maps.apk',
            temp_dir='tmp',
            force=True,
            striplibs='arm64-v8a',
        )
        self.assertIn('--force', cmd)
        self.assertIn('--striplibs=arm64-v8a', cmd)

    def test_disable_follows_every_patch_bundle(self):
        cmd = pa.build_cli_command(
            java='java',
            cli='morphe.jar',
            patches=['a.mpp', 'b.mpp'],
            keystore='morphe.keystore',
            out_apk='out.apk.tmp',
            input_path='maps.apk',
            temp_dir='tmp',
            disable=['Some patch'],
        )
        self.assertEqual(cmd[4:8], ['--patches=a.mpp', '--disable=Some patch',
                                    '--patches=b.mpp', '--disable=Some patch'])

    def test_main_requires_password_when_alias_given(self):
        saved = os.environ.pop('APKPATCHES_KS_PASS', None)
        try:
            code = pa.main([
                'in.apk', '--patches', 'p.mpp', '--keystore', 'ks.jks',
                '--alias', 'vietmap-patch', '--out', 'out.apk',
            ])
            self.assertEqual(code, 2)
        finally:
            if saved is not None:
                os.environ['APKPATCHES_KS_PASS'] = saved

    def test_main_rejects_invalid_expect_cert_hex(self):
        code = pa.main([
            'in.apk', '--patches', 'p.mpp', '--keystore', 'ks.keystore',
            '--expect-cert', 'zzzz', '--out', 'out.apk',
        ])
        self.assertEqual(code, 2)


class SignCommandTest(unittest.TestCase):
    def test_default_bks_keystore_uses_bouncycastle_from_the_cli_jar(self):
        cmd, env = pa.build_sign_command('java', 'apksigner.jar', 'morphe.jar', 'gmaps.keystore',
                                         'in.apk', 'out.apk')
        self.assertEqual(cmd[:3], ['java', '-cp', os.pathsep.join(['apksigner.jar', 'morphe.jar'])])
        self.assertEqual(cmd[cmd.index('--ks-type') + 1], 'BKS')
        self.assertEqual(cmd[cmd.index('--ks-key-alias') + 1], 'Morphe')
        self.assertEqual(cmd[-3:], ['--out', 'out.apk', 'in.apk'])
        self.assertEqual(sorted(env.values()), ['', 'Morphe'])

    def test_alias_keystore_keeps_the_password_out_of_argv(self):
        cmd, env = pa.build_sign_command('java', 'apksigner.jar', 'morphe.jar', 'ks.jks',
                                         'in.apk', 'out.apk', alias='chatgpt', password='secret')
        self.assertNotIn('--ks-type', cmd)
        self.assertEqual(cmd[cmd.index('--ks-key-alias') + 1], 'chatgpt')
        self.assertFalse([a for a in cmd if 'secret' in a])
        self.assertEqual(set(env.values()), {'secret'})


class TargetDensitiesOrderTest(unittest.TestCase):
    """Patches may read the input's certificate, so the CLI must get the untouched, signed APK."""

    def test_cli_gets_the_original_input_and_optimize_runs_after_it(self):
        with tempfile.TemporaryDirectory() as d:
            paths = {n: os.path.join(d, n) for n in ('in.apk', 'p.mpp', 'ks', 'cli.jar')}
            for path in paths.values():
                with open(path, 'wb'):
                    pass
            out = os.path.join(d, 'out.apk')
            calls = []

            def fake_run(cmd, what, env=None):
                calls.append((what, cmd))
                target = next((a[len('--out='):] for a in cmd if a.startswith('--out=')), None)
                if target is None:
                    target = cmd[cmd.index('-o' if '-o' in cmd else '--out') + 1]
                with open(target, 'wb') as f:
                    f.write(what.encode())
                return 'Applying 1 patch\nApplied: X\n'

            with mock.patch.multiple(
                    pa.pb, _run=fake_run, _build_tools=lambda: d, _java=lambda: 'java',
                    _exe=lambda folder, name: name, _manifest_of=lambda apk: b'',
                    _cert_and_badging=lambda *a: ('69c9', ('pkg', '1'))):
                code = pa.main([paths['in.apk'], '--patches', paths['p.mpp'], '--keystore', paths['ks'],
                                '--cli', paths['cli.jar'], '--target-densities', 'hdpi', '--out', out])
            self.assertEqual(code, 0)
            self.assertEqual([c[0] for c in calls], ['Morphe CLI', 'aapt2 optimize', 'apksigner sign'])
            self.assertEqual(calls[0][1][-1], paths['in.apk'])
            with open(out, 'rb') as f:
                self.assertEqual(f.read(), b'apksigner sign')
            self.assertFalse(os.path.exists(out + '.tmp'))


if __name__ == '__main__':
    unittest.main()
