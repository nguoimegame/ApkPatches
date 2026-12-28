import hashlib
import http.server
import io
import json
import os
import struct
import sys
import tempfile
import threading
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import app_updates  # noqa: E402


def _axml(elements):
    """Minimal binary XML: elements = [(tag, [(attr, 'str'|int)])], UTF-16 string pool, no namespaces."""
    strings = []

    def sid(s):
        if s not in strings:
            strings.append(s)
        return strings.index(s)

    body = b''
    for tag, attrs in elements:
        name = sid(tag)
        recs = b''
        for attr, val in attrs:
            an = sid(attr)
            if isinstance(val, int):
                recs += struct.pack('<iiiHBBi', -1, an, -1, 8, 0, 0x10, val)
            else:
                vi = sid(val)
                recs += struct.pack('<iiiHBBi', -1, an, vi, 8, 0, 0x03, vi)
        ext = struct.pack('<iiHHHHHH', -1, name, 20, 20, len(attrs), 0, 0, 0)
        chunk = ext + recs
        body += struct.pack('<HHIii', 0x0102, 16, 16 + len(chunk), 1, -1) + chunk

    data = b''
    offsets = []
    for s in strings:
        offsets.append(len(data))
        enc = s.encode('utf-16le')
        data += struct.pack('<H', len(s)) + enc + b'\x00\x00'
    while len(data) % 4:
        data += b'\x00'
    header_size = 28
    strings_start = header_size + 4 * len(offsets)
    pool = struct.pack('<HHIIIIII', 0x0001, header_size, strings_start + len(data), len(strings), 0, 0,
                       strings_start, 0) + struct.pack('<%dI' % len(offsets), *offsets) + data
    payload = pool + body
    return struct.pack('<HHI', 0x0003, 8, 8 + len(payload)) + payload


def _apk(package, version_name, min_sdk):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, 'w') as zf:
        zf.writestr('AndroidManifest.xml', _axml([
            ('manifest', [('versionCode', 1), ('versionName', version_name), ('package', package)]),
            ('uses-sdk', [('minSdkVersion', min_sdk), ('targetSdkVersion', 35)]),
        ]))
        zf.writestr('classes.dex', b'dex\n035\x00')
    return buf.getvalue()


ARM64 = 'vanced.to_morphe_com.google.android.youtube_arm64v8a_v21.30.216_cli2.4.0_p2.5.0.2_ce7ad4604d.apk'
ARMV7 = 'vanced.to_morphe_com.google.android.youtube_armeabiv7a_v21.30.216_cli2.4.0_p2.5.0.2_ce7ad4604d.apk'


def _vanced_page(base, primary_links, ld_url=None):
    links = ''.join(
        f'<div class=x><a class="btn btn-lg" href={base}/vancedto/vanced.to/releases/download/{tag}/{name} '
        f'data-dl=primary data-dl-ver={ver} data-dl-arch={arch}> App {ver} <svg></svg></a></div>'
        for tag, name, ver, arch in primary_links)
    ld = ''
    if ld_url:
        ld = ('<script type=application/ld+json>' + json.dumps({
            '@type': 'SoftwareApplication', 'softwareVersion': '21.30.216', 'fileSize': '108.95MB',
            'downloadUrl': ld_url}) + '</script>')
    return (f'<html><head>{ld}</head><body><h2 id=download-apk>Download</h2>{links}'
            f'<a href={base}/vancedto/vanced.to/releases/download/2026-8/vanced.to_vanced_gms_microg_v0.3.13.apk '
            f'data-dl=microg data-dl-ver=0.3.13>MicroG</a></body></html>')


