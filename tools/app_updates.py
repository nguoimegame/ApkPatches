"""Check prebuilt store apps for new releases and update JaecooServer apps.json in place.

These apps are not patched by ApkPatches: the store links straight to the source's own download
URL. The script only refreshes `version`, `downloadUrl`, `fileSize` and `sha256` of each entry.

Sources:
  revanced-youtube        https://vanced.to/youtube-revanced
  revanced-youtube-music  https://vanced.to/revanced-youtube-music
  morphe-youtube-music    https://vanced.to/morphe-youtube-music
  litube                  https://github.com/HydeYYHH/Litube/releases (latest, app-release.apk)

vanced.to pages name the primary build in `data-dl=primary` links (with `data-dl-arch`) and in
JSON-LD; the APK itself is a GitHub release asset of vancedto/vanced.to, whose API gives the size
and SHA-256 digest. With --verify-download the APK is downloaded once, its SHA-256 is checked and
its manifest must declare the entry's packageName and a minSdkVersion the head unit can run.

  python -I -X utf8 tools/app_updates.py --apps-json ../JaecooServer/server/src/data/apps.json \
      --verify-download --summary-out summary.md --json-out result.json

Exit codes: 0 all good (updated or unchanged), 3 at least one app failed (others still written),
2 bad arguments or unreadable apps.json.
"""
import argparse
import json
import os
import re
import struct
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import patch_bundle as pb  # noqa: E402
import upstream  # noqa: E402

HEAD_UNIT_API = 30  # Jaecoo J7/J5 head units run Android 11
VANCED_BASE = 'https://vanced.to'
GITHUB_WEB = 'https://github.com'
GITHUB_API = 'https://api.github.com'
VANCED_REPO = 'vancedto/vanced.to'

# apps.json id -> source
SOURCES = {
    'revanced-youtube': {'kind': 'vanced', 'slug': 'youtube-revanced'},
    'revanced-youtube-music': {'kind': 'vanced', 'slug': 'revanced-youtube-music'},
    'morphe-youtube-music': {'kind': 'vanced', 'slug': 'morphe-youtube-music'},
    'litube': {'kind': 'github', 'repo': 'HydeYYHH/Litube', 'asset': 'app-release.apk'},
}

PREFERRED_ARCH = 'arm64-v8a'
_ATTR_RE = re.compile(r'([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*("([^"]*)"|\'([^\']*)\'|([^\s>]+))')
_A_TAG_RE = re.compile(r'<a\b([^>]*)>', re.IGNORECASE)
_LD_JSON_RE = re.compile(r'<script[^>]*type=["\']?application/ld\+json["\']?[^>]*>(.*?)</script>',
                         re.IGNORECASE | re.DOTALL)
_ARCH_TOKENS = ('armeabi', 'x86')


class SourceError(Exception):
    pass


# ---------------------------------------------------------------- HTTP


def _github_headers(url):
    headers = {'User-Agent': upstream.USER_AGENT, 'Accept': 'application/vnd.github+json'}
    token = os.environ.get('GITHUB_TOKEN') or os.environ.get('GH_TOKEN')
    host = urllib.parse.urlsplit(url).hostname or ''
    if token and host == 'api.github.com':
        headers['Authorization'] = 'Bearer ' + token
    return headers


def fetch_json(url, timeout=30):
    req = urllib.request.Request(url, headers=_github_headers(url))
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        code = e.code
        e.close()
        raise SourceError(f'GET {url} -> HTTP {code}')
    except (urllib.error.URLError, TimeoutError, OSError, ValueError) as e:
        raise SourceError(f'GET {url} failed: {e}')


# ---------------------------------------------------------------- vanced.to parsing (pure, tested)


def _attrs(tag_body):
    out = {}
    for m in _ATTR_RE.finditer(tag_body):
        val = next(v for v in (m.group(3), m.group(4), m.group(5)) if v is not None)
        out[m.group(1).lower()] = val.replace('&amp;', '&')
    return out


def _arch_of_name(name):
    low = name.lower()
    if 'arm64' in low:
        return PREFERRED_ARCH
    if any(t in low for t in _ARCH_TOKENS):
        return 'other'
    return ''  # universal / unknown


