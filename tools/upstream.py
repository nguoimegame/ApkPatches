"""Check upstream APK sources, download verified APKs, and verify patched bytecode in CI.

Currently supports WazeMod (`--app waze`, https://wazemod.io.vn/#download) with an extensible
provider layout so Vietmap, Google Maps, or ChatGPT sources can be added under `check`.

Subcommands:
  python -I -X utf8 tools/upstream.py check --app waze [--known-id <id>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py download --url <url> [--fallback-url <url>] --sha256 <hex> --out <apk>
  python -I -X utf8 tools/upstream.py verify-waze <patched.apk> [--expect-cert ad0c2d82]
"""
import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import dex as dex_mod  # noqa: E402
import patch_bundle as pb  # noqa: E402

WAZEMOD_PAGE_URL = 'https://wazemod.io.vn/'
WAZEMOD_DOWNLOAD_API = 'https://wazemod.io.vn/api/download/'
HEAD_UNIT_ANDROID = 11  # Jaecoo J7/J5 head units run Android 11 (API 30)
USER_AGENT = 'Mozilla/5.0 (compatible; ApkPatches-CI/1.0; +https://github.com/nguoimegame/ApkPatches)'
START_STATE_SHEET_PREFIX = 'com.waze.main_screen.StartStateSheet (StartStateSheet.kt:'

WAZE_EXPECTED_RESOURCE_IDS = (
    'navBarHovBar',
    'laneGuidanceView',
    'navBarContentContainer',
    'Speedometer',
    'mainReportButtonContainer',
    'animReportButtonContainer',
    'alerterFrame',
    'alertsContainer',
    'alerter',
    'mainContainer',
    'main_bar_content_container',
    'minimizedEtaBarLayout',
    'compactEtaBar',
    'pillViewContainer',
    'leftMenuButtonContainer',
    'rightMenuButtonContainer',
    'imgEndNavButton',
    'dragHandle',
)

_RSC_CHUNK_RE = re.compile(r'self\.__next_f\.push\(\[1,("(?:\\.|[^"\\])*")\]\)', re.DOTALL)


def _decode_rsc_stream(html):
    chunks = _RSC_CHUNK_RE.findall(html)
    if not chunks:
        return html
    parts = []
    for raw in chunks:
        try:
            parts.append(json.loads(raw))
        except ValueError:
            continue
    return ''.join(parts) if parts else html


def parse_wazemod_versions(html):
    """Extract the structured `versions` list from wazemod.io.vn Next.js RSC stream (or fallback)."""
    stream = _decode_rsc_stream(html)
    decoder = json.JSONDecoder()

    for m in re.finditer(r'"versions"\s*:\s*\[', stream):
        arr_start = m.end() - 1
        try:
            versions, _ = decoder.raw_decode(stream, arr_start)
        except ValueError:
            continue
        if isinstance(versions, list) and versions and isinstance(versions[0], dict) and 'builds' in versions[0]:
            return versions

    # Fallback: `featured` hero block in RSC stream if `versions` prop was renamed.
    feat_match = re.search(r'"featured"\s*:\s*\{', stream)
    if feat_match:
        try:
            feat, _ = decoder.raw_decode(stream, feat_match.end() - 1)
            if isinstance(feat, dict) and feat.get('id') and feat.get('versionName'):
                return [{
                    'id': feat['id'],
                    'versionName': feat['versionName'],
                    'slug': re.sub(r'[^a-z0-9]+', '-', feat['versionName'].lower()).strip('-'),
                    'title': feat.get('buildName') or feat['versionName'],
                    'builds': [{
                        'id': feat['id'],
                        'minAndroid': 10,
                        'buildName': feat.get('buildName') or feat['versionName'],
                        'status': 'stable',
                        'channel': 'stable',
                        'installType': 'overwrite',
                        'newest': True,
                        'androidAuto': True,
                    }],
                }]
        except ValueError:
            pass

    raise ValueError('Could not locate WazeMod versions metadata in page HTML')


def _sanitize_slug(text):
    return re.sub(r'[^a-z0-9._-]+', '-', (text or 'latest').lower()).strip('-') or 'latest'