class StableYouTubeTest(unittest.TestCase):
    BASE = 'https://github.com/vancedto/vanced.to/releases/download/'

    def _asset(self, name, created, tag='2026-50'):
        return {'name': name, 'created_at': created, 'size': 100, 'digest': 'sha256:' + 'ab' * 32,
                'browser_download_url': f'{self.BASE}{tag}/{name}'}

    @staticmethod
    def _name(patches, arch='arm64v8a', cli='2.6.3', app='youtube'):
        return f'vanced.to_morphe_com.google.android.{app}_{arch}_v21.35.448_cli{cli}_p{patches}_c26846266c.apk'

    def _pick(self, *assets):
        return app_updates.pick_stable_youtube([{'tag_name': '2026-50', 'assets': list(assets)}])

    def test_skips_newer_dev_builds(self):
        stable = self._asset(self._name('2.5.0'), '2026-12-05T01:18:21Z')
        picked = self._pick(self._asset(self._name('2.6.0.13'), '2026-12-14T01:19:17Z'), stable,
                            self._asset(self._name('2.4.0'), '2026-11-27T01:16:50Z'))
        self.assertEqual(picked, ('21.35.448', stable))

    def test_orders_patch_versions_as_numbers_then_by_date(self):
        old = self._asset(self._name('1.10.0', cli='2.6.2'), '2026-12-05T00:00:00Z')
        new = self._asset(self._name('1.10.0'), '2026-12-06T00:00:00Z')
        self.assertEqual(self._pick(old, new, self._asset(self._name('1.9.0'), '2026-12-07T00:00:00Z'))[1], new)

    def test_skips_builds_that_need_microg_8(self):
        usable = self._asset(self._name('2.5.0'), '2026-12-05T01:18:21Z')
        picked = self._pick(self._asset(self._name('2.8.0'), '2026-12-26T01:17:07Z'),
                            self._asset(self._name('2.9.0'), '2026-12-29T01:17:07Z'), usable)
        self.assertEqual(picked, ('21.35.448', usable))

    def test_ignores_other_apps_and_architectures(self):
        with self.assertRaises(app_updates.SourceError):
            self._pick(self._asset(self._name('2.5.0', arch='armeabiv7a'), '2026-12-05T00:00:00Z'),
                       self._asset(self._name('2.5.0', app='apps.youtube.music'), '2026-12-05T00:00:00Z'),
                       self._asset(self._name('2.6.0.13'), '2026-12-05T00:00:00Z'))

    def test_resolve_returns_the_stable_asset(self):
        from unittest import mock
        stable = self._asset(self._name('2.5.0'), '2026-12-05T01:18:21Z')
        with mock.patch.object(app_updates, 'fetch_json', return_value=[{'tag_name': '2026-50', 'assets': [stable]}]):
            got = app_updates.resolve_vanced_stable_youtube()
        self.assertEqual(got, {'version': '21.35.448', 'downloadUrl': stable['browser_download_url'], 'sizeBytes': 100,
                               'sha256': 'ab' * 32, 'source': 'https://github.com/vancedto/vanced.to/releases/tag/2026-50'})


class ParseTest(unittest.TestCase):
    def test_morphe_youtube_is_left_to_the_auto_patch_youtube_workflow(self):
        # The store ships our patched YouTube Morphe; syncing would overwrite it with vanced.to's build.
        self.assertNotIn('morphe-youtube', app_updates.SOURCES)

    def test_microg_is_not_synced(self):
        # MicroG RE is pinned manually in apps.json rather than auto-updated daily.
        self.assertNotIn('microg', app_updates.SOURCES)

    def test_parse_vanced_page_prefers_arm64_primary(self):
        html = _vanced_page('https://github.com', [
            ('2026-48', ARMV7, '21.30.216', 'armeabi-v7a'),
            ('2026-48', ARM64, '21.30.216', 'arm64-v8a'),
        ])
        build = app_updates.parse_vanced_page(html)
        self.assertEqual(build['version'], '21.30.216')
        self.assertTrue(build['url'].endswith('/2026-48/' + ARM64))
        self.assertEqual(app_updates.split_release_url(build['url']), ('2026-48', ARM64))

    def test_parse_vanced_page_falls_back_to_json_ld(self):
        url = 'https://github.com/vancedto/vanced.to/releases/download/2026-48/' + ARM64
        build = app_updates.parse_vanced_page(_vanced_page('https://github.com', [], ld_url=url))
        self.assertEqual(build, {'version': '21.30.216', 'url': url, 'arch': 'arm64-v8a'})

    def test_parse_vanced_page_rejects_page_with_only_armv7(self):
        html = _vanced_page('https://github.com', [('2026-48', ARMV7, '21.30.216', 'armeabi-v7a')])
        with self.assertRaises(app_updates.SourceError):
            app_updates.parse_vanced_page(html)

    def test_split_release_url_rejects_other_hosts_and_repos(self):
        for bad in ('https://evil.example/vancedto/vanced.to/releases/download/t/a.apk',
                    'https://github.com/someone/else/releases/download/t/a.apk',
                    'https://github.com/vancedto/vanced.to/releases/download/t/a.zip',
                    'https://github.com/vancedto/vanced.to/releases/download/t/a.apk?x=1'):
            with self.assertRaises(app_updates.SourceError, msg=bad):
                app_updates.split_release_url(bad)

    def test_read_manifest_info(self):
        with zipfile.ZipFile(io.BytesIO(_apk('app.morphe.android.youtube', '21.30.216', 26))) as z:
            info = app_updates.read_manifest_info(z.read('AndroidManifest.xml'))
        self.assertEqual(info, {'package': 'app.morphe.android.youtube', 'versionName': '21.30.216',
                                'minSdk': 26})


