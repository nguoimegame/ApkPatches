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
    def test_resource_ids(self):
        before = {'id/a': '0x7f0a0001', 'string/b': '0x7f120002'}
        self.assertEqual(pb.check_resource_ids(before, dict(before)), [])
        self.assertEqual(pb.check_resource_ids(before, {'id/a': '0x7f0a0001', 'string/b': '0x7f120003'}), ['string/b'])
        self.assertEqual(pb.check_resource_ids(before, {'string/b': '0x7f120002'}), ['id/a'])

    def test_parse_dump(self):
        dump = ('Package name=com.x id=7f\n'
                '  type id id=0a entryCount=2\n'
                '    resource 0x7f0a0001 id/a PUBLIC\n'
                '      () (file) res/a.xml type=XML\n'
                '    resource 0x7f120002 string/b\n')
        self.assertEqual(pb.parse_resource_dump(dump), {'id/a': '0x7f0a0001', 'string/b': '0x7f120002'})


if __name__ == '__main__':
    unittest.main()