def select_waze_build(versions, max_min_android=HEAD_UNIT_ANDROID, channel='stable'):
    """Pick the latest overwrite (com.waze) AA build compatible with the head unit's Android level."""
    for ver in versions:
        builds = ver.get('builds') or []
        candidates = []
        for b in builds:
            if b.get('installType') != 'overwrite':
                continue
            if channel and (b.get('channel') != channel or b.get('status') != channel):
                continue
            if not b.get('androidAuto', True):
                continue
            min_android = b.get('minAndroid') or 0
            if min_android > max_min_android:
                continue
            candidates.append(b)
        if not candidates:
            continue

        candidates.sort(
            key=lambda b: (1 if b.get('newest') else 0, b.get('minAndroid') or 0, b.get('releaseDate') or ''),
            reverse=True,
        )
        chosen = candidates[0]
        ver_name = str(ver.get('versionName') or 'latest').strip()
        slug = _sanitize_slug(ver.get('slug') or ver_name)
        build_id = str(chosen.get('id') or '').strip()
        short_id = re.sub(r'[^a-z0-9]+', '', build_id.lower())[:10] or 'latest'
        release_tag = f'waze-{slug}-{short_id}'
        safe_ver = re.sub(r'[^A-Za-z0-9._-]+', '_', ver_name)
        direct_url = chosen.get('downloadUrl') or chosen.get('mirrorUrl') or ''
        primary_url = (WAZEMOD_DOWNLOAD_API + build_id) if build_id else direct_url
        fallback_url = direct_url if direct_url and direct_url != primary_url else (chosen.get('mirrorUrl') or '')
        return {
            'app': 'waze',
            'version_name': ver_name,
            'version_slug': slug,
            'title': ver.get('title') or ver_name,
            'build_id': build_id,
            'build_name': chosen.get('buildName') or ver_name,
            'min_android': chosen.get('minAndroid'),
            'apk_size_bytes': chosen.get('apkSizeBytes') or 0,
            'sha256': (chosen.get('sha256') or '').lower(),
            'release_date': chosen.get('releaseDate') or ver.get('releaseDate') or '',
            'download_url': primary_url,
            'fallback_url': fallback_url,
            'release_tag': release_tag,
            'out_filename': f'Waze_Mod_{safe_ver}-jaecoo-patched.apk',
        }

    raise ValueError(f'No compatible WazeMod build found (channel={channel}, max_min_android={max_min_android})')


def fetch_text(url, timeout=30, retries=3):
    last_err = None
    for attempt in range(retries):
        req = urllib.request.Request(url, headers={
            'User-Agent': USER_AGENT,
            'Accept': 'text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8',
        })
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode('utf-8', 'replace')
        except (urllib.error.URLError, TimeoutError, OSError) as e:
            last_err = e
            if isinstance(e, urllib.error.HTTPError):
                code = e.code
                e.close()
                if 400 <= code < 500:
                    break
            if attempt + 1 < retries:
                time.sleep(1 + attempt)
    raise RuntimeError(f'Failed to fetch {url}: {last_err}')


def download_apk(urls, out_path, expected_sha256=None, expected_size=None, timeout=180):
    """Download an APK from the first working URL, verifying ZIP magic, size, and SHA-256 atomically."""
    clean_urls = list(dict.fromkeys(u for u in urls if u))
    if not clean_urls:
        raise ValueError('No download URL provided')
    norm_sha = (expected_sha256 or '').strip().lower()
    if norm_sha and not re.fullmatch(r'[0-9a-f]{64}', norm_sha):
        raise ValueError(f'Invalid expected SHA-256 digest: {expected_sha256!r}')

    out_dir = os.path.dirname(os.path.abspath(out_path))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    part_path = out_path + '.part'
    errors = []

    for url in clean_urls:
        try:
            req = urllib.request.Request(url, headers={'User-Agent': USER_AGENT})
            digest = hashlib.sha256()
            total = 0
            magic = b''
            with urllib.request.urlopen(req, timeout=timeout) as resp, open(part_path, 'wb') as out_f:
                while True:
                    chunk = resp.read(256 * 1024)
                    if not chunk:
                        break
                    if len(magic) < 4:
                        magic += chunk[:4 - len(magic)]
                        if len(magic) == 4 and magic != b'PK\x03\x04':
                            raise RuntimeError(f'response is not a ZIP/APK archive (magic={magic!r})')
                    digest.update(chunk)
                    out_f.write(chunk)
                    total += len(chunk)

            if total < 4 or magic != b'PK\x03\x04':
                raise RuntimeError(f'downloaded payload too small ({total} bytes)')
            if expected_size and expected_size > 0 and total != expected_size:
                raise RuntimeError(f'size mismatch: got {total} bytes, expected {expected_size}')
            actual_sha = digest.hexdigest()
            if norm_sha and actual_sha != norm_sha:
                raise RuntimeError(f'SHA-256 mismatch: got {actual_sha}, expected {norm_sha}')

            os.replace(part_path, out_path)
            return actual_sha, total, url
        except Exception as e:
            if isinstance(e, urllib.error.HTTPError):
                e.close()
            if os.path.exists(part_path):
                os.remove(part_path)
            errors.append(f'{url}: {e}')

    raise RuntimeError('All download URLs failed: ' + '; '.join(errors))