class LocalHttpTest(unittest.TestCase):
    def setUp(self):
        self.files = {}
        self.pages = {}
        self.api = {}
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path in outer.pages:
                    body, ctype = outer.pages[self.path].encode('utf-8'), 'text/html'
                elif self.path in outer.api:
                    body, ctype = json.dumps(outer.api[self.path]).encode('utf-8'), 'application/json'
                elif self.path in outer.files:
                    body, ctype = outer.files[self.path], 'application/vnd.android.package-archive'
                else:
                    self.send_response(404)
                    self.end_headers()
                    return
                self.send_response(200)
                self.send_header('Content-Type', ctype)
                self.send_header('Content-Length', str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, fmt, *args):
                pass

        self.server = http.server.HTTPServer(('127.0.0.1', 0), Handler)
        self.base = f'http://127.0.0.1:{self.server.server_address[1]}'
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.tmp = tempfile.TemporaryDirectory()
        self.apps_path = os.path.join(self.tmp.name, 'apps.json')

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def _publish_vanced(self, slug, tag, name, apk, digest=True):
        self.pages['/' + slug] = _vanced_page(self.base, [(tag, name, '21.30.216', 'arm64-v8a')])
        path = f'/vancedto/vanced.to/releases/download/{tag}/{name}'
        self.files[path] = apk
        asset = {'name': name, 'size': len(apk)}
        if digest:
            asset['digest'] = 'sha256:' + hashlib.sha256(apk).hexdigest()
        self.api.setdefault(f'/api/repos/vancedto/vanced.to/releases/tags/{tag}', {'assets': []})['assets'].append(asset)
        return self.base + path

    def _publish_litube(self, tag, apk):
        path = f'/HydeYYHH/Litube/releases/download/{tag}/app-release.apk'
        self.files[path] = apk
        self.api['/api/repos/HydeYYHH/Litube/releases/latest'] = {'tag_name': tag, 'assets': [
            {'name': 'app-release.apk', 'size': len(apk),
             'digest': 'sha256:' + hashlib.sha256(apk).hexdigest(),
             'browser_download_url': self.base + path}]}
        return self.base + path

    def _publish_microg(self, tag, apk, names=None):
        names = names if names is not None else [
            f'microg-{tag}-icon-arm64-v8a.apk',
            f'microg-{tag}-icon-armeabi-v7a.apk',
            f'microg-{tag}-noicon-arm64-v8a.apk',
            f'microg-{tag}.apk',
        ]
        assets = []
        target_url = ''
        for name in names:
            path = f'/MorpheApp/MicroG-RE/releases/download/{tag}/{name}'
            self.files[path] = apk
            url = self.base + path
            if name == f'microg-{tag}-icon-arm64-v8a.apk':
                target_url = url
            assets.append({
                'name': name, 'size': len(apk),
                'digest': 'sha256:' + hashlib.sha256(apk).hexdigest(),
                'browser_download_url': url,
            })
        self.api['/api/repos/MorpheApp/MicroG-RE/releases/latest'] = {'tag_name': tag, 'assets': assets}
        return target_url

    def _write_apps(self, apps):
        with open(self.apps_path, 'w', encoding='utf-8') as f:
            json.dump(apps, f, ensure_ascii=False, indent=2)

    def _read_apps(self):
        with open(self.apps_path, encoding='utf-8') as f:
            return json.load(f)

    def _main(self, *extra):
        out = os.path.join(self.tmp.name, 'result.json')
        msg = os.path.join(self.tmp.name, 'msg.txt')
        rc = app_updates.main(['--apps-json', self.apps_path, '--verify-download',
                               '--vanced-base', self.base, '--github-web', self.base,
                               '--github-api', self.base + '/api',
                               '--json-out', out, '--commit-message-out', msg, *extra])
        with open(out, encoding='utf-8') as f:
            results = {r['id']: r for r in json.load(f)['results']}
        with open(msg, encoding='utf-8') as f:
            return rc, results, f.read()

    def test_updates_changed_entries_and_keeps_other_fields(self):
        apk = _apk('app.morphe.android.youtube', '21.30.216', 26)
        url = self._publish_vanced('morphe-youtube-music', '2026-48', ARM64, apk)
        lite = _apk('com.hhst.litube', '4.0.1', 24)
        lite_url = self._publish_litube('v4.0.1', lite)
        microg = {'id': 'microg', 'version': '0.3.13', 'downloadUrl': 'https://example.com/m.apk'}
        self._write_apps([
            microg,
            {'id': 'morphe-youtube-music', 'name': 'Morphe YouTube', 'packageName': 'app.morphe.android.youtube',
             'descriptions': {'vi': 'Tiếng Việt'}, 'version': '21.23.492', 'iconUrl': '/icons/y.webp',
             'downloadUrl': 'https://file.japp.cloud/old.apk', 'fileSize': '105.6 MB'},
            {'id': 'litube', 'packageName': 'com.hhst.litube', 'version': '4.0.0',
             'downloadUrl': 'https://example.com/v4.0.0/app-release.apk', 'fileSize': '8.29 MB'},
        ])
        rc, results, msg = self._main('--app', 'morphe-youtube-music', '--app', 'litube')
        self.assertEqual(rc, 0, results)
        apps = self._read_apps()
        self.assertEqual(apps[0], microg)
        y = apps[1]
        self.assertEqual((y['version'], y['downloadUrl'], y['sha256']),
                         ('21.30.216', url, hashlib.sha256(apk).hexdigest()))
        self.assertEqual(y['fileSize'], app_updates.format_size(len(apk)))
        self.assertEqual((y['descriptions'], y['iconUrl']), ({'vi': 'Tiếng Việt'}, '/icons/y.webp'))
        self.assertEqual((apps[2]['version'], apps[2]['downloadUrl']), ('4.0.1', lite_url))
        self.assertEqual(msg, 'chore(apps): update morphe-youtube-music 21.30.216, litube 4.0.1')

        # Second run: nothing to do, file untouched.
        before = open(self.apps_path, 'rb').read()
        rc, results, msg = self._main('--app', 'morphe-youtube-music', '--app', 'litube')
        self.assertEqual(rc, 0)
        self.assertEqual({r['status'] for r in results.values()}, {'unchanged'})
        self.assertEqual(msg, '')
        self.assertEqual(open(self.apps_path, 'rb').read(), before)

    def test_package_mismatch_fails_that_app_only(self):
        self._publish_vanced('youtube-revanced', '2026-47', ARM64, _apk('app.rvx.android.youtube', '21.30.216', 26))
        self._publish_litube('v4.0.1', _apk('com.hhst.litube', '4.0.1', 24))
        self._write_apps([
            {'id': 'revanced-youtube', 'packageName': 'app.revanced.android.youtube', 'version': '21.16.256',
             'downloadUrl': 'https://file.japp.cloud/rv.apk'},
            {'id': 'litube', 'packageName': 'com.hhst.litube', 'version': '4.0.0', 'downloadUrl': 'x'},
        ])
        rc, results, _ = self._main('--app', 'revanced-youtube', '--app', 'litube')
        self.assertEqual(rc, 3)
        self.assertEqual(results['revanced-youtube']['status'], 'error')
        self.assertIn('app.rvx.android.youtube', results['revanced-youtube']['message'])
        self.assertEqual(results['litube']['status'], 'updated')
        apps = self._read_apps()
        self.assertEqual(apps[0]['version'], '21.16.256')
        self.assertEqual(apps[1]['version'], '4.0.1')

    def test_min_sdk_above_head_unit_and_bad_digest_are_rejected(self):
        self._publish_vanced('morphe-youtube-music', '2026-48', ARM64, _apk('app.morphe.android.youtube', '21.30.216', 31))
        self._publish_litube('v4.0.1', _apk('com.hhst.litube', '4.0.1', 24))
        self.api['/api/repos/HydeYYHH/Litube/releases/latest']['assets'][0]['digest'] = 'sha256:' + '0' * 64
        self._write_apps([
            {'id': 'morphe-youtube-music', 'packageName': 'app.morphe.android.youtube', 'version': '1', 'downloadUrl': 'x'},
            {'id': 'litube', 'packageName': 'com.hhst.litube', 'version': '4.0.0', 'downloadUrl': 'x'},
        ])
        rc, results, _ = self._main('--app', 'morphe-youtube-music', '--app', 'litube')
        self.assertEqual(rc, 3)
        self.assertIn('minSdkVersion 31', results['morphe-youtube-music']['message'])
        self.assertIn('SHA-256 mismatch', results['litube']['message'])
        self.assertEqual([a['version'] for a in self._read_apps()], ['1', '4.0.0'])

    def test_missing_entry_is_reported_not_added(self):
        self._write_apps([{'id': 'litube', 'packageName': 'com.hhst.litube', 'version': '4.0.0', 'downloadUrl': 'x'}])
        self._publish_litube('v4.0.0', _apk('com.hhst.litube', '4.0.0', 24))
        rc, results, _ = self._main('--app', 'revanced-youtube-music')
        self.assertEqual(rc, 0)
        self.assertEqual(results['revanced-youtube-music']['status'], 'missing')
        self.assertEqual(len(self._read_apps()), 1)

    def test_resolve_github_selects_asset_by_regex(self):
        apk = _apk('app.revanced.android.gms', '7.4.0', 21)
        url = self._publish_microg('7.4.0', apk)
        latest = app_updates.resolve_github(
            'MorpheApp/MicroG-RE',
            asset_re=r'^microg-.+-icon-arm64-v8a\.apk$',
            github_web=self.base,
            github_api=self.base + '/api',
        )
        self.assertEqual((latest['version'], latest['downloadUrl'], latest['sha256']),
                         ('7.4.0', url, hashlib.sha256(apk).hexdigest()))

    def test_resolve_github_regex_fails_when_missing_or_ambiguous(self):
        apk = _apk('app.revanced.android.gms', '7.4.0', 21)
        self._publish_microg('7.4.0', apk, names=['microg-7.4.0-noicon-arm64-v8a.apk', 'microg-7.4.0.apk'])
        with self.assertRaisesRegex(app_updates.SourceError, 'no asset matching'):
            app_updates.resolve_github(
                'MorpheApp/MicroG-RE',
                asset_re=r'^microg-.+-icon-arm64-v8a\.apk$',
                github_web=self.base,
                github_api=self.base + '/api',
            )

        self._publish_microg('7.4.0', apk, names=[
            'microg-7.4.0-icon-arm64-v8a.apk', 'microg-7.4.0-hw-icon-arm64-v8a.apk'])
        with self.assertRaisesRegex(app_updates.SourceError, 'multiple assets matching'):
            app_updates.resolve_github(
                'MorpheApp/MicroG-RE',
                asset_re=r'^microg-.+-icon-arm64-v8a\.apk$',
                github_web=self.base,
                github_api=self.base + '/api',
            )


if __name__ == '__main__':
    unittest.main()