def parse_vanced_page(html):
    """Primary build of a vanced.to app page: {'version', 'url', 'arch'}.

    Prefers a `data-dl=primary` link for arm64-v8a (or with no arch), then JSON-LD downloadUrl.
    """
    candidates = []
    for m in _A_TAG_RE.finditer(html):
        a = _attrs(m.group(1))
        if a.get('data-dl') != 'primary' or not a.get('href', '').endswith('.apk'):
            continue
        arch = a.get('data-dl-arch', '') or _arch_of_name(a['href'])
        candidates.append({'version': a.get('data-dl-ver', '').strip(), 'url': a['href'], 'arch': arch})
    for c in candidates:
        if c['arch'] == PREFERRED_ARCH:
            return c
    for c in candidates:
        if c['arch'] == '':
            return c

    for m in _LD_JSON_RE.finditer(html):
        try:
            data = json.loads(m.group(1))
        except ValueError:
            continue
        for item in (data if isinstance(data, list) else [data]):
            if isinstance(item, dict) and str(item.get('downloadUrl', '')).endswith('.apk'):
                url = item['downloadUrl']
                if _arch_of_name(url) == 'other':
                    continue
                return {'version': str(item.get('softwareVersion', '')).strip(), 'url': url,
                        'arch': _arch_of_name(url)}
    if candidates:
        raise SourceError('only non-arm64 primary builds on page: ' + ', '.join(c['arch'] for c in candidates))
    raise SourceError('no primary APK download link found on page')


def split_release_url(url, github_web=GITHUB_WEB, repo=VANCED_REPO):
    """(tag, asset name) of https://github.com/<repo>/releases/download/<tag>/<name>.apk."""
    base = urllib.parse.urlsplit(github_web)
    u = urllib.parse.urlsplit(url)
    prefix = f'/{repo}/releases/download/'
    if (u.scheme, u.netloc) != (base.scheme, base.netloc) or not u.path.startswith(prefix) or u.query:
        raise SourceError(f'download URL is not a {repo} release asset: {url}')
    rest = urllib.parse.unquote(u.path[len(prefix):])
    parts = rest.split('/')
    if len(parts) != 2 or not parts[0] or not parts[1].endswith('.apk'):
        raise SourceError(f'unexpected release asset path: {url}')
    return parts[0], parts[1]


def _asset_info(asset):
    digest = str(asset.get('digest') or '')
    sha = digest[7:].lower() if digest.lower().startswith('sha256:') else ''
    if sha and not re.fullmatch(r'[0-9a-f]{64}', sha):
        sha = ''
    size = int(asset.get('size') or 0)
    if size <= 0:
        raise SourceError(f'asset {asset.get("name")!r} has no size')
    return size, sha


# ---------------------------------------------------------------- binary manifest (pure, tested)


def read_manifest_info(data):
    """{'package', 'versionName', 'minSdk'} from a binary AndroidManifest.xml (missing -> None)."""
    info = {'package': None, 'versionName': None, 'minSdk': None}
    if len(data) < 16:
        return info
    strings = pb._strings(data)
    xml_header_size = struct.unpack_from('<HHI', data, 0)[1]
    o = xml_header_size + struct.unpack_from('<I', data, xml_header_size + 4)[0]
    while o + 8 <= len(data):
        kind, hdr_size, size = struct.unpack_from('<HHI', data, o)
        if size < 8 or o + size > len(data):
            break
        if kind == 0x0102:  # RES_XML_START_ELEMENT_TYPE
            name = struct.unpack_from('<i', data, o + hdr_size + 4)[0]
            if 0 <= name < len(strings) and strings[name] == 'manifest':
                attr_start, attr_size, attr_count = struct.unpack_from('<HHH', data, o + hdr_size + 8)
                for k in range(attr_count):
                    a = o + hdr_size + attr_start + attr_size * k
                    if a + 20 > o + size:
                        break
                    attr_name, raw = struct.unpack_from('<ii', data, a + 4)
                    data_type = data[a + 15]
                    value = struct.unpack_from('<i', data, a + 16)[0]
                    key = strings[attr_name] if 0 <= attr_name < len(strings) else ''
                    idx = value if data_type == 0x03 else raw
                    if key in ('package', 'versionName') and 0 <= idx < len(strings):
                        info[key] = strings[idx]
                break
        o += size
    info['minSdk'] = pb.read_min_sdk(data)
    return info