def _find_string_indices_with_prefix(dex, prefix):
    """Binary-search sorted DEX string_ids for all strings starting with `prefix`."""
    target = dex_mod._utf16_key(prefix)
    lo, hi = 0, dex.str_n
    while lo < hi:
        mid = (lo + hi) // 2
        if dex_mod._utf16_key(dex.s(mid)) < target:
            lo = mid + 1
        else:
            hi = mid
    hits = set()
    i = lo
    while i < dex.str_n:
        val = dex.s(i)
        if not val.startswith(prefix):
            break
        hits.add(i)
        i += 1
    return hits


def _method_calls_in_code(dex, code_off):
    called = []
    for _, op, fmt, u in dex.insns(code_off):
        if fmt in ('35c', '3rc') and 0x6E <= op <= 0x78:
            called.append(dex.meth(u[1]))
    return called


def verify_waze_dex(apk_path):
    """Inspect all classes*.dex inside `apk_path` and confirm all three Waze patches are active."""
    dex_names = []
    found_auto = False
    auto_ok = False
    found_oncreate = False
    oncreate_calls = set()
    found_sheet = False
    sheet_calls = set()

    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex_names.append(name)
            d = dex_mod.Dex(zf.read(name))

            for mi, code in dex_mod.find_method(
                d, 'Landroidx/car/app/utils/CommonUtils;->isAutomotiveOS(Landroid/content/Context;)Z'
            ):
                found_auto = True
                dumped = [line.split(': ', 1)[1] for line in d.dump(code)]
                if len(dumped) >= 2 and dumped[0] == 'const/4 v0, 0' and dumped[1].startswith('return v0'):
                    auto_ok = True

            for mi, code in dex_mod.find_method(d, 'Lcom/waze/mobile/WazeMobileApplication;->onCreate()V'):
                found_oncreate = True
                oncreate_calls.update(_method_calls_in_code(d, code))

            prefix_ids = _find_string_indices_with_prefix(d, START_STATE_SHEET_PREFIX)
            if prefix_ids:
                for mi, code in d.methods():
                    uses_marker = False
                    for _, op, _, u in d.insns(code):
                        if (op == 0x1A and u[1] in prefix_ids) or (
                            op == 0x1B and (u[1] | (u[2] << 16)) in prefix_ids
                        ):
                            uses_marker = True
                            break
                    if uses_marker:
                        found_sheet = True
                        sheet_calls.update(_method_calls_in_code(d, code))

    problems = []
    if not dex_names:
        return ['no classes*.dex found in APK']
    if not found_auto:
        problems.append('missing method CommonUtils;->isAutomotiveOS(Context)Z')
    elif not auto_ok:
        problems.append('CommonUtils;->isAutomotiveOS does not return false (const/4 v0, 0; return v0)')

    if not found_oncreate:
        problems.append('missing method WazeMobileApplication;->onCreate()V')
    else:
        for req in (
            'Lapp/jaecoo/extension/cluster/ClusterChrome;->install(',
            'Lapp/jaecoo/extension/cluster/ClusterChrome;->setIds(',
            'Lapp/jaecoo/extension/cluster/ClusterChrome;->setTags(',
        ):
            if not any(c.startswith(req) for c in oncreate_calls):
                problems.append(f'WazeMobileApplication.onCreate missing call to {req}')

    if not found_sheet:
        problems.append('missing StartStateSheet composable method')
    elif not any(
        c.startswith('Lapp/jaecoo/extension/cluster/ClusterChrome;->isOnSecondaryDisplay(')
        and c.endswith(')Z')
        for c in sheet_calls
    ):
        problems.append(
            'StartStateSheet missing guard call to ClusterChrome;->isOnSecondaryDisplay(...)Z'
        )

    return problems


def _write_github_output(path, mapping):
    if not path:
        return
    with open(path, 'a', encoding='utf-8', newline='\n') as f:
        for k, v in mapping.items():
            val = 'true' if v is True else ('false' if v is False else str(v if v is not None else ''))
            if '\n' in val or '\r' in val:
                raise ValueError(f'Single-line GitHub output required for {k}')
            f.write(f'{k}={val}\n')


def _write_json(path, data):
    if not path:
        return
    out_dir = os.path.dirname(os.path.abspath(path))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write('\n')


