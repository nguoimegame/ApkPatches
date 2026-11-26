"""Tests for the pure parts of patch_bundle.py.

Run from the repo root:  python -I -m unittest discover -s tools -p "test_*.py"

The binary manifests in testdata/ were made from the .xml next to them:
  aapt2 link --manifest tools/testdata/<name>.xml -I <sdk>/platforms/android-36/android.jar -o out.apk
  then AndroidManifest.xml from out.apk saved as tools/testdata/<name>.bin
"""
import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import patch_bundle as pb  # noqa: E402


def fixture(name):
    with open(os.path.join(HERE, 'testdata', name), 'rb') as f:
        return f.read()


class FindBase(unittest.TestCase):
    def test_find_base(self):
        self.assertEqual(
            pb.find_base(['config.en.apk', 'com.openai.chatgpt.apk'], 'com.openai.chatgpt'),
            'com.openai.chatgpt.apk')
        self.assertEqual(pb.find_base(['base.apk', 'split_x.apk'], 'p'), 'base.apk')
        with self.assertRaises(ValueError):
            pb.find_base(['a.apk'], 'p')


class MinSdk(unittest.TestCase):
    def test_min_sdk_roundtrip(self):
        data = fixture('split_manifest.bin')
        self.assertEqual(pb.read_min_sdk(data), 32)
        changed = pb.set_min_sdk(data, 30)
        self.assertEqual(pb.read_min_sdk(changed), 30)
        self.assertEqual(len(changed), len(data))

    def test_min_sdk_missing(self):
        data = fixture('no_sdk_manifest.bin')
        self.assertIsNone(pb.read_min_sdk(data))
        self.assertEqual(pb.set_min_sdk(data, 30), data)


class XapkManifest(unittest.TestCase):
    def test_xapk_manifest(self):
        text = json.dumps({'package_name': 'p', 'min_sdk_version': '32', 'split_apks': [{'file': 'a.apk'}]})
        out = json.loads(pb.update_xapk_manifest(text, 30))
        self.assertEqual(out['min_sdk_version'], '30')
        self.assertEqual(out['split_apks'], [{'file': 'a.apk'}])
        self.assertEqual(out['package_name'], 'p')


class ResourceIds(unittest.TestCase):
    # Maps are id -> 'type/name'. Splits find base resources by id, so only ids count.
    def test_resource_ids(self):
        before = {'0x7f0a0001': 'id/a', '0x7f120002': 'string/b'}
        self.assertEqual(pb.check_resource_ids(before, dict(before)), [])
        self.assertEqual(pb.check_resource_ids(before, {'0x7f0a0001': 'id/a'}), ['0x7f120002 string/b'])
        self.assertEqual(pb.check_resource_ids(before, {'0x7f0a0001': 'id/a', '0x7f120002': 'dimen/b'}),
                         ['0x7f120002 string/b'])

    def test_renamed_resource_is_fine(self):
        # The decoder renames names aapt2 cannot take back ('string/1', case clashes) to
        # type_0x<id>; the id stays, so the splits still match.
        before = {'0x7f130000': 'string/1', '0x7f0a00ea': 'id/checkBox'}
        after = {'0x7f130000': 'string/string_0x7f130000', '0x7f0a00ea': 'id/id_0x7f0a00ea'}
        self.assertEqual(pb.check_resource_ids(before, after), [])

    def test_parse_dump(self):
        dump = ('Package name=com.x id=7f\n'
                '  type id id=0a entryCount=2\n'
                '    resource 0x7f0a0001 id/a PUBLIC\n'
                '      () (file) res/a.xml type=XML\n'
                '    resource 0x7f120002 string/b\n')
        self.assertEqual(pb.parse_resource_dump(dump), {'0x7f0a0001': 'id/a', '0x7f120002': 'string/b'})


class CliLog(unittest.TestCase):
    # The CLI exits 0 when it drops patches that do not fit the app version; the script must not.
    GOOD = ('INFO: Filtering patches for com.openai.chatgpt v1.2026.307...\n'
            'INFO: Applying 2 patches...\n'
            'INFO: Applied: ChatGPT min SDK 30\n'
            'INFO: Applied: ChatGPT no vibrator\n')

    def test_all_applied(self):
        self.assertEqual(pb.check_cli_log(self.GOOD), [])

    def test_skipped_patch(self):
        log = ('INFO: Skipping "ChatGPT no vibrator": incompatible with com.openai.chatgpt 1.2026.400\n'
               'INFO: Applying 1 patches...\n'
               'INFO: Applied: ChatGPT min SDK 30\n')
        problems = pb.check_cli_log(log)
        self.assertTrue(any('ChatGPT no vibrator' in p for p in problems), problems)

    def test_nothing_applied(self):
        self.assertNotEqual(pb.check_cli_log('INFO: Applying 0 patches...\n'), [])
        self.assertNotEqual(pb.check_cli_log(''), [])

    def test_fewer_applied_than_announced(self):
        log = 'INFO: Applying 2 patches...\nINFO: Applied: ChatGPT min SDK 30\n'
        self.assertNotEqual(pb.check_cli_log(log), [])


if __name__ == '__main__':
    unittest.main()
