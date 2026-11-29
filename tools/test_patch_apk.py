"""Tests for tools/patch_apk.py."""
import os
import sys
import unittest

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


if __name__ == '__main__':
    unittest.main()