def _cmd_check(args):
    if args.app != 'waze':
        print(f'Unsupported --app {args.app!r}', file=sys.stderr)
        return 2
    html = fetch_text(args.page_url)
    versions = parse_wazemod_versions(html)
    meta = select_waze_build(versions, max_min_android=args.max_min_android, channel=args.channel)
    known_ids = {x.strip() for x in (args.known_id or []) if x and x.strip()}
    known_tags = {x.strip() for x in (args.known_tag or []) if x and x.strip()}
    already_seen = (meta['build_id'] in known_ids) or (meta['release_tag'] in known_tags)
    meta['has_update'] = bool(args.force or not already_seen)

    _write_json(args.json_out, meta)
    _write_github_output(args.github_output, meta)
    print(json.dumps(meta, ensure_ascii=False))
    return 0


def _cmd_download(args):
    try:
        sha, size, used_url = download_apk(
            urls=[args.url, args.fallback_url],
            out_path=args.out,
            expected_sha256=args.sha256,
            expected_size=args.size,
        )
    except Exception as e:
        print(f'Download failed: {e}', file=sys.stderr)
        return 3
    print(f'downloaded {args.out}: {size} bytes, sha256 {sha} (from {used_url})')
    return 0


def _file_sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        while True:
            chunk = f.read(256 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def _cmd_verify_waze(args):
    if not os.path.isfile(args.apk):
        print(f'Missing APK: {args.apk}', file=sys.stderr)
        return 2
    problems = verify_waze_dex(args.apk)
    report = {
        'apk': args.apk,
        'patched_sha256': _file_sha256(args.apk),
        'dex_ok': not problems,
        'problems': list(problems),
    }

    if not args.dex_only:
        tools, java = pb._build_tools(), pb._java()
        aapt2 = pb._exe(tools, 'aapt2')
        signer = os.path.join(tools, 'lib', 'apksigner.jar')
        certs = pb._run([java, '-jar', signer, 'verify', '--print-certs', args.apk], 'apksigner verify')
        digest_m = re.search(r'certificate SHA-256 digest: ([0-9a-f]+)', certs)
        cert_sha = digest_m.group(1) if digest_m else ''
        badging = pb._run([aapt2, 'dump', 'badging', args.apk], 'aapt2 badging')
        pkg_m = re.search(
            r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'",
            badging,
        )
        pkg, ver_code, ver_name = pkg_m.groups() if pkg_m else ('', '', '')
        if pkg != 'com.waze':
            problems.append(f'unexpected package name {pkg!r} (expected com.waze)')
        if args.expect_cert and not pb.cert_matches(cert_sha, args.expect_cert):
            problems.append(f'certificate SHA-256 {cert_sha} does not match expected prefix {args.expect_cert}')

        res_dump = pb._run([aapt2, 'dump', 'resources', args.apk], 'aapt2 dump resources')
        present_ids = {
            name.split('/', 1)[1]
            for name in pb.parse_resource_dump(res_dump).values()
            if name.startswith('id/')
        }
        missing_ids = [rid for rid in WAZE_EXPECTED_RESOURCE_IDS if rid not in present_ids]
        matched_count = len(WAZE_EXPECTED_RESOURCE_IDS) - len(missing_ids)
        if matched_count == 0:
            problems.append('zero expected Waze cluster view IDs found in APK resources')

        report.update({
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'cert_sha256': cert_sha,
            'matched_id_count': matched_count,
            'total_expected_ids': len(WAZE_EXPECTED_RESOURCE_IDS),
            'missing_ids': ','.join(missing_ids),
            'problems': problems,
        })
        _write_github_output(args.github_output, {
            'patched_sha256': report['patched_sha256'],
            'patched_size_bytes': os.path.getsize(args.apk),
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'cert_sha256': cert_sha,
            'matched_id_count': matched_count,
            'total_expected_ids': len(WAZE_EXPECTED_RESOURCE_IDS),
            'missing_ids': ','.join(missing_ids),
        })

    _write_json(args.json_out, report)
    if problems:
        for p in problems:
            print(f'VERIFY ERROR: {p}', file=sys.stderr)
        return 5
    print(json.dumps(report, ensure_ascii=False))
    return 0


def update_apps_json(apps_path, app_id, version, download_url, size_bytes, sha256):
    """Update a single app entry inside JaecooServer/server/src/data/apps.json atomically."""
    if size_bytes <= 0:
        raise ValueError(f'size_bytes must be positive, got {size_bytes}')
    norm_sha = (sha256 or '').strip().lower()
    if not re.fullmatch(r'[0-9a-f]{64}', norm_sha):
        raise ValueError(f'Invalid SHA-256 digest: {sha256!r}')

    with open(apps_path, encoding='utf-8') as f:
        apps = json.load(f)
    if not isinstance(apps, list):
        raise ValueError(f'Expected JSON array in {apps_path}')

    target = None
    for entry in apps:
        if isinstance(entry, dict) and entry.get('id') == app_id:
            target = entry
            break
    if target is None:
        raise ValueError(f'App id {app_id!r} not found in {apps_path}')

    target['version'] = str(version).strip()
    target['downloadUrl'] = str(download_url).strip()
    target['fileSize'] = f'{size_bytes / 1048576:.2f} MB'
    target['sha256'] = norm_sha

    tmp_path = apps_path + '.tmp'
    with open(tmp_path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(apps, f, ensure_ascii=False, indent=2)
        f.write('\n')
    os.replace(tmp_path, apps_path)
    return target


def _cmd_update_apps_json(args):
    try:
        updated = update_apps_json(
            apps_path=args.file,
            app_id=args.app_id,
            version=args.version,
            download_url=args.download_url,
            size_bytes=args.size_bytes,
            sha256=args.sha256,
        )
    except Exception as e:
        print(f'Failed to update apps.json: {e}', file=sys.stderr)
        return 2
    print(json.dumps({
        'id': updated['id'],
        'version': updated['version'],
        'downloadUrl': updated['downloadUrl'],
        'fileSize': updated['fileSize'],
        'sha256': updated['sha256'],
    }, ensure_ascii=False))
    return 0


def main(argv=None):
    if hasattr(sys.stdout, 'reconfigure'):
        try:
            sys.stdout.reconfigure(encoding='utf-8')
        except Exception:
            pass

    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    sub = ap.add_subparsers(dest='cmd', required=True)

    p_check = sub.add_parser('check', help='check upstream page for a newer APK release')
    p_check.add_argument('--app', default='waze', choices=['waze'])
    p_check.add_argument('--page-url', default=WAZEMOD_PAGE_URL)
    p_check.add_argument('--channel', default='stable')
    p_check.add_argument('--max-min-android', type=int, default=HEAD_UNIT_ANDROID)
    p_check.add_argument('--known-id', action='append', default=[], help='already-built upstream build ID')
    p_check.add_argument('--known-tag', action='append', default=[], help='already-published GitHub release tag')
    p_check.add_argument('--force', action='store_true', help='force has_update=true even when already built')
    p_check.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_check.add_argument('--json-out', help='write metadata JSON to file')

    p_dl = sub.add_parser('download', help='download and SHA-256-verify an upstream APK')
    p_dl.add_argument('--url', required=True, help='primary download URL')
    p_dl.add_argument('--fallback-url', default='', help='optional mirror/direct URL')
    p_dl.add_argument('--sha256', default='', help='expected 64-hex SHA-256 digest')
    p_dl.add_argument('--size', type=int, default=0, help='expected file size in bytes')
    p_dl.add_argument('--out', required=True, help='destination APK path')

    p_vw = sub.add_parser('verify-waze', help='verify bytecode and resources of a patched Waze APK')
    p_vw.add_argument('apk', help='patched Waze APK path')
    p_vw.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vw.add_argument('--dex-only', action='store_true', help='skip aapt2/apksigner checks')
    p_vw.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vw.add_argument('--json-out', help='write verification report JSON to file')

    p_ua = sub.add_parser('update-apps-json', help='update an app entry in JaecooServer apps.json')
    p_ua.add_argument('--file', required=True, help='path to server/src/data/apps.json')
    p_ua.add_argument('--app-id', required=True, help='app id entry to update (e.g. waze)')
    p_ua.add_argument('--version', required=True, help='APK versionName (e.g. 5.24.5.0)')
    p_ua.add_argument('--download-url', required=True, help='public R2 download URL')
    p_ua.add_argument('--size-bytes', type=int, required=True, help='APK file size in bytes')
    p_ua.add_argument('--sha256', required=True, help='64-hex SHA-256 of patched APK')

    args = ap.parse_args(argv)
    if args.cmd == 'check':
        return _cmd_check(args)
    if args.cmd == 'download':
        return _cmd_download(args)
    if args.cmd == 'verify-waze':
        return _cmd_verify_waze(args)
    if args.cmd == 'update-apps-json':
        return _cmd_update_apps_json(args)
    return 2


if __name__ == '__main__':
    sys.exit(main())
