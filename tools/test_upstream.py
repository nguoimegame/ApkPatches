"""Tests for tools/upstream.py (upstream version check, verified APK download, Waze DEX check)."""
import hashlib
import http.server
import io
import json
import os
import re
import struct
import sys
import tempfile
import threading
import unittest
import unittest.mock as mock
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import upstream  # noqa: E402


def _uleb(value):
    out = bytearray()
    while True:
        b = value & 0x7F
        value >>= 7
        if value:
            b |= 0x80
        out.append(b)
        if not value:
            return bytes(out)


def _build_waze_test_apk(path, auto_return_zero=True, include_set_tags=True, include_sheet_guard=True):
    """Build a real minimal APK zip whose classes.dex holds the three Waze patch targets."""
    sheet_marker = 'com.waze.main_screen.StartStateSheet (StartStateSheet.kt:42)'
    strings = sorted([
        'Landroid/app/Application;',
        'Landroid/content/Context;',
        'Landroidx/car/app/utils/CommonUtils;',
        'Lapp/jaecoo/extension/cluster/ClusterChrome;',
        'Lcom/waze/main_screen/StartStateSheetKt;',
        'Lcom/waze/mobile/WazeMobileApplication;',
        'Ljava/lang/Object;',
        '[Ljava/lang/String;',
        ' StartStateSheet',
        'I',
        'V',
        'Z',
        'ZL',
        'install',
        'isAutomotiveOS',
        'isOnSecondaryDisplay',
        'onCreate',
        'setIds',
        'setTags',
        'StartStateSheet',
        sheet_marker,
    ], key=lambda s: s.encode('utf-16-be'))
    s_idx = {s: i for i, s in enumerate(strings)}

    types = [
        'Ljava/lang/Object;',
        'V',
        'Z',
        'Landroid/content/Context;',
        'Landroid/app/Application;',
        '[Ljava/lang/String;',
        'Landroidx/car/app/utils/CommonUtils;',
        'Lcom/waze/mobile/WazeMobileApplication;',
        'Lcom/waze/main_screen/StartStateSheetKt;',
        'Lapp/jaecoo/extension/cluster/ClusterChrome;',
    ]
    t_idx = {t: i for i, t in enumerate(types)}

    # Protos:
    # 0: ()V
    # 1: ()Z
    # 2: (Landroid/content/Context;)Z
    # 3: (Landroid/app/Application;)V
    # 4: ([Ljava/lang/String;)V
    buf = bytearray(0x70)

    def align4():
        while len(buf) % 4:
            buf.append(0)

    # Parameter type_lists
    p_ctx = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Landroid/content/Context;']))
    align4()
    p_app = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Landroid/app/Application;']))
    align4()
    p_arr = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['[Ljava/lang/String;']))
    align4()

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))

    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))

    proto_off = len(buf)
    protos = [
        (s_idx['V'], t_idx['V'], 0),
        (s_idx['Z'], t_idx['Z'], 0),
        (s_idx['ZL'], t_idx['Z'], p_ctx),
        (s_idx['V'], t_idx['V'], p_app),
        (s_idx['V'], t_idx['V'], p_arr),
    ]
    for shorty, ret, params_off in protos:
        buf.extend(struct.pack('<III', shorty, ret, params_off))

    # Methods MUST be sorted by (class_idx, name_idx, proto_idx) or indexed directly.
    methods = [
        # 0: CommonUtils->isAutomotiveOS(Context)Z
        (t_idx['Landroidx/car/app/utils/CommonUtils;'], 2, s_idx['isAutomotiveOS']),
        # 1: WazeMobileApplication->onCreate()V
        (t_idx['Lcom/waze/mobile/WazeMobileApplication;'], 0, s_idx['onCreate']),
        # 2: StartStateSheetKt->StartStateSheet()V
        (t_idx['Lcom/waze/main_screen/StartStateSheetKt;'], 0, s_idx['StartStateSheet']),
        # 3: ClusterChrome->install(Application)V
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 3, s_idx['install']),
        # 4: ClusterChrome->isOnSecondaryDisplay()Z
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 1, s_idx['isOnSecondaryDisplay']),
        # 5: ClusterChrome->setIds([String)V
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 4, s_idx['setIds']),
        # 6: ClusterChrome->setTags([String)V
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 4, s_idx['setTags']),
    ]
    meth_off = len(buf)
    for cls_i, proto_i, name_i in methods:
        buf.extend(struct.pack('<HHI', cls_i, proto_i, name_i))

    cls_off = len(buf)
    buf.extend(b'\x00' * (32 * 3))

    for i, s in enumerate(strings):
        struct.pack_into('<I', buf, str_off + 4 * i, len(buf))
        raw = s.encode('utf-8')
        buf.extend(_uleb(len(s)) + raw + b'\x00')

    # Code 0: CommonUtils.isAutomotiveOS -> const/4 v0, (0 or 1); return v0
    align4()
    code_auto = len(buf)
    lit = 0 if auto_return_zero else 1
    insns_auto = struct.pack('<HH', 0x0012 | ((lit & 0xF) << 12), 0x000F)
    buf.extend(struct.pack('<HHHHII', 2, 1, 0, 0, 0, len(insns_auto) // 2) + insns_auto)

    # Code 1: WazeMobileApplication.onCreate -> invoke-static install, setIds, [setTags], return-void
    align4()
    code_oncreate = len(buf)
    calls = [
        struct.pack('<HHH', 0x1071, 3, 0x0000),  # invoke-static {v0}, ClusterChrome->install
        struct.pack('<HHH', 0x1071, 5, 0x0000),  # invoke-static {v0}, ClusterChrome->setIds
    ]
    if include_set_tags:
        calls.append(struct.pack('<HHH', 0x1071, 6, 0x0000))  # invoke-static {v0}, ClusterChrome->setTags
    calls.append(struct.pack('<H', 0x000E))  # return-void
    insns_oncreate = b''.join(calls)
    buf.extend(struct.pack('<HHHHII', 2, 1, 1, 0, 0, len(insns_oncreate) // 2) + insns_oncreate)

    # Code 2: StartStateSheet -> [invoke-static isOnSecondaryDisplay], const-string marker, return-void
    align4()
    code_sheet = len(buf)
    sheet_ops = []
    if include_sheet_guard:
        sheet_ops.append(struct.pack('<HHH', 0x0071, 4, 0x0000))  # invoke-static {}, isOnSecondaryDisplay
        sheet_ops.append(struct.pack('<H', 0x000A))               # move-result v0
    sheet_ops.append(struct.pack('<HH', 0x001A, s_idx[sheet_marker]))  # const-string v0, marker
    sheet_ops.append(struct.pack('<H', 0x000E))                        # return-void
    insns_sheet = b''.join(sheet_ops)
    buf.extend(struct.pack('<HHHHII', 2, 0, 0, 0, 0, len(insns_sheet) // 2) + insns_sheet)

    # 3 class_data_items, 1 method each
    class_specs = [
        (t_idx['Landroidx/car/app/utils/CommonUtils;'], 0, code_auto),
        (t_idx['Lcom/waze/mobile/WazeMobileApplication;'], 1, code_oncreate),
        (t_idx['Lcom/waze/main_screen/StartStateSheetKt;'], 2, code_sheet),
    ]
    for ci, (cls_type, meth_idx, code_off) in enumerate(class_specs):
        cd_off = len(buf)
        buf.extend(_uleb(0) + _uleb(0) + _uleb(1) + _uleb(0))
        buf.extend(_uleb(meth_idx) + _uleb(0x0009) + _uleb(code_off))
        struct.pack_into(
            '<8I', buf, cls_off + 32 * ci,
            cls_type, 0x0001, t_idx['Ljava/lang/Object;'], 0, 0, 0, cd_off, 0,
        )

    struct.pack_into(
        '<8sI20s20I', buf, 0,
        b'dex\n035\x00', 0, b'\x00' * 20,
        len(buf), 0x70, 0x12345678, 0, 0, 0,
        len(strings), str_off,
        len(types), type_off,
        len(protos), proto_off,
        0, 0,
        len(methods), meth_off,
        len(class_specs), cls_off,
        0, 0,
    )

    with zipfile.ZipFile(path, 'w') as zf:
        zf.writestr('classes.dex', bytes(buf))


def _sample_rsc_html(versions_payload):
    """Wrap a versions list into multi-chunk Next.js RSC script tags like wazemod.io.vn."""
    rsc_stream = '5c:["$","div",null,{"children":["$","$L7e",null,' + json.dumps(
        {'versions': versions_payload}, ensure_ascii=False
    ) + ']}]\n'
    mid = len(rsc_stream) // 2
    chunk1 = json.dumps(rsc_stream[:mid], ensure_ascii=False)
    chunk2 = json.dumps(rsc_stream[mid:], ensure_ascii=False)
    return (
        '<!DOCTYPE html><html><body>'
        f'<script>self.__next_f.push([1,{chunk1}])</script>'
        f'<script>self.__next_f.push([1,{chunk2}])</script>'
        '</body></html>'
    )


SAMPLE_VERSIONS = [
    {
        'id': 'ver_17_2',
        'versionName': 'V17.2',
        'slug': 'v17-2',
        'title': 'Update Feature V17 Build 2',
        'releaseDate': '2026-11-25T17:00:00.000Z',
        'builds': [
            {
                'id': 'cmwxe05tw01o701nibe9ublh9',
                'minAndroid': 10,
                'buildName': 'Waze V17.2 · Android 10+ · AA · Dual',
                'apkSizeBytes': 167847712,
                'downloadUrl': 'https://media.chisadin.id.vn/Waze/V17.2/Release/WazeMod_CLONE.apk',
                'sha256': 'cad5b81a0b514200c8642c930d48e225909c2d62f0d0b85ea77255c016d25c88',
                'status': 'stable',
                'channel': 'stable',
                'installType': 'dual',
                'newest': False,
                'androidAuto': True,
            },
            {
                'id': 'cmfuture14only00000000000',
                'minAndroid': 14,
                'buildName': 'Waze V17.2 · Android 14+ · AA',
                'apkSizeBytes': 167000000,
                'downloadUrl': 'https://media.chisadin.id.vn/Waze/V17.2/Release/Waze_14.apk',
                'sha256': '1111111111111111111111111111111111111111111111111111111111111111',
                'status': 'stable',
                'channel': 'stable',
                'installType': 'overwrite',
                'newest': True,
                'androidAuto': True,
            },
            {
                'id': 'cmbeta9999999999999999999',
                'minAndroid': 10,
                'buildName': 'Waze V17.3 Beta · Android 10+ · AA',
                'apkSizeBytes': 168000000,
                'downloadUrl': 'https://media.chisadin.id.vn/Waze/V17.3/Beta/Waze_Beta.apk',
                'sha256': '2222222222222222222222222222222222222222222222222222222222222222',
                'status': 'beta',
                'channel': 'beta',
                'installType': 'overwrite',
                'newest': True,
                'androidAuto': True,
            },
            {
                'id': 'cmwxe05ts01o601nin1n1mc5g',
                'minAndroid': 10,
                'buildName': 'Waze V17.2 · Android 10+ · AA',
                'apkSizeBytes': 167847712,
                'downloadUrl': 'https://media.chisadin.id.vn/Waze/V17.2/Release/Waze_Mod_10_release_20261126_165944.apk',
                'sha256': 'd798c243b632fa7b1b3460f0c31380999cbfdd83e0e00d871b3460f0c3138099'[:64],
                'status': 'stable',
                'channel': 'stable',
                'installType': 'overwrite',
                'newest': True,
                'androidAuto': True,
            },
        ],
    },
    {
        'id': 'ver_17_0',
        'versionName': 'V17',
        'slug': 'v17',
        'releaseDate': '2026-11-22T17:00:00.000Z',
        'builds': [
            {
                'id': 'cmwqrghqe00l901l0d62nl01j',
                'minAndroid': 8,
                'buildName': 'Waze V17 · Android 8+ · AA',
                'apkSizeBytes': 111000000,
                'downloadUrl': 'https://media.chisadin.id.vn/Waze/V17/Release/Waze_8.apk',
                'sha256': '3333333333333333333333333333333333333333333333333333333333333333',
                'status': 'stable',
                'channel': 'stable',
                'installType': 'overwrite',
                'newest': False,
                'androidAuto': True,
            },
        ],
    },
]


class WazeUpstreamParseAndSelectTest(unittest.TestCase):
    def test_parse_wazemod_versions_extracts_split_rsc_chunks(self):
        html = _sample_rsc_html(SAMPLE_VERSIONS)
        versions = upstream.parse_wazemod_versions(html)
        self.assertEqual([v['versionName'] for v in versions], ['V17.2', 'V17'])
        self.assertEqual(len(versions[0]['builds']), 4)

    def test_parse_wazemod_versions_falls_back_to_featured_block(self):
        rsc = '5:[["$","$L32",null,{"featured":{"id":"cmabc123456789012345","versionName":"V18.0","buildName":"Waze V18.0 · Android 10+ · AA"}}]]'
        html = f'<html><script>self.__next_f.push([1,{json.dumps(rsc)}])</script></html>'
        versions = upstream.parse_wazemod_versions(html)
        self.assertEqual(len(versions), 1)
        self.assertEqual(versions[0]['versionName'], 'V18.0')
        self.assertEqual(versions[0]['builds'][0]['id'], 'cmabc123456789012345')

    def test_select_waze_build_filters_out_dual_beta_and_android_above_11(self):
        chosen = upstream.select_waze_build(SAMPLE_VERSIONS, max_min_android=11, revision=3)
        self.assertEqual(chosen['build_id'], 'cmwxe05ts01o601nin1n1mc5g')
        self.assertEqual(chosen['version_name'], 'V17.2')
        self.assertEqual(chosen['release_tag'], 'waze-v17-2-cmwxe05ts0-r3')
        self.assertEqual(chosen['out_filename'], 'Waze_Mod_V17.2-r3-jaecoo-patched.apk')
        self.assertEqual(
            chosen['download_url'],
            'https://wazemod.io.vn/api/download/cmwxe05ts01o601nin1n1mc5g',
        )
        self.assertEqual(
            chosen['fallback_url'],
            'https://media.chisadin.id.vn/Waze/V17.2/Release/Waze_Mod_10_release_20261126_165944.apk',
        )


class LocalHttpUpstreamTest(unittest.TestCase):
    def setUp(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, 'w') as zf:
            zf.writestr('AndroidManifest.xml', b'manifest')
        self.apk_bytes = buf.getvalue()
        self.apk_sha256 = hashlib.sha256(self.apk_bytes).hexdigest()
        page_html = _sample_rsc_html(SAMPLE_VERSIONS).encode('utf-8')
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path == '/':
                    self.send_response(200)
                    self.send_header('Content-Type', 'text/html; charset=utf-8')
                    self.end_headers()
                    self.wfile.write(page_html)
                elif self.path == '/broken-primary.apk':
                    self.send_response(502)
                    self.end_headers()
                elif self.path == '/good-mirror.apk':
                    self.send_response(200)
                    self.send_header('Content-Type', 'application/vnd.android.package-archive')
                    self.send_header('Content-Length', str(len(outer.apk_bytes)))
                    self.end_headers()
                    self.wfile.write(outer.apk_bytes)
                elif self.path == '/html-challenge.apk':
                    body = b'<html><body>Just a moment...</body></html>'
                    self.send_response(200)
                    self.send_header('Content-Type', 'text/html')
                    self.end_headers()
                    self.wfile.write(body)
                else:
                    self.send_response(404)
                    self.end_headers()

            def log_message(self, fmt, *args):
                pass

        self.server = http.server.HTTPServer(('127.0.0.1', 0), Handler)
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def test_check_cli_writes_has_update_and_respects_known_id(self):
        url = f'http://127.0.0.1:{self.port}/'
        with tempfile.TemporaryDirectory() as tmp:
            gh_out = os.path.join(tmp, 'gh_out.txt')
            json_out = os.path.join(tmp, 'meta.json')
            rc = upstream.main([
                'check', '--app', 'waze', '--page-url', url,
                '--known-id', 'old_build_id',
                '--github-output', gh_out, '--json-out', json_out,
            ])
            self.assertEqual(rc, 0)
            with open(json_out, encoding='utf-8') as f:
                meta = json.load(f)
            self.assertTrue(meta['has_update'])
            self.assertEqual(meta['build_id'], 'cmwxe05ts01o601nin1n1mc5g')
            with open(gh_out, encoding='utf-8') as f:
                gh_text = f.read()
            self.assertIn('has_update=true\n', gh_text)
            rev = upstream.read_revision(upstream.WAZE_REVISION_FILE)
            self.assertIn(f'release_tag=waze-v17-2-cmwxe05ts0-r{rev}\n', gh_text)

            # Same build_id already released -> has_update=false
            rc2 = upstream.main([
                'check', '--app', 'waze', '--page-url', url,
                '--known-id', 'cmwxe05ts01o601nin1n1mc5g',
                '--json-out', json_out,
            ])
            self.assertEqual(rc2, 0)
            with open(json_out, encoding='utf-8') as f:
                meta2 = json.load(f)
            self.assertFalse(meta2['has_update'])

    def test_download_cli_falls_back_to_mirror_and_verifies_sha256(self):
        with tempfile.TemporaryDirectory() as tmp:
            out_apk = os.path.join(tmp, 'waze.apk')
            rc = upstream.main([
                'download',
                '--url', f'http://127.0.0.1:{self.port}/broken-primary.apk',
                '--fallback-url', f'http://127.0.0.1:{self.port}/good-mirror.apk',
                '--sha256', self.apk_sha256,
                '--size', str(len(self.apk_bytes)),
                '--out', out_apk,
            ])
            self.assertEqual(rc, 0)
            with open(out_apk, 'rb') as f:
                self.assertEqual(f.read(), self.apk_bytes)

    def test_download_cli_rejects_wrong_sha256_and_non_zip_payload(self):
        with tempfile.TemporaryDirectory() as tmp:
            out_apk = os.path.join(tmp, 'bad.apk')
            rc_bad_hash = upstream.main([
                'download',
                '--url', f'http://127.0.0.1:{self.port}/good-mirror.apk',
                '--sha256', '0' * 64,
                '--out', out_apk,
            ])
            self.assertNotEqual(rc_bad_hash, 0)
            self.assertFalse(os.path.exists(out_apk))
            self.assertFalse(os.path.exists(out_apk + '.part'))

            rc_html = upstream.main([
                'download',
                '--url', f'http://127.0.0.1:{self.port}/html-challenge.apk',
                '--out', out_apk,
            ])
            self.assertNotEqual(rc_html, 0)
            self.assertFalse(os.path.exists(out_apk))


class VerifyWazeDexTest(unittest.TestCase):
    def test_verify_waze_dex_passes_when_all_three_patches_present(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = os.path.join(tmp, 'waze-ok.apk')
            _build_waze_test_apk(apk)
            problems = upstream.verify_waze_dex(apk)
            self.assertEqual(problems, [])

    def test_verify_waze_dex_catches_each_missing_patch_hook(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk_auto = os.path.join(tmp, 'bad-auto.apk')
            _build_waze_test_apk(apk_auto, auto_return_zero=False)
            p1 = upstream.verify_waze_dex(apk_auto)
            self.assertTrue(any('isAutomotiveOS' in m for m in p1), p1)

            apk_tags = os.path.join(tmp, 'bad-tags.apk')
            _build_waze_test_apk(apk_tags, include_set_tags=False)
            p2 = upstream.verify_waze_dex(apk_tags)
            self.assertTrue(any('setTags' in m for m in p2), p2)

            apk_sheet = os.path.join(tmp, 'bad-sheet.apk')
            _build_waze_test_apk(apk_sheet, include_sheet_guard=False)
            p3 = upstream.verify_waze_dex(apk_sheet)
            self.assertTrue(any('StartStateSheet' in m for m in p3), p3)


class UpdateAppsJsonTest(unittest.TestCase):
    def test_update_apps_json_updates_only_target_app_fields(self):
        initial = [
            {
                'id': 'microg',
                'name': 'MicroG',
                'version': '0.3.13',
                'downloadUrl': 'https://example.com/microg.apk',
                'fileSize': '100.7 MB',
            },
            {
                'id': 'waze',
                'name': 'Waze Navigation & Live Traffic',
                'packageName': 'com.waze',
                'descriptions': {'vi': 'Bản đồ Waze', 'en': 'Waze map'},
                'category': 'Navigation',
                'version': '5.24.5.0',
                'iconUrl': '/icons/waze.webp',
                'downloadUrl': 'https://file.japp.cloud/old.apk',
                'fileSize': '166.80 MB',
                'sha256': '0' * 64,
            },
        ]
        with tempfile.TemporaryDirectory() as tmp:
            p = os.path.join(tmp, 'apps.json')
            with open(p, 'w', encoding='utf-8') as f:
                json.dump(initial, f, ensure_ascii=False, indent=2)

            rc = upstream.main([
                'update-apps-json',
                '--file', p,
                '--app-id', 'waze',
                '--version', '5.25.0.0',
                '--download-url', 'https://file.japp.cloud/Waze_Mod_V17.2-jaecoo-patched.apk',
                '--size-bytes', str(168142545),
                '--sha256', 'a' * 64,
            ])
            self.assertEqual(rc, 0)

            with open(p, encoding='utf-8') as f:
                updated = json.load(f)
            self.assertEqual(updated[0], initial[0])
            waze = updated[1]
            self.assertEqual(waze['version'], '5.25.0.0')
            self.assertEqual(waze['downloadUrl'], 'https://file.japp.cloud/Waze_Mod_V17.2-jaecoo-patched.apk')
            self.assertEqual(waze['fileSize'], '160.35 MB')
            self.assertEqual(waze['sha256'], 'a' * 64)
            self.assertEqual(waze['descriptions'], {'vi': 'Bản đồ Waze', 'en': 'Waze map'})
            self.assertEqual(waze['iconUrl'], '/icons/waze.webp')

    def test_update_apps_json_fails_when_app_id_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = os.path.join(tmp, 'apps.json')
            with open(p, 'w', encoding='utf-8') as f:
                json.dump([{'id': 'microg'}], f)
            rc = upstream.main([
                'update-apps-json',
                '--file', p,
                '--app-id', 'waze',
                '--version', '5.24.5.0',
                '--download-url', 'https://file.japp.cloud/waze.apk',
                '--size-bytes', '1048576',
                '--sha256', 'b' * 64,
            ])
            self.assertNotEqual(rc, 0)


def _build_chatgpt_test_apk(path, include_safe_vibrator=True, leave_raw_vibrator=False):
    """Build a minimal APK zip whose classes.dex models a patched (or unpatched) ChatGPT base APK."""
    strings = sorted([
        'Landroid/os/Vibrator;',
        'Lapp/jaecoo/extension/chatgpt/SafeVibrator;',
        'Lcom/openai/chatgpt/HapticHelper;',
        'Ljava/lang/Object;',
        'V',
        'VL',
        'cancel',
    ], key=lambda s: s.encode('utf-16-be'))
    s_idx = {s: i for i, s in enumerate(strings)}

    types = [
        'Ljava/lang/Object;',
        'V',
        'Landroid/os/Vibrator;',
        'Lapp/jaecoo/extension/chatgpt/SafeVibrator;',
        'Lcom/openai/chatgpt/HapticHelper;',
    ]
    t_idx = {t: i for i, t in enumerate(types)}

    buf = bytearray(0x70)

    def align4():
        while len(buf) % 4:
            buf.append(0)

    p_vib = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Landroid/os/Vibrator;']))
    align4()

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))

    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))

    proto_off = len(buf)
    protos = [
        (s_idx['V'], t_idx['V'], 0),         # 0: ()V
        (s_idx['VL'], t_idx['V'], p_vib),    # 1: (Landroid/os/Vibrator;)V
    ]
    for shorty, ret, params_off in protos:
        buf.extend(struct.pack('<III', shorty, ret, params_off))

    methods = [
        # 0: Vibrator->cancel()V
        (t_idx['Landroid/os/Vibrator;'], 0, s_idx['cancel']),
        # 1: SafeVibrator->cancel(Vibrator)V
        (t_idx['Lapp/jaecoo/extension/chatgpt/SafeVibrator;'], 1, s_idx['cancel']),
        # 2: HapticHelper->cancel(Vibrator)V
        (t_idx['Lcom/openai/chatgpt/HapticHelper;'], 1, s_idx['cancel']),
    ]
    meth_off = len(buf)
    for cls_i, proto_i, name_i in methods:
        buf.extend(struct.pack('<HHI', cls_i, proto_i, name_i))

    cls_count = 2 if include_safe_vibrator else 1
    cls_off = len(buf)
    buf.extend(b'\x00' * (32 * cls_count))

    for i, s in enumerate(strings):
        struct.pack_into('<I', buf, str_off + 4 * i, len(buf))
        raw = s.encode('utf-8')
        buf.extend(_uleb(len(s)) + raw + b'\x00')

    # SafeVibrator.cancel(Vibrator) -> invoke-virtual {v0}, Vibrator->cancel(); return-void
    align4()
    code_safe = len(buf)
    insns_safe = struct.pack('<HHH', 0x106E, 0, 0x0000) + struct.pack('<H', 0x000E)
    buf.extend(struct.pack('<HHHHII', 1, 1, 1, 0, 0, len(insns_safe) // 2) + insns_safe)

    # HapticHelper.cancel(Vibrator) -> invoke-static SafeVibrator->cancel (or raw Vibrator->cancel)
    align4()
    code_helper = len(buf)
    if leave_raw_vibrator:
        call_insn = struct.pack('<HHH', 0x106E, 0, 0x0000)
    else:
        call_insn = struct.pack('<HHH', 0x1071, 1, 0x0000)
    insns_helper = call_insn + struct.pack('<H', 0x000E)
    buf.extend(struct.pack('<HHHHII', 1, 1, 1, 0, 0, len(insns_helper) // 2) + insns_helper)

    def write_class_data(method_idx, code_off):
        off = len(buf)
        buf.extend(_uleb(0) + _uleb(0) + _uleb(1) + _uleb(0))
        buf.extend(_uleb(method_idx) + _uleb(0x0009) + _uleb(code_off))
        return off

    cd_helper = write_class_data(2, code_helper)
    class_defs = [
        (t_idx['Lcom/openai/chatgpt/HapticHelper;'], 1, t_idx['Ljava/lang/Object;'], 0, 0xFFFFFFFF, 0, cd_helper, 0),
    ]
    if include_safe_vibrator:
        cd_safe = write_class_data(1, code_safe)
        class_defs.insert(
            0,
            (t_idx['Lapp/jaecoo/extension/chatgpt/SafeVibrator;'], 1, t_idx['Ljava/lang/Object;'], 0, 0xFFFFFFFF, 0, cd_safe, 0),
        )

    for idx, cd in enumerate(class_defs):
        struct.pack_into('<IIIIIIII', buf, cls_off + 32 * idx, *cd)

    file_size = len(buf)
    buf[0:8] = b'dex\n035\x00'
    struct.pack_into('<I', buf, 32, file_size)
    struct.pack_into('<I', buf, 36, 0x70)
    struct.pack_into('<I', buf, 40, 0x12345678)
    struct.pack_into('<II', buf, 56, len(strings), str_off)
    struct.pack_into('<II', buf, 64, len(types), type_off)
    struct.pack_into('<II', buf, 72, len(protos), proto_off)
    struct.pack_into('<II', buf, 88, len(methods), meth_off)
    struct.pack_into('<II', buf, 96, len(class_defs), cls_off)

    with zipfile.ZipFile(path, 'w') as zf:
        zf.writestr('classes.dex', bytes(buf))


class ChatGptUpstreamTest(unittest.TestCase):
    SAMPLE_LOCATION = (
        'https://data.winudf.com/XAPK/Y29tLm9wZW5haS5jaGF0Z3B0XzI2MzI4MTVfYzAzMzllYjQ'
        '?_p=Y29tLm9wZW5haS5jaGF0Z3B0&filename=ChatGPT_1.2026.328_APKPure.xapk'
        '&full_size=126683687&is_hot=true&package_name=com.openai.chatgpt&source=web'
    )

    def test_parse_apkpure_redirect(self):
        meta = upstream.parse_apkpure_redirect(self.SAMPLE_LOCATION)
        self.assertEqual(meta['app'], 'chatgpt')
        self.assertEqual(meta['version_name'], '1.2026.328')
        self.assertEqual(meta['version_code'], '2632815')
        self.assertEqual(meta['build_id'], '2632815-c0339eb4')
        self.assertEqual(meta['apk_size_bytes'], 126683687)
        self.assertEqual(meta['release_tag'], 'chatgpt-1.2026.328-2632815')
        self.assertEqual(meta['out_filename'], 'ChatGPT_1.2026.328-jaecoo-patched.xapk')
        self.assertEqual(meta['download_url'], self.SAMPLE_LOCATION)

    def test_parse_apkpure_redirect_rejects_wrong_package(self):
        bad = self.SAMPLE_LOCATION.replace('com.openai.chatgpt', 'com.other.app')
        with self.assertRaises(ValueError):
            upstream.parse_apkpure_redirect(bad)

    def test_fetch_redirect_and_check_chatgpt(self):
        sample_loc = self.SAMPLE_LOCATION

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_HEAD(self):
                self.send_response(302)
                self.send_header('Location', sample_loc)
                self.end_headers()

            def log_message(self, *args):
                pass

        srv = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            url = f'http://127.0.0.1:{srv.server_address[1]}/b/XAPK/com.openai.chatgpt?version=latest'
            with tempfile.TemporaryDirectory() as tmp:
                out_json = os.path.join(tmp, 'meta.json')
                rc = upstream.main([
                    'check', '--app', 'chatgpt',
                    '--page-url', url,
                    '--known-tag', 'chatgpt-1.2026.328-2632815',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta = json.load(f)
                self.assertFalse(meta['has_update'])
                self.assertEqual(meta['version_name'], '1.2026.328')

                rc2 = upstream.main([
                    'check', '--app', 'chatgpt',
                    '--page-url', url,
                    '--known-tag', 'chatgpt-1.2026.307-2630715',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc2, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta2 = json.load(f)
                self.assertTrue(meta2['has_update'])
        finally:
            srv.shutdown()
            srv.server_close()

    def test_verify_chatgpt_dex_and_xapk(self):
        with tempfile.TemporaryDirectory() as tmp:
            good_base = os.path.join(tmp, 'good.apk')
            _build_chatgpt_test_apk(good_base, include_safe_vibrator=True, leave_raw_vibrator=False)
            problems, rewritten = upstream.verify_chatgpt_dex(good_base)
            self.assertEqual(problems, [])
            self.assertEqual(rewritten, 1)

            bad_base = os.path.join(tmp, 'bad.apk')
            _build_chatgpt_test_apk(bad_base, include_safe_vibrator=True, leave_raw_vibrator=True)
            problems2, rewritten2 = upstream.verify_chatgpt_dex(bad_base)
            self.assertEqual(rewritten2, 0)
            self.assertTrue(any('unpatched Vibrator' in p for p in problems2), problems2)

            xapk_path = os.path.join(tmp, 'chatgpt.xapk')
            with zipfile.ZipFile(xapk_path, 'w') as zf:
                zf.writestr('manifest.json', json.dumps({
                    'package_name': 'com.openai.chatgpt',
                    'min_sdk_version': '30',
                }))
                zf.write(good_base, 'com.openai.chatgpt.apk')
            rc = upstream.main(['verify-chatgpt', xapk_path, '--dex-only'])
            self.assertEqual(rc, 0)


def _build_gmaps_test_apk(path, include_install=True, include_set_ids=True, include_density_wrap=True):
    strings = sorted([
        '<init>',
        'LL',
        'Landroid/app/Application;',
        'Landroid/content/Context;',
        'Lapp/jaecoo/extension/cluster/ClusterChrome;',
        'Lapp/jaecoo/extension/cluster/DensityOverride;',
        'Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;',
        'Ljava/lang/Object;',
        'Ljava/lang/String;',
        'V',
        'VL',
        'attachBaseContext',
        'install',
        'setIds',
        'wrap',
    ])
    s_idx = {s: i for i, s in enumerate(strings)}
    types = [
        'Landroid/app/Application;',
        'Landroid/content/Context;',
        'Lapp/jaecoo/extension/cluster/ClusterChrome;',
        'Lapp/jaecoo/extension/cluster/DensityOverride;',
        'Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;',
        'Ljava/lang/Object;',
        'Ljava/lang/String;',
        'V',
    ]
    t_idx = {t: i for i, t in enumerate(types)}

    buf = bytearray(0x70)

    def align4():
        while len(buf) % 4:
            buf.append(0)

    p_app = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Landroid/app/Application;']))
    align4()

    p_str = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Ljava/lang/String;']))
    align4()

    p_ctx = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Landroid/content/Context;']))
    align4()

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))

    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))

    proto_off = len(buf)
    protos = [
        (s_idx['V'], t_idx['V'], 0),                                   # 0: ()V
        (s_idx['VL'], t_idx['V'], p_app),                              # 1: (Landroid/app/Application;)V
        (s_idx['VL'], t_idx['V'], p_str),                              # 2: (Ljava/lang/String;)V
        (s_idx['VL'], t_idx['V'], p_ctx),                              # 3: (Landroid/content/Context;)V
        (s_idx['LL'], t_idx['Landroid/content/Context;'], p_ctx),      # 4: (Landroid/content/Context;)Landroid/content/Context;
    ]
    for shorty, ret, params_off in protos:
        buf.extend(struct.pack('<III', shorty, ret, params_off))

    methods = [
        # 0: ClusterChrome->install(Application)V
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 1, s_idx['install']),
        # 1: ClusterChrome->setIds(String)V
        (t_idx['Lapp/jaecoo/extension/cluster/ClusterChrome;'], 2, s_idx['setIds']),
        # 2: DensityOverride->wrap(Context)Context
        (t_idx['Lapp/jaecoo/extension/cluster/DensityOverride;'], 4, s_idx['wrap']),
        # 3: GoogleMapsApplication-><init>()V
        (t_idx['Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;'], 0, s_idx['<init>']),
        # 4: GoogleMapsApplication->attachBaseContext(Context)V
        (t_idx['Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;'], 3, s_idx['attachBaseContext']),
    ]
    meth_off = len(buf)
    for cls_i, proto_i, name_i in methods:
        buf.extend(struct.pack('<HHI', cls_i, proto_i, name_i))

    cls_off = len(buf)
    buf.extend(b'\x00' * 32)

    for i, s in enumerate(strings):
        struct.pack_into('<I', buf, str_off + 4 * i, len(buf))
        raw = s.encode('utf-8')
        buf.extend(_uleb(len(s)) + raw + b'\x00')

    align4()
    code_ctor = len(buf)
    insns = bytearray()
    if include_install:
        insns.extend(struct.pack('<HHH', 0x1071, 0, 0x0000))
    if include_set_ids:
        insns.extend(struct.pack('<HHH', 0x1071, 1, 0x0000))
    insns.extend(struct.pack('<H', 0x000E))
    buf.extend(struct.pack('<HHHHII', 1, 1, 1, 0, 0, len(insns) // 2) + insns)

    align4()
    code_attach = len(buf)
    attach_insns = bytearray()
    if include_density_wrap:
        attach_insns.extend(struct.pack('<HHH', 0x1071, 2, 0x0000))
    attach_insns.extend(struct.pack('<H', 0x000E))
    buf.extend(struct.pack('<HHHHII', 2, 2, 1, 0, 0, len(attach_insns) // 2) + attach_insns)

    cd_off = len(buf)
    buf.extend(_uleb(0) + _uleb(0) + _uleb(1) + _uleb(1))
    buf.extend(_uleb(3) + _uleb(0x10001) + _uleb(code_ctor))
    buf.extend(_uleb(4) + _uleb(0x0001) + _uleb(code_attach))

    struct.pack_into(
        '<IIIIIIII',
        buf,
        cls_off,
        t_idx['Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;'],
        1,
        t_idx['Ljava/lang/Object;'],
        0,
        0xFFFFFFFF,
        0,
        cd_off,
        0,
    )

    file_size = len(buf)
    buf[0:8] = b'dex\n035\x00'
    struct.pack_into('<I', buf, 32, file_size)
    struct.pack_into('<I', buf, 36, 0x70)
    struct.pack_into('<I', buf, 40, 0x12345678)
    struct.pack_into('<II', buf, 56, len(strings), str_off)
    struct.pack_into('<II', buf, 64, len(types), type_off)
    struct.pack_into('<II', buf, 72, len(protos), proto_off)
    struct.pack_into('<II', buf, 88, len(methods), meth_off)
    struct.pack_into('<II', buf, 96, 1, cls_off)

    with zipfile.ZipFile(path, 'w') as zf:
        zf.writestr('classes.dex', bytes(buf))


class GoogleMapsUpstreamTest(unittest.TestCase):
    SAMPLE_LOCATION = (
        'https://data.winudf.com/APK/Y29tLmdvb2dsZS5hbmRyb2lkLmFwcHMubWFwc18xMDY4ODkyNjkyXzZlODRhYjcw'
        '?_p=Y29tLmdvb2dsZS5hbmRyb2lkLmFwcHMubWFwcw%3D%3D&filename=Google+Maps_26.47.01.1022347503_APKPure.apk'
        '&full_size=308899174&is_hot=true&package_name=com.google.android.apps.maps&source=web'
    )

    def test_parse_apkpure_redirect_gmaps(self):
        meta = upstream.parse_apkpure_redirect(
            self.SAMPLE_LOCATION,
            package_name=upstream.GMAPS_UPSTREAM_PACKAGE,
            source_url=upstream.APKPURE_GMAPS_DOWNLOAD_URL,
            app='gmaps',
        )
        self.assertEqual(meta['app'], 'gmaps')
        self.assertEqual(meta['package_name'], 'com.google.android.apps.maps')
        self.assertEqual(meta['version_name'], '26.47.01.1022347503')
        self.assertEqual(meta['version_code'], '1068892692')
        self.assertEqual(meta['build_id'], '1068892692-6e84ab70')
        self.assertEqual(meta['apk_size_bytes'], 308899174)
        self.assertEqual(meta['release_tag'], 'gmaps-26.47.01.1022347503-1068892692')
        self.assertEqual(meta['out_filename'], 'GoogleMaps_26.47.01.1022347503-jaecoo-patched.apk')

    def test_fetch_redirect_and_check_gmaps(self):
        sample_loc = self.SAMPLE_LOCATION

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_HEAD(self):
                self.send_response(302)
                self.send_header('Location', sample_loc)
                self.end_headers()

            def log_message(self, *args):
                pass

        srv = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            url = f'http://127.0.0.1:{srv.server_address[1]}/b/APK/com.google.android.apps.maps?version=latest'
            with tempfile.TemporaryDirectory() as tmp:
                out_json = os.path.join(tmp, 'meta.json')
                rc = upstream.main([
                    'check', '--app', 'gmaps',
                    '--page-url', url,
                    '--known-tag', 'gmaps-26.47.01.1022347503-1068892692',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta = json.load(f)
                self.assertFalse(meta['has_update'])
                self.assertEqual(meta['version_name'], '26.47.01.1022347503')

                rc2 = upstream.main([
                    'check', '--app', 'gmaps',
                    '--page-url', url,
                    '--known-tag', 'gmaps-26.38.01.980791571-1068700000',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc2, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta2 = json.load(f)
                self.assertTrue(meta2['has_update'])
        finally:
            srv.shutdown()
            srv.server_close()

    def test_verify_gmaps_dex(self):
        with tempfile.TemporaryDirectory() as tmp:
            good = os.path.join(tmp, 'good.apk')
            _build_gmaps_test_apk(good, include_install=True, include_set_ids=True)
            self.assertEqual(upstream.verify_gmaps_dex(good), [])
            self.assertEqual(upstream.main(['verify-gmaps', good, '--dex-only']), 0)

            bad = os.path.join(tmp, 'bad.apk')
            _build_gmaps_test_apk(bad, include_install=True, include_set_ids=False)
            problems = upstream.verify_gmaps_dex(bad)
            self.assertTrue(any('setIds' in p for p in problems), problems)
            self.assertEqual(upstream.main(['verify-gmaps', bad, '--dex-only']), 5)


def _build_vietmap_test_apk(path, include_tap_call=True, include_projection_gate=True):
    """Build a minimal APK zip whose classes.dex models MainActivity.onMethodCall and CarAppBinder."""
    strings = sorted([
        'Landroid/content/Context;',
        'Landroidx/car/app/CarAppBinder;',
        'Lapp/jaecoo/extension/cluster/ProjectionGate;',
        'Lcom/example/jaecooapp/vietmaptap/VietmapTap;',
        'Ljava/lang/Object;',
        'Lvn/vietmap/live/MainActivity;',
        'V',
        'VLL',
        'Z',
        'ZL',
        'allowedHost',
        'onCall',
        'onHandshakeCompleted',
        'onMethodCall',
    ], key=lambda s: s.encode('utf-16-be'))
    s_idx = {s: i for i, s in enumerate(strings)}

    types = [
        'Ljava/lang/Object;',
        'V',
        'Z',
        'Landroid/content/Context;',
        'Lvn/vietmap/live/MainActivity;',
        'Lcom/example/jaecooapp/vietmaptap/VietmapTap;',
        'Landroidx/car/app/CarAppBinder;',
        'Lapp/jaecoo/extension/cluster/ProjectionGate;',
    ]
    t_idx = {t: i for i, t in enumerate(types)}

    buf = bytearray(0x70)

    def align4():
        while len(buf) % 4:
            buf.append(0)

    p_ctx_obj = len(buf)
    buf.extend(struct.pack('<IHH', 2, t_idx['Landroid/content/Context;'], t_idx['Ljava/lang/Object;']))
    align4()

    p_obj_obj = len(buf)
    buf.extend(struct.pack('<IHH', 2, t_idx['Ljava/lang/Object;'], t_idx['Ljava/lang/Object;']))
    align4()

    p_obj = len(buf)
    buf.extend(struct.pack('<IH', 1, t_idx['Ljava/lang/Object;']))
    align4()

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))

    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))

    proto_off = len(buf)
    protos = [
        (s_idx['V'], t_idx['V'], 0),            # 0: ()V
        (s_idx['VLL'], t_idx['V'], p_ctx_obj),  # 1: (Landroid/content/Context;Ljava/lang/Object;)V
        (s_idx['VLL'], t_idx['V'], p_obj_obj),  # 2: (Ljava/lang/Object;Ljava/lang/Object;)V
        (s_idx['ZL'], t_idx['Z'], p_obj),       # 3: (Ljava/lang/Object;)Z
    ]
    for shorty, ret, params_off in protos:
        buf.extend(struct.pack('<III', shorty, ret, params_off))

    methods = [
        # 0: VietmapTap->onCall(Context, Object)V
        (t_idx['Lcom/example/jaecooapp/vietmaptap/VietmapTap;'], 1, s_idx['onCall']),
        # 1: ProjectionGate->allowedHost(Object)Z
        (t_idx['Lapp/jaecoo/extension/cluster/ProjectionGate;'], 3, s_idx['allowedHost']),
        # 2: MainActivity->onMethodCall(Object, Object)V
        (t_idx['Lvn/vietmap/live/MainActivity;'], 2, s_idx['onMethodCall']),
        # 3: CarAppBinder->onHandshakeCompleted()V
        (t_idx['Landroidx/car/app/CarAppBinder;'], 0, s_idx['onHandshakeCompleted']),
    ]
    meth_off = len(buf)
    for cls_i, proto_i, name_i in methods:
        buf.extend(struct.pack('<HHI', cls_i, proto_i, name_i))

    cls_off = len(buf)
    buf.extend(b'\x00' * (32 * 2))

    for i, s in enumerate(strings):
        struct.pack_into('<I', buf, str_off + 4 * i, len(buf))
        raw = s.encode('utf-8')
        buf.extend(_uleb(len(s)) + raw + b'\x00')

    align4()
    code_on_method = len(buf)
    insns_m = bytearray()
    if include_tap_call:
        insns_m.extend(struct.pack('<HHH', 0x2071, 0, 0x0010))  # invoke-static {v0, v1}, VietmapTap->onCall
    insns_m.extend(struct.pack('<H', 0x000E))
    buf.extend(struct.pack('<HHHHII', 3, 3, 2, 0, 0, len(insns_m) // 2) + insns_m)

    align4()
    code_binder = len(buf)
    insns_b = bytearray()
    if include_projection_gate:
        insns_b.extend(struct.pack('<HHH', 0x1071, 1, 0x0000))  # invoke-static {v0}, ProjectionGate->allowedHost
    insns_b.extend(struct.pack('<H', 0x000E))
    buf.extend(struct.pack('<HHHHII', 2, 1, 1, 0, 0, len(insns_b) // 2) + insns_b)

    class_specs = [
        (t_idx['Lvn/vietmap/live/MainActivity;'], 2, code_on_method),
        (t_idx['Landroidx/car/app/CarAppBinder;'], 3, code_binder),
    ]
    for ci, (cls_type, meth_idx, code_off) in enumerate(class_specs):
        cd_off = len(buf)
        buf.extend(_uleb(0) + _uleb(0) + _uleb(0) + _uleb(1))
        buf.extend(_uleb(meth_idx) + _uleb(0x0001) + _uleb(code_off))
        struct.pack_into(
            '<8I', buf, cls_off + 32 * ci,
            cls_type, 0x0001, t_idx['Ljava/lang/Object;'], 0, 0xFFFFFFFF, 0, cd_off, 0,
        )

    file_size = len(buf)
    buf[0:8] = b'dex\n035\x00'
    struct.pack_into('<I', buf, 32, file_size)
    struct.pack_into('<I', buf, 36, 0x70)
    struct.pack_into('<I', buf, 40, 0x12345678)
    struct.pack_into('<II', buf, 56, len(strings), str_off)
    struct.pack_into('<II', buf, 64, len(types), type_off)
    struct.pack_into('<II', buf, 72, len(protos), proto_off)
    struct.pack_into('<II', buf, 88, len(methods), meth_off)
    struct.pack_into('<II', buf, 96, len(class_specs), cls_off)

    with zipfile.ZipFile(path, 'w') as zf:
        zf.writestr('classes.dex', bytes(buf))


class VietmapUpstreamTest(unittest.TestCase):
    SAMPLE_LOCATION = (
        'https://data.winudf.com/XAPK/dm4udmlldG1hcC5saXZlXzE3OTQxNDI3MF9mNzQ0ZGE4NQ'
        '?_p=dm4udmlldG1hcC5saXZl&filename=VIETMAP+LIVE+-+MiMi+AI_3.4.5_APKPure.xapk'
        '&full_size=177804500&is_hot=true&package_name=vn.vietmap.live&source=web'
    )

    def test_parse_apkpure_redirect_vietmap(self):
        meta = upstream.parse_apkpure_redirect(
            self.SAMPLE_LOCATION,
            package_name=upstream.VIETMAP_PACKAGE,
            source_url=upstream.APKPURE_VIETMAP_DOWNLOAD_URL,
            app='vietmap',
        )
        self.assertEqual(meta['app'], 'vietmap')
        self.assertEqual(meta['package_name'], 'vn.vietmap.live')
        self.assertEqual(meta['version_name'], '3.4.5')
        self.assertEqual(meta['version_code'], '179414270')
        self.assertEqual(meta['build_id'], '179414270-f744da85')
        self.assertEqual(meta['apk_size_bytes'], 177804500)
        self.assertEqual(meta['release_tag'], 'vietmap-3.4.5-179414270')
        self.assertEqual(meta['out_filename'], 'VIETMAP_LIVE_3.4.5-jaecoo-patched.apk')

    def test_fetch_redirect_and_check_vietmap(self):
        sample_loc = self.SAMPLE_LOCATION

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_HEAD(self):
                self.send_response(302)
                self.send_header('Location', sample_loc)
                self.end_headers()

            def log_message(self, *args):
                pass

        srv = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            url = f'http://127.0.0.1:{srv.server_address[1]}/b/XAPK/vn.vietmap.live?version=latest'
            with tempfile.TemporaryDirectory() as tmp:
                out_json = os.path.join(tmp, 'meta.json')
                rc = upstream.main([
                    'check', '--app', 'vietmap',
                    '--page-url', url,
                    '--known-tag', 'vietmap-3.4.5-179414270',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta = json.load(f)
                self.assertFalse(meta['has_update'])
                self.assertEqual(meta['version_name'], '3.4.5')

                rc2 = upstream.main([
                    'check', '--app', 'vietmap',
                    '--page-url', url,
                    '--known-tag', 'vietmap-3.4.4-179327630',
                    '--json-out', out_json,
                ])
                self.assertEqual(rc2, 0)
                with open(out_json, encoding='utf-8') as f:
                    meta2 = json.load(f)
                self.assertTrue(meta2['has_update'])
        finally:
            srv.shutdown()
            srv.server_close()

    def test_verify_vietmap_dex(self):
        with tempfile.TemporaryDirectory() as tmp:
            good = os.path.join(tmp, 'good.apk')
            _build_vietmap_test_apk(good, include_tap_call=True, include_projection_gate=True)
            self.assertEqual(upstream.verify_vietmap_dex(good), [])
            self.assertEqual(upstream.main(['verify-vietmap', good, '--dex-only']), 0)

            bad_tap = os.path.join(tmp, 'bad_tap.apk')
            _build_vietmap_test_apk(bad_tap, include_tap_call=False, include_projection_gate=True)
            problems_tap = upstream.verify_vietmap_dex(bad_tap)
            self.assertTrue(any('VietmapTap' in p for p in problems_tap), problems_tap)
            self.assertEqual(upstream.main(['verify-vietmap', bad_tap, '--dex-only']), 5)

            bad_gate = os.path.join(tmp, 'bad_gate.apk')
            _build_vietmap_test_apk(bad_gate, include_tap_call=True, include_projection_gate=False)
            problems_gate = upstream.verify_vietmap_dex(bad_gate)
            self.assertTrue(any('ProjectionGate' in p for p in problems_gate), problems_gate)
            self.assertEqual(upstream.main(['verify-vietmap', bad_gate, '--dex-only']), 5)



def _build_members_apk(path, classes, methods, fields):
    """APK whose classes.dex declares `classes` (descriptors) and references `methods`
    ('Lc;->name(params)ret') and `fields` ('Lc;->name:type'); no code."""
    import re as _re
    msig = [_re.fullmatch(r'(L[^;]+;)->([^(]+)\(((?:\[*(?:L[^;]+;|[A-Z]))*)\)(\[*(?:L[^;]+;|[A-Z]))', m)
            for m in methods]
    assert all(msig), methods
    fsig = [_re.fullmatch(r'(L[^;]+;)->([^:]+):(.+)', f) for f in fields]
    assert all(fsig), fields

    def split_params(p):
        return _re.findall(r'\[*(?:L[^;]+;|[A-Z])', p)

    types = set(classes) | {'Ljava/lang/Object;'}
    names = set()
    for m in msig:
        types.update([m.group(1), m.group(4), *split_params(m.group(3))])
        names.add(m.group(2))
    for f in fsig:
        types.update([f.group(1), f.group(3)])
        names.add(f.group(2))
    shorty = 'X'
    strings = sorted(types | names | {shorty}, key=lambda s: s.encode('utf-16-be'))
    s_idx = {s: i for i, s in enumerate(strings)}
    types = sorted(types, key=lambda t: s_idx[t])
    t_idx = {t: i for i, t in enumerate(types)}

    buf = bytearray(0x70)

    def align4():
        while len(buf) % 4:
            buf.append(0)

    protos = []
    proto_key = {}
    for m in msig:
        key = (m.group(3), m.group(4))
        if key in proto_key:
            continue
        params = split_params(m.group(3))
        p_off = 0
        if params:
            align4()
            p_off = len(buf)
            buf.extend(struct.pack('<I', len(params)) + b''.join(struct.pack('<H', t_idx[t]) for t in params))
        proto_key[key] = len(protos)
        protos.append((s_idx[shorty], t_idx[m.group(4)], p_off))
    align4()

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))
    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))
    proto_off = len(buf)
    for p in protos:
        buf.extend(struct.pack('<III', *p))
    field_off = len(buf)
    for f in fsig:
        buf.extend(struct.pack('<HHI', t_idx[f.group(1)], t_idx[f.group(3)], s_idx[f.group(2)]))
    meth_off = len(buf)
    for m in msig:
        buf.extend(struct.pack('<HHI', t_idx[m.group(1)], proto_key[(m.group(3), m.group(4))], s_idx[m.group(2)]))
    cls_off = len(buf)
    for c in classes:
        buf.extend(struct.pack('<8I', t_idx[c], 0x0001, t_idx['Ljava/lang/Object;'], 0, 0xFFFFFFFF, 0, 0, 0))
    for i, s in enumerate(strings):
        struct.pack_into('<I', buf, str_off + 4 * i, len(buf))
        buf.extend(_uleb(len(s)) + s.encode('utf-8') + b'\x00')

    buf[0:8] = b'dex\n035\x00'
    struct.pack_into('<I', buf, 32, len(buf))
    struct.pack_into('<I', buf, 36, 0x70)
    struct.pack_into('<II', buf, 56, len(strings), str_off)
    struct.pack_into('<II', buf, 64, len(types), type_off)
    struct.pack_into('<II', buf, 72, len(protos), proto_off)
    struct.pack_into('<II', buf, 80, len(fsig), field_off)
    struct.pack_into('<II', buf, 88, len(msig), meth_off)
    struct.pack_into('<II', buf, 96, len(classes), cls_off)
    with zipfile.ZipFile(path, 'w') as zf:
        zf.writestr('classes.dex', bytes(buf))


def _youtube_members(drop=()):
    classes = [c for c in upstream.YOUTUBE_REQUIRED_CLASSES if c not in drop]
    methods = [m + 'V' if m.endswith(')') else m for m in upstream.YOUTUBE_REQUIRED_METHODS if m not in drop]
    fields = [f + 'Ljava/lang/String;' for f in upstream.YOUTUBE_REQUIRED_FIELDS if f not in drop]
    return classes, methods, fields


class YouTubeUpstreamTest(unittest.TestCase):
    RESOLVED = {
        'version': '21.35.448',
        'downloadUrl': 'https://github.com/vancedto/vanced.to/releases/download/2026-49/'
                       'vanced.to_morphe_com.google.android.youtube_arm64v8a_v21.35.448_cli2.4.0.apk',
        'sizeBytes': 123456789,
        'sha256': 'ab' * 32,
        'source': 'https://github.com/vancedto/vanced.to/releases/tag/2026-49',
    }

    def test_check_meta_names_tag_and_output_from_version(self):
        meta = upstream.youtube_check_meta(self.RESOLVED, revision=3)
        self.assertEqual(meta['app'], 'youtube')
        self.assertEqual(meta['package_name'], 'app.morphe.android.youtube')
        self.assertEqual(meta['version_name'], '21.35.448')
        # vanced.to republishes one YouTube version with newer Morphe patches: the APK digest tells them apart.
        # ...and the patch revision tells our own rebuilds of one upstream APK apart.
        self.assertEqual(meta['revision'], 3)
        self.assertEqual(meta['release_tag'], 'youtube-21.35.448-abababab-r3')
        self.assertEqual(meta['out_filename'], 'YouTube_21.35.448-abababab-r3-jaecoo-patched.apk')
        self.assertEqual(meta['build_name'],
                         'vanced.to_morphe_com.google.android.youtube_arm64v8a_v21.35.448_cli2.4.0.apk')
        self.assertEqual(meta['build_id'], 'abababababab')
        self.assertEqual(meta['download_url'], self.RESOLVED['downloadUrl'])
        self.assertEqual(meta['fallback_url'], '')
        self.assertEqual(meta['sha256'], 'ab' * 32)
        self.assertEqual(meta['apk_size_bytes'], 123456789)

    def test_check_meta_without_digest_uses_version_as_build_id(self):
        meta = upstream.youtube_check_meta(dict(self.RESOLVED, sha256=''), revision=1)
        self.assertEqual(meta['build_id'], '21.35.448')
        self.assertEqual(meta['sha256'], '')
        self.assertEqual(meta['release_tag'], 'youtube-21.35.448-r1')
        self.assertEqual(meta['out_filename'], 'YouTube_21.35.448-r1-jaecoo-patched.apk')

    def test_bundled_revision_is_positive_and_bad_files_fail(self):
        self.assertGreater(upstream.youtube_revision(), 0)
        with tempfile.TemporaryDirectory() as tmp:
            bad = os.path.join(tmp, 'revision.txt')
            with open(bad, 'w', encoding='utf-8') as f:
                f.write('r2\n')
            with self.assertRaises(ValueError):
                upstream.youtube_revision(bad)

    def test_raising_the_revision_rebuilds_a_published_upstream_apk(self):
        from unittest import mock
        import app_updates
        rev = upstream.youtube_revision()
        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(app_updates, 'resolve_vanced_stable_youtube', return_value=dict(self.RESOLVED)):
            out = os.path.join(tmp, 'meta.json')
            self.assertEqual(upstream.main(['check', '--app', 'youtube', '--known-tag',
                                            f'youtube-21.35.448-abababab-r{rev - 1}', '--json-out', out]), 0)
            with open(out, encoding='utf-8') as f:
                self.assertTrue(json.load(f)['has_update'])

    def test_check_youtube_skips_a_published_tag(self):
        from unittest import mock
        import app_updates
        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(app_updates, 'resolve_vanced_stable_youtube', return_value=dict(self.RESOLVED)):
            out = os.path.join(tmp, 'meta.json')
            tag = f'youtube-21.35.448-abababab-r{upstream.youtube_revision()}'
            self.assertEqual(upstream.main(['check', '--app', 'youtube', '--known-tag', tag,
                                            '--json-out', out]), 0)
            with open(out, encoding='utf-8') as f:
                self.assertFalse(json.load(f)['has_update'])

            self.assertEqual(upstream.main(['check', '--app', 'youtube', '--known-tag', 'youtube-21.35.448-cdcdcdcd',
                                            '--json-out', out]), 0)
            with open(out, encoding='utf-8') as f:
                self.assertTrue(json.load(f)['has_update'])

    def test_verify_youtube_dex_accepts_complete_apk(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = os.path.join(tmp, 'yt.apk')
            _build_members_apk(apk, *_youtube_members())
            self.assertEqual(upstream.verify_youtube_dex(apk), [])
            self.assertEqual(upstream.main(['verify-youtube', apk, '--dex-only']), 0)

    def test_verify_youtube_dex_flags_missing_extension_class(self):
        svc = 'Lapp/jaecoo/extension/youtube/YouTubeEmbedService;'
        with tempfile.TemporaryDirectory() as tmp:
            apk = os.path.join(tmp, 'yt.apk')
            _build_members_apk(apk, *_youtube_members(drop=(svc,)))
            problems = upstream.verify_youtube_dex(apk)
            self.assertTrue(any('YouTubeEmbedService' in p for p in problems), problems)
            self.assertEqual(upstream.main(['verify-youtube', apk, '--dex-only']), 5)

    def test_verify_youtube_dex_flags_renamed_morphe_member(self):
        fetch = 'Lapp/morphe/extension/youtube/cast/CastStreams;->fetch(Ljava/lang/String;)'
        title = 'Lapp/morphe/extension/youtube/cast/CastStreams;->title:'
        self.assertIn(fetch, upstream.YOUTUBE_REQUIRED_METHODS)
        self.assertIn(title, upstream.YOUTUBE_REQUIRED_FIELDS)
        with tempfile.TemporaryDirectory() as tmp:
            apk = os.path.join(tmp, 'yt.apk')
            _build_members_apk(apk, *_youtube_members(drop=(fetch, title)))
            problems = upstream.verify_youtube_dex(apk)
            self.assertTrue(any('->fetch(' in p for p in problems), problems)
            self.assertTrue(any('->title:' in p for p in problems), problems)

    def test_every_reflected_morphe_member_is_verified(self):
        # A member MorpheStreams.java looks up but verify-youtube does not check ships an APK that lists videos and
        # plays none (CastStreamServer's constructor, Morphe 2.6.0).
        src = os.path.join(HERE, '..', 'extensions', 'youtube', 'src', 'main', 'java', 'app', 'jaecoo', 'extension',
                           'youtube', 'MorpheStreams.java')
        with open(src, encoding='utf-8') as f:
            code = f.read()
        owners = {'streamsCls': 'youtube/cast/CastStreams;', 'streamCls': 'youtube/cast/CastStreams$Stream;',
                  'downloadsCls': 'shared/patches/BaseInAppDownloadsPatch;'}
        looked_up = re.findall(r'\b(method|field)\((\w+), "(\w+)"', code)
        self.assertTrue(looked_up)
        for kind, owner, name in looked_up:
            prefix = f'Lapp/morphe/extension/{owners[owner]}->{name}' + ('(' if kind == 'method' else ':')
            required = upstream.YOUTUBE_REQUIRED_METHODS if kind == 'method' else upstream.YOUTUBE_REQUIRED_FIELDS
            self.assertTrue(any(r.startswith(prefix) for r in required), prefix)
        self.assertNotIn('getDeclaredConstructor', code)


class StoreMicrogTest(unittest.TestCase):
    OLD = 'app.revanced.android.gms'
    NEW = 'app.morphe.android.gms'

    def _run(self, spoof_packages, store_packages):
        import test_app_updates
        elements = [('manifest', [('package', 'app.morphe.android.youtube')])]
        # The new builds also query the old package, only to tell the user that it is too old.
        elements += [('package', [('name', p)]) for p in (self.OLD, self.NEW)]
        for p in spoof_packages:
            elements += [('meta-data', [('name', f'{p}.SPOOFED_PACKAGE_NAME')]),
                         ('meta-data', [('name', f'{p}.SPOOFED_PACKAGE_SIGNATURE')])]
        with tempfile.TemporaryDirectory() as tmp:
            apk, apps = os.path.join(tmp, 'y.apk'), os.path.join(tmp, 'apps.json')
            with zipfile.ZipFile(apk, 'w') as zf:
                zf.writestr('AndroidManifest.xml', test_app_updates._axml(elements))
            with open(apps, 'w', encoding='utf-8') as f:
                json.dump([{'id': p, 'packageName': p} for p in store_packages], f)
            err = io.StringIO()
            with mock.patch('sys.stderr', err):
                rc = upstream.main(['verify-store-microg', apk, '--apps-json', apps])
            return rc, err.getvalue()

    def test_passes_when_the_store_has_the_microg_the_apk_uses(self):
        self.assertEqual(self._run([self.OLD], [self.OLD])[0], 0)
        self.assertEqual(self._run([self.NEW], [self.OLD, self.NEW])[0], 0)

    def test_fails_when_the_store_only_has_another_microg(self):
        rc, err = self._run([self.NEW], [self.OLD])
        self.assertEqual(rc, 1)
        self.assertIn(self.NEW, err)

    def test_fails_when_the_apk_names_no_microg(self):
        rc, err = self._run([], [self.OLD, self.NEW])
        self.assertEqual(rc, 1)
        self.assertIn('SPOOFED_PACKAGE_SIGNATURE', err)


class TikTokUpstreamTest(unittest.TestCase):
    @staticmethod
    def page(*codes, base='https://sf16-sg.tiktokcdn.com/obj/eden-sg/x_y/z'):
        # The page escapes slashes inside its JSON.
        links = ','.join('{"apkLink":"%s"}' % f'{base}/mini-apk/{c}/TikTok-Lite.apk'.replace('/', '\\u002F')
                         for c in codes)
        return '<script>{"pageInfo":[' + links + ']}</script>'

    def test_newest_version_on_the_page_wins(self):
        meta = upstream.tiktok_check_meta(self.page(390521, 400425, 400423), revision=2)
        self.assertEqual(meta['version_name'], '40.4.25')
        self.assertEqual(meta['release_tag'], 'tiktok-40.4.25-r2')
        self.assertEqual(meta['out_filename'], 'TikTok_Lite_40.4.25-r2-jaecoo-patched.apk')
        self.assertEqual(meta['download_url'],
                         'https://sf16-sg.tiktokcdn.com/obj/eden-sg/x_y/z/mini-apk/400425/TikTok-Lite.apk')

    def test_page_without_links_or_with_foreign_links_fails(self):
        for html in ('<html></html>', self.page(410001, base='https://tiktokcdn.com.evil.example/a')):
            with self.assertRaises(ValueError):
                upstream.tiktok_check_meta(html, revision=1)

    def check(self, html, *args):
        with tempfile.TemporaryDirectory() as tmp:
            out = os.path.join(tmp, 'meta.json')
            with mock.patch.object(upstream, 'fetch_text', return_value=html):
                self.assertEqual(upstream.main(['check', '--app', 'tiktok', '--json-out', out, *args]), 0)
            with open(out, encoding='utf-8') as f:
                return json.load(f)['has_update']

    def test_check_builds_new_versions_and_revisions_only(self):
        rev = upstream.read_revision(upstream.TIKTOK_REVISION_FILE)
        html = self.page(400425)
        self.assertTrue(self.check(html))
        self.assertTrue(self.check(html, '--known-tag', f'tiktok-40.4.23-r{rev}'))
        self.assertTrue(self.check(html, '--known-tag', f'tiktok-40.4.25-r{rev + 1}'))
        self.assertFalse(self.check(html, '--known-tag', f'tiktok-40.4.25-r{rev}'))

    def test_check_never_goes_back_to_an_older_version(self):
        html = self.page(400425)
        self.assertFalse(self.check(html, '--known-tag', 'tiktok-41.0.1-r1'))
        self.assertTrue(self.check(html, '--known-tag', 'tiktok-41.0.1-r1', '--force'))

    def test_verify_dex_wants_the_components_and_the_names(self):
        service, provider = ('L' + c.replace('.', '/') + ';'
                             for c in (upstream.TIKTOK_EMBED_SERVICE, upstream.TIKTOK_START_PROVIDER))
        with tempfile.TemporaryDirectory() as tmp:
            apk = os.path.join(tmp, 'a.apk')
            _build_members_apk(apk, [service, provider], [], [service + '->LC:I'])
            self.assertEqual(upstream.verify_tiktok_dex(apk, ['LC']), [])
            self.assertEqual(len(upstream.verify_tiktok_dex(apk, ['LC', 'Z.0ZT'])), 1)
            _build_members_apk(apk, ['LOther;'], [], ['LOther;->LC:I'])
            problems = '; '.join(upstream.verify_tiktok_dex(apk, ['LC']))
            self.assertIn(service, problems)
            self.assertIn(provider, problems)

    def test_store_entry_is_added_once_from_the_template(self):
        template = os.path.join(HERE, 'store', 'tiktok-lite.json')
        with tempfile.TemporaryDirectory() as tmp:
            apps = os.path.join(tmp, 'apps.json')
            with open(apps, 'w', encoding='utf-8') as f:
                json.dump([{'id': 'waze', 'version': '1'}], f)
            for version in ('40.4.25.1', '41.0.1.1'):
                upstream.update_apps_json(apps, 'tiktok-lite', version, 'https://file.japp.cloud/t.apk', 1048576,
                                          'ab' * 32, template=template)
            with open(apps, encoding='utf-8') as f:
                waze, tiktok = json.load(f)
            self.assertEqual(waze, {'id': 'waze', 'version': '1'})
            self.assertEqual(tiktok['packageName'], upstream.TIKTOK_PACKAGE)
            self.assertEqual((tiktok['version'], tiktok['fileSize']), ('41.0.1.1', '1.00 MB'))
            with self.assertRaises(ValueError):
                upstream.update_apps_json(apps, 'other', '1', 'https://x/t.apk', 1, 'ab' * 32, template=template)


if __name__ == '__main__':
    unittest.main()