def verify_apk(path, expected_package, max_min_sdk=HEAD_UNIT_API):
    with zipfile.ZipFile(path) as z:
        info = read_manifest_info(z.read('AndroidManifest.xml'))
    if info['package'] != expected_package:
        raise SourceError(f'APK package is {info["package"]!r}, apps.json expects {expected_package!r}')
    if info['minSdk'] is not None and info['minSdk'] > max_min_sdk:
        raise SourceError(f'APK minSdkVersion {info["minSdk"]} > head unit API {max_min_sdk}')
    return info


# ---------------------------------------------------------------- resolving a source


def resolve_vanced(slug, vanced_base=VANCED_BASE, github_web=GITHUB_WEB, github_api=GITHUB_API):
    page_url = f'{vanced_base.rstrip("/")}/{slug}'
    try:
        html = upstream.fetch_text(page_url)
    except RuntimeError as e:
        raise SourceError(str(e))
    build = parse_vanced_page(html)
    tag, name = split_release_url(build['url'], github_web)
    release = fetch_json(f'{github_api.rstrip("/")}/repos/{VANCED_REPO}/releases/tags/{urllib.parse.quote(tag)}')
    asset = next((a for a in release.get('assets', []) if a.get('name') == name), None)
    if asset is None:
        raise SourceError(f'asset {name} not found in {VANCED_REPO} release {tag}')
    size, sha = _asset_info(asset)
    version = build['version'] or _version_from_name(name)
    if not version:
        raise SourceError(f'no version for {name}')
    return {'version': version, 'downloadUrl': build['url'], 'sizeBytes': size, 'sha256': sha,
            'source': page_url}


# The Morphe patches version ends the name: `_p2.6.0` is a stable release, `_p2.6.0.13` is v2.6.0-dev.13.
_STABLE_YOUTUBE_RE = re.compile(r'vanced\.to_morphe_com\.google\.android\.youtube_arm64v8a_v(\d+(?:\.\d+)+)'
                                r'_cli[\d.]+_p(\d+)\.(\d+)\.(\d+)(?:_[0-9a-f]+)?\.apk')


# Patches 2.8.0 moved YouTube to MicroG 8 (package app.morphe.android.gms). The store and the other apps stay on
# MicroG RE 7.6.1 (app.revanced.android.gms), so take only builds from before that. Raise it with the store's MicroG.
YOUTUBE_PATCHES_BEFORE = (2, 8, 0)


def pick_stable_youtube(releases):
    """(version, asset) of the YouTube build with the newest stable Morphe patches below YOUTUBE_PATCHES_BEFORE;
    the latest upload on a tie."""
    best = None
    for release in releases:
        for asset in release.get('assets', []):
            m = _STABLE_YOUTUBE_RE.fullmatch(str(asset.get('name') or ''))
            if not m:
                continue
            patches = tuple(int(x) for x in m.groups()[1:])
            if patches >= YOUTUBE_PATCHES_BEFORE:
                continue
            key = (patches, str(asset.get('created_at') or ''))
            if best is None or key > best[0]:
                best = (key, m.group(1), asset)
    if best is None:
        raise SourceError(f'no YouTube build with stable Morphe patches below '
                          f'{".".join(map(str, YOUTUBE_PATCHES_BEFORE))} in {VANCED_REPO} releases')
    return best[1], best[2]


def resolve_vanced_stable_youtube(github_web=GITHUB_WEB, github_api=GITHUB_API):
    """The vanced.to page offers whatever was built last, nearly always a dev build, so this reads the releases
    (one a week) instead."""
    releases = fetch_json(f'{github_api.rstrip("/")}/repos/{VANCED_REPO}/releases?per_page=30')
    version, asset = pick_stable_youtube(releases)
    size, sha = _asset_info(asset)
    url = str(asset.get('browser_download_url') or '')
    tag, _ = split_release_url(url, github_web)
    return {'version': version, 'downloadUrl': url, 'sizeBytes': size, 'sha256': sha,
            'source': f'{github_web.rstrip("/")}/{VANCED_REPO}/releases/tag/{tag}'}


def _version_from_name(name):
    m = re.search(r'_v(\d+(?:\.\d+)+)', name)
    return m.group(1) if m else ''


def resolve_github(repo, asset_name=None, asset_re=None, github_web=GITHUB_WEB, github_api=GITHUB_API):
    release = fetch_json(f'{github_api.rstrip("/")}/repos/{repo}/releases/latest')
    tag = str(release.get('tag_name') or '').strip()
    if not tag:
        raise SourceError(f'{repo} latest release has no tag')
    assets = [a for a in release.get('assets', []) if str(a.get('name', '')).endswith('.apk')]
    if asset_re:
        matches = [a for a in assets if re.fullmatch(asset_re, str(a.get('name') or ''))]
        if not matches:
            raise SourceError(
                f'{repo} {tag} has no asset matching {asset_re} (APKs: {[a.get("name") for a in assets]})')
        if len(matches) > 1:
            raise SourceError(
                f'{repo} {tag} has multiple assets matching {asset_re}: {[a.get("name") for a in matches]}')
        asset = matches[0]
    else:
        asset = next((a for a in assets if a.get('name') == asset_name), None)
        if asset is None:
            raise SourceError(f'{repo} {tag} has no {asset_name} (APKs: {[a.get("name") for a in assets]})')
    size, sha = _asset_info(asset)
    url = asset.get('browser_download_url', '')
    split_release_url(url, github_web, repo)
    return {'version': re.sub(r'^[vV]', '', tag), 'downloadUrl': url, 'sizeBytes': size, 'sha256': sha,
            'source': f'https://github.com/{repo}/releases/tag/{tag}'}


def resolve(app_id, opts):
    src = SOURCES[app_id]
    if src['kind'] == 'vanced':
        return resolve_vanced(src['slug'], opts.vanced_base, opts.github_web, opts.github_api)
    return resolve_github(src['repo'], src.get('asset'), src.get('asset_re'), opts.github_web, opts.github_api)


# ---------------------------------------------------------------- apps.json


def format_size(size_bytes):
    return f'{size_bytes / 1048576:.2f} MB'


def is_current(entry, latest):
    return (entry.get('downloadUrl') == latest['downloadUrl']
            and str(entry.get('version', '')) == latest['version']
            and (not latest.get('sha256') or entry.get('sha256') == latest['sha256']))


def apply_update(entry, latest):
    entry['version'] = latest['version']
    entry['downloadUrl'] = latest['downloadUrl']
    entry['fileSize'] = format_size(latest['sizeBytes'])
    if latest.get('sha256'):
        entry['sha256'] = latest['sha256']


def write_apps_json(path, apps):
    tmp = path + '.tmp'
    with open(tmp, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(apps, f, ensure_ascii=False, indent=2)
        f.write('\n')
    os.replace(tmp, path)


def _download_and_verify(latest, package, max_min_sdk):
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, 'app.apk')
        try:
            sha, size, _ = upstream.download_apk([latest['downloadUrl']], path,
                                                 expected_sha256=latest.get('sha256') or None,
                                                 expected_size=latest['sizeBytes'])
        except RuntimeError as e:
            raise SourceError(str(e))
        info = verify_apk(path, package, max_min_sdk)
    latest['sha256'] = sha
    latest['sizeBytes'] = size
    if info['versionName'] and info['versionName'] != latest['version']:
        latest['sourceVersion'] = latest['version']
        latest['version'] = info['versionName']
    return info


def run(opts):
    try:
        with open(opts.apps_json, encoding='utf-8') as f:
            apps = json.load(f)
    except (OSError, ValueError) as e:
        print(f'Cannot read {opts.apps_json}: {e}', file=sys.stderr)
        return 2, []
    if not isinstance(apps, list):
        print(f'Expected a JSON array in {opts.apps_json}', file=sys.stderr)
        return 2, []

    by_id = {e.get('id'): e for e in apps if isinstance(e, dict)}
    results = []
    changed = False
    for app_id in opts.app or list(SOURCES):
        entry = by_id.get(app_id)
        res = {'id': app_id, 'status': '', 'old': None, 'new': None, 'message': ''}
        results.append(res)
        if entry is None:
            res['status'] = 'missing'
            res['message'] = 'no entry with this id in apps.json (add it by hand first)'
            continue
        res['old'] = {'version': entry.get('version'), 'downloadUrl': entry.get('downloadUrl')}
        try:
            latest = resolve(app_id, opts)
            if is_current(entry, latest):
                res['status'] = 'unchanged'
                res['new'] = latest
                continue
            if opts.verify_download or not latest.get('sha256'):
                if not entry.get('packageName'):
                    raise SourceError('apps.json entry has no packageName to verify against')
                _download_and_verify(latest, entry['packageName'], opts.max_min_sdk)
                if is_current(entry, latest):
                    res['status'] = 'unchanged'
                    res['new'] = latest
                    continue
            apply_update(entry, latest)
            changed = True
            res['status'] = 'updated'
            res['new'] = latest
        except SourceError as e:
            res['status'] = 'error'
            res['message'] = str(e)

    if changed and not opts.dry_run:
        write_apps_json(opts.apps_json, apps)
    rc = 3 if any(r['status'] == 'error' for r in results) else 0
    return rc, results


def summary_markdown(results):
    lines = ['| App | Trạng thái | Phiên bản | Ghi chú |', '| :--- | :--- | :--- | :--- |']
    for r in results:
        old_v = (r['old'] or {}).get('version') or '-'
        new_v = (r['new'] or {}).get('version') or '-'
        ver = f'{old_v} → {new_v}' if r['status'] == 'updated' else (new_v if r['new'] else old_v)
        note = r['message'] or (r['new'] or {}).get('downloadUrl', '')
        lines.append(f'| `{r["id"]}` | {r["status"]} | {ver} | {note} |')
    return '\n'.join(lines) + '\n'


def commit_message(results):
    parts = [f'{r["id"]} {r["new"]["version"]}' for r in results if r['status'] == 'updated']
    return 'chore(apps): update ' + ', '.join(parts) if parts else ''


def main(argv=None):
    if hasattr(sys.stdout, 'reconfigure'):
        try:
            sys.stdout.reconfigure(encoding='utf-8')
        except Exception:
            pass
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--apps-json', required=True, help='path to JaecooServer server/src/data/apps.json')
    ap.add_argument('--app', action='append', choices=sorted(SOURCES), help='only this app id (repeatable)')
    ap.add_argument('--verify-download', action='store_true',
                    help='download changed APKs and check SHA-256, packageName and minSdkVersion')
    ap.add_argument('--max-min-sdk', type=int, default=HEAD_UNIT_API)
    ap.add_argument('--dry-run', action='store_true', help='do not write apps.json')
    ap.add_argument('--json-out', help='write per-app results as JSON')
    ap.add_argument('--summary-out', help='write a Markdown summary table')
    ap.add_argument('--commit-message-out', help='write a commit message when something was updated')
    ap.add_argument('--vanced-base', default=VANCED_BASE, help=argparse.SUPPRESS)
    ap.add_argument('--github-web', default=GITHUB_WEB, help=argparse.SUPPRESS)
    ap.add_argument('--github-api', default=GITHUB_API, help=argparse.SUPPRESS)
    opts = ap.parse_args(argv)

    rc, results = run(opts)
    if opts.json_out:
        upstream._write_json(opts.json_out, {'results': results})
    if opts.summary_out:
        with open(opts.summary_out, 'w', encoding='utf-8', newline='\n') as f:
            f.write(summary_markdown(results))
    if opts.commit_message_out:
        with open(opts.commit_message_out, 'w', encoding='utf-8', newline='\n') as f:
            f.write(commit_message(results))
    for r in results:
        new_v = (r['new'] or {}).get('version', '')
        print(f'{r["id"]}: {r["status"]} {new_v} {r["message"]}'.rstrip())
    return rc


if __name__ == '__main__':
    sys.exit(main())
