"""Check upstream APK sources, download verified APKs, and verify patched bytecode in CI.

Supports:
  - WazeMod (`--app waze`, https://wazemod.io.vn/#download)
  - ChatGPT (`--app chatgpt`, APKPure XAPK redirect endpoint)
  - Google Maps (`--app gmaps`, APKPure APK redirect endpoint)
  - VIETMAP LIVE (`--app vietmap`, APKPure XAPK redirect endpoint)
  - YouTube Morphe (`--app youtube`, vanced.to `morphe-youtube`, an APK already patched by Morphe)
  - TikTok Lite (`--app tiktok`, the links on TikTok's own https://www.tiktok.com/miniapk/download page)

Subcommands:
  python -I -X utf8 tools/upstream.py check --app waze [--known-id <id>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py check --app chatgpt [--known-tag <tag>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py check --app gmaps [--known-tag <tag>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py check --app vietmap [--known-tag <tag>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py check --app youtube [--known-tag <tag>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py check --app tiktok [--known-tag <tag>] [--github-output <file>]
  python -I -X utf8 tools/upstream.py download --url <url> [--fallback-url <url>] --sha256 <hex> --out <apk>
  python -I -X utf8 tools/upstream.py verify-waze <patched.apk> [--expect-cert ad0c2d82]
  python -I -X utf8 tools/upstream.py verify-chatgpt <patched.xapk> [--expect-cert ad891c27]
  python -I -X utf8 tools/upstream.py verify-gmaps <patched.apk> [--expect-cert 69c93cdd]
  python -I -X utf8 tools/upstream.py verify-vietmap <patched.apk> [--expect-cert 7a11cf3d]
  python -I -X utf8 tools/upstream.py verify-youtube <patched.apk> [--expect-cert ad0c2d82]
  python -I -X utf8 tools/upstream.py verify-store-microg <original.apk> --apps-json <apps.json>
  python -I -X utf8 tools/upstream.py verify-tiktok-upstream <original.apk> --version 40.4.25
  python -I -X utf8 tools/upstream.py verify-tiktok <patched.apk> --version 40.4.25 [--expect-cert ad0c2d82]
"""
import argparse
import base64
import hashlib
import json
import os
import re
import shutil
import ssl
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import dex as dex_mod  # noqa: E402
import patch_bundle as pb  # noqa: E402

WAZEMOD_PAGE_URL = 'https://wazemod.io.vn/'
WAZEMOD_DOWNLOAD_API = 'https://wazemod.io.vn/api/download/'
APKPURE_CHATGPT_DOWNLOAD_URL = 'https://d.apkpure.com/b/XAPK/com.openai.chatgpt?version=latest'
CHATGPT_PACKAGE = 'com.openai.chatgpt'
CHATGPT_EXPECTED_MIN_SDK = 30
APKPURE_GMAPS_DOWNLOAD_URL = 'https://d.apkpure.com/b/APK/com.google.android.apps.maps?version=latest'
GMAPS_UPSTREAM_PACKAGE = 'com.google.android.apps.maps'
GMAPS_PATCHED_PACKAGE = 'app.morphe.android.apps.maps'
GMAPS_EXPECTED_MIN_SDK = 30
GMAPS_APPLICATION_CTOR = 'Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;-><init>()V'
GMAPS_DENSITY_WRAP_CALL = 'Lapp/jaecoo/extension/cluster/DensityOverride;->wrap(Landroid/content/Context;)Landroid/content/Context;'
GMAPS_EXPECTED_RESOURCE_IDS = (
    'search_omnibox_container',
    'layers_fab_button',
    'footer_container',
)
APKPURE_VIETMAP_DOWNLOAD_URL = 'https://d.apkpure.com/b/XAPK/vn.vietmap.live?version=latest'
VIETMAP_PACKAGE = 'vn.vietmap.live'
VIETMAP_EXPECTED_MIN_SDK = 30
VIETMAP_MAIN_ACTIVITY_METHOD_PREFIX = 'Lvn/vietmap/live/MainActivity;->onMethodCall('
VIETMAP_TAP_CALL = 'Lcom/example/jaecooapp/vietmaptap/VietmapTap;->onCall(Landroid/content/Context;Ljava/lang/Object;)V'
VIETMAP_CAR_APP_BINDER_PREFIX = 'Landroidx/car/app/CarAppBinder;->'
VIETMAP_PROJECTION_GATE_CALL = 'Lapp/jaecoo/extension/cluster/ProjectionGate;->allowedHost(Ljava/lang/Object;)Z'
VIETMAP_QUERIES_PACKAGE = 'com.example.jaecooapp'
YOUTUBE_PACKAGE = 'app.morphe.android.youtube'
YOUTUBE_EXPECTED_MIN_SDK = 30
_YT_EXT = 'Lapp/jaecoo/extension/youtube/'
_YT_CAST = 'Lapp/morphe/extension/youtube/cast/'
_YT_STREAM = _YT_CAST + 'CastStreams$Stream;'
# Our extension classes (the "YouTube embed player" and "YouTube hdpi" patches) and the Morphe
# classes that MorpheStreams.java reaches by reflection; a new YouTube Morphe build that renames
# any of these would leave the JLauncher card unable to play.
YOUTUBE_REQUIRED_CLASSES = (
    _YT_EXT + 'YouTubeEmbedService;',
    _YT_EXT + 'AccountPickActivity;',
    _YT_EXT + 'DensityProvider;',
    'Lapp/morphe/extension/shared/Utils;',
    _YT_CAST + 'CastStreams;',
    _YT_STREAM,
)
# 'Lclass;->name(params)' (any return type)
YOUTUBE_REQUIRED_METHODS = (
    'Lapp/morphe/extension/shared/Utils;->isContextSet()',
    'Lapp/morphe/extension/shared/Utils;->setContext(Landroid/content/Context;)',
    _YT_CAST + 'CastStreams;->fetch(Ljava/lang/String;)',
    _YT_CAST + 'CastStreams;->progressiveAudio()',
    _YT_CAST + 'CastStreams;->progressiveVideo(I)',
    _YT_STREAM + '->isVideo()',
    _YT_STREAM + '->isMp4()',
    _YT_STREAM + '->isH264()',
)
# 'Lclass;->name:' (any type)
YOUTUBE_REQUIRED_FIELDS = (
    _YT_CAST + 'CastStreams;->userAgent:',
    _YT_CAST + 'CastStreams;->title:',
    _YT_CAST + 'CastStreams;->streams:',
    _YT_STREAM + '->url:',
    _YT_STREAM + '->contentLength:',
    _YT_STREAM + '->height:',
    _YT_STREAM + '->fps:',
    # the download clients MorpheStreams falls back to when the primary stream is refused (403)
    'Lapp/morphe/extension/shared/patches/BaseInAppDownloadsPatch;->DOWNLOAD_CLIENTS:',
)
TIKTOK_PAGE_URL = 'https://www.tiktok.com/miniapk/download'
TIKTOK_PACKAGE = 'com.zhiliaoapp.musically.go'
TIKTOK_EXPECTED_MIN_SDK = 29
# TikTok's own signing certificate: the page gives no checksum, so this is what proves a download is genuine.
TIKTOK_UPSTREAM_CERT = 'd7811ec4166fea6cc720ba66699dc84b584ac9e6986613a76d4e43d8cbe32b27'
TIKTOK_EMBED_SERVICE = 'app.jaecoo.extension.tiktok.TikTokEmbedService'
# Gives TikTok's own screen the audio focus.
TIKTOK_START_PROVIDER = 'app.jaecoo.extension.tiktok.StartProvider'
# The page only lists the APKs for a phone browser.
TIKTOK_PAGE_USER_AGENT = 'Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'
_TIKTOK_LINK_RE = re.compile(r'https://[a-z0-9.-]+\.tiktokcdn\.com/[A-Za-z0-9_./-]*/mini-apk/(\d{6})/TikTok-Lite\.apk')
VIBRATOR_CALL_PREFIX = 'Landroid/os/Vibrator;->'
SAFE_VIBRATOR_CLASS = 'Lapp/jaecoo/extension/chatgpt/SafeVibrator;'
SAFE_VIBRATOR_CALL_PREFIX = 'Lapp/jaecoo/extension/chatgpt/SafeVibrator;->'
EXTENSION_CLASS_PREFIX = 'Lapp/jaecoo/extension/'
HEAD_UNIT_ANDROID = 11  # Jaecoo J7/J5 head units run Android 11 (API 30)
USER_AGENT = 'Mozilla/5.0 (compatible; ApkPatches-CI/1.0; +https://github.com/nguoimegame/ApkPatches)'
APKPURE_USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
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


WAZE_REVISION_FILE = os.path.join(HERE, '..', 'patches', 'src', 'main', 'resources', 'app', 'jaecoo', 'patches',
                                  'waze', 'revision.txt')


def read_revision(path):
    """Our build number on top of one upstream version."""
    with open(path, encoding='utf-8') as f:
        text = f.read().strip()
    if not text.isdigit() or int(text) <= 0:
        raise ValueError(f'{path} must hold a positive number, got {text!r}')
    return int(text)


def select_waze_build(versions, max_min_android=HEAD_UNIT_ANDROID, channel='stable', revision=None):
    """Pick the latest overwrite (com.waze) AA build compatible with the head unit's Android level.

    The tag and file carry the patch revision: a rebuild of the same WazeMod gets a new R2 object, so the store's
    main branch keeps serving the APK its sha256 names.
    """
    rev = read_revision(WAZE_REVISION_FILE) if revision is None else int(revision)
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
        release_tag = f'waze-{slug}-{short_id}-r{rev}'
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
            'out_filename': f'Waze_Mod_{safe_ver}-r{rev}-jaecoo-patched.apk',
        }

    raise ValueError(f'No compatible WazeMod build found (channel={channel}, max_min_android={max_min_android})')


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def fetch_redirect_location(url, timeout=30, retries=3, user_agent=APKPURE_USER_AGENT):
    """Issue a non-following request and return the HTTP 3xx Location header."""
    opener = urllib.request.build_opener(_NoRedirectHandler())
    last_err = None
    for attempt in range(retries):
        req = urllib.request.Request(url, method='HEAD', headers={
            'User-Agent': user_agent,
            'Accept': '*/*',
        })
        try:
            with opener.open(req, timeout=timeout) as resp:
                loc = resp.headers.get('Location')
                if loc:
                    return loc
                last_err = RuntimeError(f'Expected 3xx redirect, got HTTP {resp.status}')
        except urllib.error.HTTPError as e:
            loc = e.headers.get('Location') if e.headers else None
            code = e.code
            e.close()
            if code in (301, 302, 303, 307, 308) and loc:
                return loc
            last_err = RuntimeError(f'HTTP {code} from {url}')
            if 400 <= code < 500:
                break
        except (urllib.error.URLError, TimeoutError, OSError) as e:
            last_err = e
        if attempt + 1 < retries:
            time.sleep(1 + attempt)
    raise RuntimeError(f'Failed to resolve redirect for {url}: {last_err}')


def _decode_apkpure_path_token(path):
    seg = path.rstrip('/').rsplit('/', 1)[-1]
    if not seg:
        return ''
    padded = seg + '=' * (-len(seg) % 4)
    try:
        return base64.urlsafe_b64decode(padded.encode('ascii')).decode('utf-8', 'strict')
    except Exception:
        return ''


def parse_apkpure_redirect(
    location_url,
    package_name=CHATGPT_PACKAGE,
    source_url=APKPURE_CHATGPT_DOWNLOAD_URL,
    app=None,
):
    """Parse APKPure's 302 Location URL (ChatGPT, Google Maps, or VIETMAP LIVE) into normalized upstream metadata."""
    parsed = urllib.parse.urlparse(location_url)
    qs = urllib.parse.parse_qs(parsed.query)
    pkg = (qs.get('package_name') or [''])[0].strip()
    if pkg and pkg != package_name:
        raise ValueError(f'APKPure redirect package {pkg!r} does not match expected {package_name!r}')

    filename = (qs.get('filename') or [''])[0].strip()
    ver_m = re.search(r'_([0-9]+(?:\.[0-9]+)+)_APKPure\.(?:x?apk)$', filename, re.IGNORECASE)
    if not ver_m:
        ver_m = re.search(r'_([0-9]+(?:\.[0-9]+)+)(?:_|\.)', filename)
    if not ver_m:
        raise ValueError(f'Could not extract version from APKPure filename {filename!r}')
    ver_name = ver_m.group(1)

    size_raw = (qs.get('full_size') or ['0'])[0].strip()
    apk_size_bytes = int(size_raw) if size_raw.isdigit() else 0

    decoded_token = _decode_apkpure_path_token(parsed.path)
    version_code = ''
    file_hash = ''
    tok_m = re.fullmatch(re.escape(package_name) + r'_(\d+)_([0-9a-fA-F]+)', decoded_token)
    if tok_m:
        version_code, file_hash = tok_m.group(1), tok_m.group(2).lower()

    build_id = f'{version_code}-{file_hash}' if (version_code and file_hash) else (version_code or ver_name)
    slug = _sanitize_slug(ver_name)
    safe_ver = re.sub(r'[^A-Za-z0-9._-]+', '_', ver_name)

    if app:
        app_id = app
    elif package_name == GMAPS_UPSTREAM_PACKAGE:
        app_id = 'gmaps'
    elif package_name == VIETMAP_PACKAGE:
        app_id = 'vietmap'
    else:
        app_id = 'chatgpt'

    if app_id == 'gmaps':
        title = f'Google Maps {ver_name}'
        release_tag = f'gmaps-{slug}-{version_code}' if version_code else f'gmaps-{slug}'
        out_filename = f'GoogleMaps_{safe_ver}-jaecoo-patched.apk'
        default_build_name = f'Google Maps {ver_name}'
    elif app_id == 'vietmap':
        title = f'VIETMAP LIVE {ver_name}'
        release_tag = f'vietmap-{slug}-{version_code}' if version_code else f'vietmap-{slug}'
        out_filename = f'VIETMAP_LIVE_{safe_ver}-jaecoo-patched.apk'
        default_build_name = f'VIETMAP LIVE {ver_name}'
    else:
        title = f'ChatGPT {ver_name}'
        release_tag = f'chatgpt-{slug}-{version_code}' if version_code else f'chatgpt-{slug}'
        out_filename = f'ChatGPT_{safe_ver}-jaecoo-patched.xapk'
        default_build_name = f'ChatGPT {ver_name}'

    return {
        'app': app_id,
        'package_name': package_name,
        'version_name': ver_name,
        'version_code': version_code,
        'version_slug': slug,
        'title': title,
        'build_id': build_id,
        'build_name': filename or default_build_name,
        'apk_size_bytes': apk_size_bytes,
        'sha256': '',
        'download_url': location_url,
        'fallback_url': source_url,
        'release_tag': release_tag,
        'out_filename': out_filename,
    }


def fetch_text(url, timeout=30, retries=3, user_agent=USER_AGENT):
    last_err = None
    for attempt in range(retries):
        req = urllib.request.Request(url, headers={
            'User-Agent': user_agent,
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


def _download_with_curl(url, part_path, ua, timeout):
    curl = shutil.which('curl.exe') or shutil.which('curl')
    if not curl:
        raise RuntimeError('curl not found')
    cmd = [
        curl, '-fsSL', '--retry', '3', '--connect-timeout', '30',
        '--max-time', str(timeout), '-A', ua, '-o', part_path, url,
    ]
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f'curl exited {res.returncode}: {(res.stderr or res.stdout).strip()}')
    digest = hashlib.sha256()
    total = 0
    magic = b''
    with open(part_path, 'rb') as f:
        while True:
            chunk = f.read(256 * 1024)
            if not chunk:
                break
            if len(magic) < 4:
                magic += chunk[:4 - len(magic)]
            digest.update(chunk)
            total += len(chunk)
    return digest.hexdigest(), total, magic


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
            host = (urllib.parse.urlparse(url).hostname or '').lower()
            ua = APKPURE_USER_AGENT if (host.endswith('apkpure.com') or host.endswith('winudf.com')) else USER_AGENT
            req = urllib.request.Request(url, headers={'User-Agent': ua})
            try:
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
                actual_sha = digest.hexdigest()
            except urllib.error.URLError as e:
                if isinstance(getattr(e, 'reason', None), ssl.SSLCertVerificationError):
                    actual_sha, total, magic = _download_with_curl(url, part_path, ua, timeout)
                else:
                    raise

            if total < 4 or magic != b'PK\x03\x04':
                raise RuntimeError(f'downloaded payload is not a ZIP/APK archive (size={total}, magic={magic!r})')
            if expected_size and expected_size > 0 and total != expected_size:
                raise RuntimeError(f'size mismatch: got {total} bytes, expected {expected_size}')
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


def verify_chatgpt_dex(apk_path):
    """Inspect classes*.dex in a patched ChatGPT base APK for SafeVibrator rewrites."""
    dex_names = []
    found_safe_vibrator = False
    rewritten_calls = 0
    unpatched_callers = []

    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex_names.append(name)
            d = dex_mod.Dex(zf.read(name))
            for mi, code in d.methods():
                caller = d.meth(mi)
                cls = caller.split('->', 1)[0]
                if cls == SAFE_VIBRATOR_CLASS:
                    found_safe_vibrator = True
                if cls.startswith(EXTENSION_CLASS_PREFIX):
                    continue
                for callee in _method_calls_in_code(d, code):
                    if callee.startswith(VIBRATOR_CALL_PREFIX):
                        unpatched_callers.append(f'{caller} -> {callee}')
                    elif callee.startswith(SAFE_VIBRATOR_CALL_PREFIX):
                        rewritten_calls += 1

    problems = []
    if not dex_names:
        return ['no classes*.dex found in base APK'], 0
    if not found_safe_vibrator:
        problems.append(f'missing {SAFE_VIBRATOR_CLASS} extension class')
    if rewritten_calls == 0:
        problems.append(f'zero calls to {SAFE_VIBRATOR_CALL_PREFIX} found')
    if unpatched_callers:
        sample = ', '.join(unpatched_callers[:5])
        problems.append(
            f'{len(unpatched_callers)} unpatched Vibrator call(s) outside extension: {sample}'
        )
    return problems, rewritten_calls


def verify_gmaps_dex(apk_path):
    """Inspect classes*.dex inside a patched Google Maps APK for ClusterChrome & DensityOverride hooks."""
    dex_names = []
    found_ctor = False
    ctor_calls = set()
    found_density_wrap = False

    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex_names.append(name)
            d = dex_mod.Dex(zf.read(name))
            for _, code in dex_mod.find_method(d, GMAPS_APPLICATION_CTOR):
                found_ctor = True
                ctor_calls.update(_method_calls_in_code(d, code))
            if not found_density_wrap:
                for mi, code in d.methods():
                    if d.meth(mi).endswith('->attachBaseContext(Landroid/content/Context;)V'):
                        if GMAPS_DENSITY_WRAP_CALL in _method_calls_in_code(d, code):
                            found_density_wrap = True
                            break

    problems = []
    if not dex_names:
        return ['no classes*.dex found in APK']
    if not found_ctor:
        problems.append(f'missing method {GMAPS_APPLICATION_CTOR}')
    else:
        for req in (
            'Lapp/jaecoo/extension/cluster/ClusterChrome;->install(',
            'Lapp/jaecoo/extension/cluster/ClusterChrome;->setIds(',
        ):
            if not any(c.startswith(req) for c in ctor_calls):
                problems.append(f'GoogleMapsApplication.<init> missing call to {req}')
    if not found_density_wrap:
        problems.append(f'attachBaseContext missing call to {GMAPS_DENSITY_WRAP_CALL}')
    return problems


def verify_vietmap_dex(apk_path):
    """Inspect classes*.dex inside a patched VIETMAP LIVE APK for VietmapTap and CarAppHost hooks."""
    dex_names = []
    found_on_method_call = False
    found_tap_call = False
    found_car_app_binder = False
    found_projection_gate = False

    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex_names.append(name)
            d = dex_mod.Dex(zf.read(name))
            for mi, code in d.methods():
                sig = d.meth(mi)
                if sig.startswith(VIETMAP_MAIN_ACTIVITY_METHOD_PREFIX) and sig.endswith(')V'):
                    found_on_method_call = True
                    if VIETMAP_TAP_CALL in _method_calls_in_code(d, code):
                        found_tap_call = True
                elif sig.startswith(VIETMAP_CAR_APP_BINDER_PREFIX):
                    found_car_app_binder = True
                    if VIETMAP_PROJECTION_GATE_CALL in _method_calls_in_code(d, code):
                        found_projection_gate = True

    problems = []
    if not dex_names:
        return ['no classes*.dex found in APK']
    if not found_on_method_call:
        problems.append(f'missing method {VIETMAP_MAIN_ACTIVITY_METHOD_PREFIX}...)V')
    elif not found_tap_call:
        problems.append(f'MainActivity.onMethodCall missing call to {VIETMAP_TAP_CALL}')
    if not found_car_app_binder:
        problems.append(f'missing class methods for {VIETMAP_CAR_APP_BINDER_PREFIX}')
    elif not found_projection_gate:
        problems.append(f'CarAppBinder missing call to {VIETMAP_PROJECTION_GATE_CALL}')
    return problems


def verify_youtube_dex(apk_path):
    """Confirm a patched YouTube Morphe APK holds our extension and the Morphe members we reflect on."""
    classes, methods, fields = set(), set(), set()
    dex_count = 0
    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex_count += 1
            d = dex_mod.Dex(zf.read(name))
            for ci in range(d.cls_n):
                classes.add(d.t(struct.unpack_from('<I', d.b, d.cls_off + 32 * ci)[0]))
            for mi in range(d.meth_n):
                sig = d.meth(mi)
                methods.add(sig[:sig.rindex(')') + 1])
            for fi in range(d.field_n):
                sig = d.field(fi)
                fields.add(sig[:sig.index(':') + 1])
    if not dex_count:
        return ['no classes*.dex found in APK']
    problems = [f'missing class {c}' for c in YOUTUBE_REQUIRED_CLASSES if c not in classes]
    problems += [f'missing method {m}' for m in YOUTUBE_REQUIRED_METHODS if m not in methods]
    problems += [f'missing field {f}' for f in YOUTUBE_REQUIRED_FIELDS if f not in fields]
    return problems


MICROG_SPOOF_META = '.SPOOFED_PACKAGE_SIGNATURE'


def microg_packages(apk_path):
    """MicroG packages an APK signs in through, from the `<microg>.SPOOFED_PACKAGE_SIGNATURE` meta-data.

    `<queries>` cannot tell: builds for MicroG 8 also list the old package, to warn about it.
    """
    with zipfile.ZipFile(apk_path) as zf:
        strings = pb._strings(zf.read('AndroidManifest.xml'))
    return sorted({s[:-len(MICROG_SPOOF_META)] for s in strings if s.endswith(MICROG_SPOOF_META)})


def store_microg_problems(apk_path, apps_path):
    """Why cars could not run this APK with the MicroG the store offers (empty when they can)."""
    needed = microg_packages(apk_path)
    if not needed:
        return [f'no *{MICROG_SPOOF_META} meta-data in AndroidManifest.xml: cannot tell which MicroG it needs']
    with open(apps_path, encoding='utf-8') as f:
        offered = {entry.get('packageName') for entry in json.load(f)}
    return [f'APK needs MicroG {p}, which is not in the store' for p in needed if p not in offered]


def _cmd_verify_store_microg(args):
    problems = store_microg_problems(args.apk, args.apps_json)
    for problem in problems:
        print(f'::error::{problem}', file=sys.stderr)
    if problems:
        return 1
    print(f'MicroG in the store: {", ".join(microg_packages(args.apk))}')
    return 0


YOUTUBE_REVISION_FILE = os.path.join(HERE, '..', 'patches', 'src', 'main', 'resources', 'app', 'jaecoo', 'patches',
                                     'youtube', 'revision.txt')


def youtube_revision(path=YOUTUBE_REVISION_FILE):
    """Our build number on top of the vanced.to version (the patch appends it to versionName)."""
    return read_revision(path)


def youtube_check_meta(resolved, revision=None):
    """`check` metadata for the vanced.to YouTube Morphe build `app_updates.resolve_vanced_stable_youtube` returned.

    The tag and file carry the patch revision too: raising it rebuilds the same upstream APK under a new name (no
    force_rebuild, no R2 object overwritten under a cached URL).
    """
    rev = youtube_revision() if revision is None else int(revision)
    version = str(resolved['version']).strip()
    sha = str(resolved.get('sha256') or '').strip().lower()
    slug = _sanitize_slug(version)
    url = str(resolved['downloadUrl'])
    # vanced.to republishes one YouTube version with newer Morphe patches; the digest tells them apart.
    build = f'{slug}-{sha[:8]}' if sha else slug
    safe_version = re.sub(r'[^A-Za-z0-9._-]+', '_', version)
    return {
        'app': 'youtube',
        'package_name': YOUTUBE_PACKAGE,
        'version_name': version,
        'version_slug': slug,
        'title': f'YouTube Morphe {version}',
        'build_id': sha[:12] if sha else version,
        'build_name': urllib.parse.unquote(url.rsplit('/', 1)[-1]),
        'download_url': url,
        'fallback_url': '',
        'sha256': sha,
        'apk_size_bytes': int(resolved.get('sizeBytes') or 0),
        'revision': rev,
        'release_tag': f'youtube-{build}-r{rev}',
        'out_filename': f"YouTube_{safe_version}{'-' + sha[:8] if sha else ''}-r{rev}-jaecoo-patched.apk",
        'source': str(resolved.get('source') or ''),
    }


TIKTOK_REVISION_FILE = os.path.join(HERE, '..', 'patches', 'src', 'main', 'resources', 'app', 'jaecoo', 'patches',
                                    'tiktok', 'revision.txt')


def tiktok_version(code):
    """TikTok Lite's versionName for a versionCode: 400425 -> 40.4.25."""
    return f'{code // 10000}.{code // 100 % 100}.{code % 100}'


def tiktok_code_of_tag(tag):
    """The versionCode a `tiktok-<version>-r<revision>` release was built from, or None."""
    m = re.fullmatch(r'tiktok-(\d+)\.(\d+)\.(\d+)-r\d+', tag)
    return int(m[1]) * 10000 + int(m[2]) * 100 + int(m[3]) if m else None


def tiktok_check_meta(html, revision=None):
    """`check` metadata for the newest TikTok Lite the download page links to (it lists a few versions)."""
    links = {int(m[1]): m[0] for m in _TIKTOK_LINK_RE.finditer(html.replace('\\u002F', '/'))}
    if not links:
        raise ValueError('The TikTok Lite page lists no APK: it changed, or it is not served to this country')
    code = max(links)
    version = tiktok_version(code)
    rev = read_revision(TIKTOK_REVISION_FILE) if revision is None else int(revision)
    return {
        'app': 'tiktok',
        'package_name': TIKTOK_PACKAGE,
        'version_name': version,
        'version_code': code,
        'version_slug': version,
        'title': f'TikTok Lite {version}',
        'build_id': str(code),
        'build_name': f'TikTok-Lite.apk ({code})',
        'download_url': links[code],
        'fallback_url': '',
        'sha256': '',
        'apk_size_bytes': 0,
        'revision': rev,
        'release_tag': f'tiktok-{version}-r{rev}',
        'out_filename': f'TikTok_Lite_{version}-r{rev}-jaecoo-patched.apk',
    }


def verify_tiktok_dex(apk_path, names):
    """Confirm a patched TikTok Lite holds our components and was built with the obfuscated [names] of its version."""
    wanted = ['L' + c.replace('.', '/') + ';' for c in (TIKTOK_EMBED_SERVICE, TIKTOK_START_PROVIDER)]
    with zipfile.ZipFile(apk_path) as zf:
        dexes = [dex_mod.Dex(zf.read(n)) for n in sorted(zf.namelist()) if re.fullmatch(r'classes\d*\.dex', n)]
    if not dexes:
        return ['no classes*.dex found in APK']
    classes = {d.t(struct.unpack_from('<I', d.b, d.cls_off + 32 * ci)[0]) for d in dexes for ci in range(d.cls_n)}
    problems = [f'missing class {c}' for c in wanted if c not in classes]
    return problems + [f'the extension was built without the name {n}' for n in names
                       if all(d.find_string(n) is None for d in dexes)]


def read_tiktok_names(path):
    """(version, names) from the TikTokNames.java that tools/tiktok_names.py wrote."""
    with open(path, encoding='utf-8') as f:
        found = dict(re.findall(r'static final String (\w+) = "([^"]+)";', f.read()))
    version = found.pop('VERSION', '')
    if not version or not found:
        raise ValueError(f'{path} holds no TikTok names')
    return version, sorted(found.values())


def _apk_identity(apk):
    """(package, versionCode, versionName, certificate SHA-256) of a signed APK."""
    tools = pb._build_tools()
    signer = os.path.join(tools, 'lib', 'apksigner.jar')
    certs = pb._run([pb._java(), '-jar', signer, 'verify', '--print-certs', apk], 'apksigner verify')
    digest_m = re.search(r'certificate SHA-256 digest: ([0-9a-f]+)', certs)
    badging = pb._run([pb._exe(tools, 'aapt2'), 'dump', 'badging', apk], 'aapt2 badging')
    pkg_m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", badging)
    return (*(pkg_m.groups() if pkg_m else ('', '', '')), digest_m.group(1) if digest_m else '')


def _cmd_verify_tiktok_upstream(args):
    pkg, code, version, cert = _apk_identity(args.apk)
    problems = []
    if pkg != TIKTOK_PACKAGE:
        problems.append(f'unexpected package {pkg!r}')
    if version != args.version:
        problems.append(f'version is {version!r} ({code}), the page said {args.version!r}')
    if cert != TIKTOK_UPSTREAM_CERT:
        problems.append(f'not signed by TikTok: certificate {cert or "missing"}')
    for p in problems:
        print(f'VERIFY ERROR: {p}', file=sys.stderr)
    if not problems:
        print(f'{pkg} {version} ({code}), signed by TikTok')
    return 5 if problems else 0


def _cmd_verify_tiktok(args):
    import tiktok_names
    names_version, names = read_tiktok_names(args.names or tiktok_names.NAMES_JAVA)
    problems = verify_tiktok_dex(args.apk, names)
    if names_version != args.version:
        problems.append(f'TikTokNames.java is for {names_version}, not {args.version}')
    pkg, code, version, cert = _apk_identity(args.apk)
    expected_version = f'{args.version}.{read_revision(TIKTOK_REVISION_FILE)}'
    if pkg != TIKTOK_PACKAGE:
        problems.append(f'unexpected package {pkg!r}')
    if version != expected_version:
        problems.append(f'versionName is {version!r}, expected {expected_version!r}')
    if args.expect_cert and not pb.cert_matches(cert, args.expect_cert):
        problems.append(f'certificate SHA-256 {cert} does not match expected prefix {args.expect_cert}')
    min_sdk = pb.read_min_sdk(pb._manifest_of(args.apk))
    if min_sdk is None or min_sdk > TIKTOK_EXPECTED_MIN_SDK:
        problems.append(f'minSdkVersion is {min_sdk} (expected <= {TIKTOK_EXPECTED_MIN_SDK})')
    tree = pb._run([pb._exe(pb._build_tools(), 'aapt2'), 'dump', 'xmltree', args.apk, '--file', 'AndroidManifest.xml'],
                   'aapt2 xmltree AndroidManifest.xml')
    problems += [f'AndroidManifest.xml does not declare {c}' for c in (TIKTOK_EMBED_SERVICE, TIKTOK_START_PROVIDER)
                 if f'{c}"' not in tree]
    report = {
        'patched_sha256': _file_sha256(args.apk),
        'patched_size_bytes': os.path.getsize(args.apk),
        'apk_package': pkg,
        'apk_version_code': code,
        'apk_version_name': version,
        'min_sdk': min_sdk if min_sdk is not None else '',
        'cert_sha256': cert,
    }
    _write_github_output(args.github_output, report)
    _write_json(args.json_out, dict(report, names=names, problems=problems))
    for p in problems:
        print(f'VERIFY ERROR: {p}', file=sys.stderr)
    if not problems:
        print(json.dumps(report))
    return 5 if problems else 0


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
    if args.app == 'waze':
        page_url = args.page_url or WAZEMOD_PAGE_URL
        html = fetch_text(page_url)
        versions = parse_wazemod_versions(html)
        meta = select_waze_build(versions, max_min_android=args.max_min_android, channel=args.channel)
    elif args.app == 'chatgpt':
        source_url = args.page_url or APKPURE_CHATGPT_DOWNLOAD_URL
        loc = fetch_redirect_location(source_url)
        meta = parse_apkpure_redirect(loc, package_name=CHATGPT_PACKAGE, source_url=source_url, app='chatgpt')
    elif args.app == 'gmaps':
        source_url = args.page_url or APKPURE_GMAPS_DOWNLOAD_URL
        loc = fetch_redirect_location(source_url)
        meta = parse_apkpure_redirect(loc, package_name=GMAPS_UPSTREAM_PACKAGE, source_url=source_url, app='gmaps')
    elif args.app == 'vietmap':
        source_url = args.page_url or APKPURE_VIETMAP_DOWNLOAD_URL
        loc = fetch_redirect_location(source_url)
        meta = parse_apkpure_redirect(loc, package_name=VIETMAP_PACKAGE, source_url=source_url, app='vietmap')
    elif args.app == 'youtube':
        import app_updates  # imports this module, so only on demand
        if args.page_url:
            resolved = app_updates.resolve_vanced_stable_youtube(github_api=args.page_url)
        else:
            resolved = app_updates.resolve_vanced_stable_youtube()
        meta = youtube_check_meta(resolved)
    elif args.app == 'tiktok':
        meta = tiktok_check_meta(fetch_text(args.page_url or TIKTOK_PAGE_URL, user_agent=TIKTOK_PAGE_USER_AGENT))
    else:
        print(f'Unsupported --app {args.app!r}', file=sys.stderr)
        return 2
    known_ids = {x.strip() for x in (args.known_id or []) if x and x.strip()}
    known_tags = {x.strip() for x in (args.known_tag or []) if x and x.strip()}
    already_seen = (meta['build_id'] in known_ids) or (meta['release_tag'] in known_tags)
    if args.app == 'tiktok':
        # The page is an experiment that shows different versions over time: never put an older one in the store.
        built = [c for c in map(tiktok_code_of_tag, known_tags) if c is not None]
        already_seen = already_seen or meta['version_code'] < max(built, default=0)
    meta['has_update'] = bool(args.force or not already_seen)

    _write_json(args.json_out, meta)
    _write_github_output(args.github_output, meta)
    print(json.dumps(meta, ensure_ascii=False))
    return 0


def _fetch_github_release_tags(repo, token, prefix):
    if not repo or not token:
        return []
    req = urllib.request.Request(
        f'https://api.github.com/repos/{repo}/releases?per_page=100',
        headers={
            'Authorization': f'Bearer {token}',
            'Accept': 'application/vnd.github+json',
            'User-Agent': USER_AGENT,
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            releases = json.load(resp)
    except Exception:
        return []
    return [
        str(rel.get('tag_name') or '')
        for rel in releases
        if isinstance(rel, dict) and str(rel.get('tag_name') or '').startswith(prefix)
    ]


def _cmd_ci_check_chatgpt(args):
    """Cross-platform check + download step for self-hosted Windows/Linux runners."""
    repo = os.environ.get('GITHUB_REPOSITORY', '').strip()
    token = os.environ.get('GH_TOKEN', '').strip()
    force = os.environ.get('FORCE_REBUILD', '').strip().lower() == 'true' or args.force
    runner_temp = os.environ.get('RUNNER_TEMP') or tempfile.gettempdir()
    gh_output = os.environ.get('GITHUB_OUTPUT', '').strip() or args.github_output
    gh_summary = os.environ.get('GITHUB_STEP_SUMMARY', '').strip()

    known_tags = set(_fetch_github_release_tags(repo, token, 'chatgpt-'))
    source_url = args.page_url or APKPURE_CHATGPT_DOWNLOAD_URL
    loc = fetch_redirect_location(source_url)
    meta = parse_apkpure_redirect(loc, package_name=CHATGPT_PACKAGE, source_url=source_url)
    meta['has_update'] = bool(force or meta['release_tag'] not in known_tags)

    upstream_sha = ''
    upstream_artifact = ''
    if meta['has_update']:
        out_xapk = os.path.join(runner_temp, 'chatgpt-upstream.xapk')
        upstream_sha, size, used_url = download_apk(
            urls=[meta['download_url'], meta['fallback_url']],
            out_path=out_xapk,
            expected_size=meta['apk_size_bytes'],
        )
        upstream_artifact = f"chatgpt-upstream-{meta['version_slug']}-{meta['version_code']}"
        print(f'downloaded {out_xapk}: {size} bytes, sha256 {upstream_sha} (from {used_url})')

    meta['upstream_sha256'] = upstream_sha
    meta['upstream_artifact'] = upstream_artifact

    _write_json(os.path.join(runner_temp, 'chatgpt-upstream.json'), meta)
    _write_github_output(gh_output, meta)
    if gh_summary:
        status = (
            'Phát hiện bản cần build — đã tải XAPK gốc trên self-hosted runner và chuyển sang GitHub Actions để vá.'
            if meta['has_update']
            else 'Đã có bản vá tương ứng trên GitHub Releases — bỏ qua build.'
        )
        with open(gh_summary, 'a', encoding='utf-8', newline='\n') as f:
            f.write('### Kiểm tra phiên bản ChatGPT (APKPure `com.openai.chatgpt`)\n')
            f.write(
                f"- **Bản mới nhất:** `{meta['version_name']}` "
                f"(`versionCode={meta['version_code']}`, `{meta['build_name']}`)\n"
            )
            f.write(f"- **Build ID:** `{meta['build_id']}`\n")
            f.write(f"- **Release tag đích:** `{meta['release_tag']}`\n")
            f.write(f'- **Trạng thái:** {status}\n')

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


def _cmd_verify_chatgpt(args):
    if not os.path.isfile(args.xapk):
        print(f'Missing XAPK: {args.xapk}', file=sys.stderr)
        return 2
    work = tempfile.mkdtemp(prefix='verify_chatgpt_')
    try:
        problems = []
        with zipfile.ZipFile(args.xapk) as zf:
            names = zf.namelist()
            if 'manifest.json' not in names:
                problems.append('missing manifest.json in XAPK')
                meta = {}
            else:
                meta = json.loads(zf.read('manifest.json').decode('utf-8'))
                if meta.get('package_name') != CHATGPT_PACKAGE:
                    problems.append(
                        f"unexpected manifest.json package_name {meta.get('package_name')!r}"
                    )
                min_sdk_str = str(meta.get('min_sdk_version') or '')
                if not min_sdk_str.isdigit() or int(min_sdk_str) > CHATGPT_EXPECTED_MIN_SDK:
                    problems.append(
                        f'manifest.json min_sdk_version is {min_sdk_str!r} (expected <= {CHATGPT_EXPECTED_MIN_SDK})'
                    )
            apks = sorted(n for n in names if n.endswith('.apk') and '/' not in n)
            base_name = pb.find_base(apks, CHATGPT_PACKAGE)
            for n in apks:
                zf.extract(n, work)

        base_path = os.path.join(work, base_name)
        dex_problems, rewritten_calls = verify_chatgpt_dex(base_path)
        problems.extend(dex_problems)

        patched_sha = _file_sha256(args.xapk)
        patched_size = os.path.getsize(args.xapk)
        report = {
            'xapk': args.xapk,
            'patched_sha256': patched_sha,
            'patched_size_bytes': patched_size,
            'apk_count': len(apks),
            'rewritten_vibrator_calls': rewritten_calls,
            'dex_ok': not dex_problems,
            'problems': list(problems),
        }

        if not args.dex_only:
            tools, java = pb._build_tools(), pb._java()
            aapt2 = pb._exe(tools, 'aapt2')
            signer = os.path.join(tools, 'lib', 'apksigner.jar')

            seen_certs = set()
            seen_pkg_codes = set()
            ver_name = ''
            ver_code = ''
            base_min_sdk = None

            for n in apks:
                apk_path = os.path.join(work, n)
                certs = pb._run([java, '-jar', signer, 'verify', '--print-certs', apk_path], f'apksigner {n}')
                digest_m = re.search(r'certificate SHA-256 digest: ([0-9a-f]+)', certs)
                cert_sha = digest_m.group(1) if digest_m else ''
                seen_certs.add(cert_sha)
                if args.expect_cert and not pb.cert_matches(cert_sha, args.expect_cert):
                    problems.append(
                        f'{n}: certificate SHA-256 {cert_sha} does not match expected prefix {args.expect_cert}'
                    )

                badging = pb._run([aapt2, 'dump', 'badging', apk_path], f'aapt2 badging {n}')
                pkg_m = re.search(
                    r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'",
                    badging,
                )
                pkg, code, vname = pkg_m.groups() if pkg_m else ('', '', '')
                seen_pkg_codes.add((pkg, code))
                if n == base_name:
                    ver_name = vname
                    ver_code = code

                apk_min_sdk = pb.read_min_sdk(pb._manifest_of(apk_path))
                if n == base_name:
                    base_min_sdk = apk_min_sdk
                if apk_min_sdk is not None and apk_min_sdk > CHATGPT_EXPECTED_MIN_SDK:
                    problems.append(
                        f'{n}: minSdkVersion is {apk_min_sdk} (expected <= {CHATGPT_EXPECTED_MIN_SDK})'
                    )

            if len(seen_certs) != 1 or '' in seen_certs:
                problems.append(f'inconsistent certificates across APKs: {sorted(seen_certs)}')
            if len(seen_pkg_codes) != 1:
                problems.append(f'inconsistent package/versionCode across APKs: {sorted(seen_pkg_codes)}')
            else:
                pkg, code = next(iter(seen_pkg_codes))
                if pkg != CHATGPT_PACKAGE:
                    problems.append(f'unexpected package name {pkg!r} (expected {CHATGPT_PACKAGE})')

            cert_sha = next(iter(seen_certs)) if len(seen_certs) == 1 else ''
            report.update({
                'apk_package': CHATGPT_PACKAGE,
                'apk_version_code': ver_code,
                'apk_version_name': ver_name,
                'min_sdk': base_min_sdk,
                'cert_sha256': cert_sha,
                'problems': problems,
            })
            _write_github_output(args.github_output, {
                'patched_sha256': patched_sha,
                'patched_size_bytes': patched_size,
                'apk_package': CHATGPT_PACKAGE,
                'apk_version_code': ver_code,
                'apk_version_name': ver_name,
                'min_sdk': base_min_sdk if base_min_sdk is not None else '',
                'cert_sha256': cert_sha,
                'apk_count': len(apks),
                'rewritten_vibrator_calls': rewritten_calls,
            })

        _write_json(args.json_out, report)
        if problems:
            for p in problems:
                print(f'VERIFY ERROR: {p}', file=sys.stderr)
            return 5
        print(json.dumps(report, ensure_ascii=False))
        return 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


def _cmd_verify_gmaps(args):
    if not os.path.isfile(args.apk):
        print(f'Missing APK: {args.apk}', file=sys.stderr)
        return 2
    problems = verify_gmaps_dex(args.apk)
    patched_sha = _file_sha256(args.apk)
    patched_size = os.path.getsize(args.apk)
    report = {
        'apk': args.apk,
        'patched_sha256': patched_sha,
        'patched_size_bytes': patched_size,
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
        if pkg != GMAPS_PATCHED_PACKAGE:
            problems.append(f'unexpected package name {pkg!r} (expected {GMAPS_PATCHED_PACKAGE})')
        if args.expect_cert and not pb.cert_matches(cert_sha, args.expect_cert):
            problems.append(f'certificate SHA-256 {cert_sha} does not match expected prefix {args.expect_cert}')

        apk_min_sdk = pb.read_min_sdk(pb._manifest_of(args.apk))
        if apk_min_sdk is not None and apk_min_sdk > GMAPS_EXPECTED_MIN_SDK:
            problems.append(
                f'minSdkVersion is {apk_min_sdk} (expected <= {GMAPS_EXPECTED_MIN_SDK})'
            )

        manifest_tree = pb._run(
            [aapt2, 'dump', 'xmltree', args.apk, '--file', 'AndroidManifest.xml'],
            'aapt2 xmltree AndroidManifest.xml',
        )
        if 'android:sharedUserId(' in manifest_tree:
            problems.append('AndroidManifest.xml still declares android:sharedUserId')
        gwp_m = re.search(r'android:gwpAsanMode\([^)]+\)=(\d+)', manifest_tree)
        if not gwp_m or gwp_m.group(1) != '0':
            problems.append(
                f'AndroidManifest.xml android:gwpAsanMode is {gwp_m.group(1) if gwp_m else "missing"} (expected 0/never)'
            )

        res_dump = pb._run([aapt2, 'dump', 'resources', args.apk], 'aapt2 dump resources')
        present_ids = {
            name.split('/', 1)[1]
            for name in pb.parse_resource_dump(res_dump).values()
            if name.startswith('id/')
        }
        missing_ids = [rid for rid in GMAPS_EXPECTED_RESOURCE_IDS if rid not in present_ids]
        matched_count = len(GMAPS_EXPECTED_RESOURCE_IDS) - len(missing_ids)
        if matched_count == 0:
            problems.append('zero expected Google Maps cluster view IDs found in APK resources')

        report.update({
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk,
            'cert_sha256': cert_sha,
            'matched_id_count': matched_count,
            'total_expected_ids': len(GMAPS_EXPECTED_RESOURCE_IDS),
            'missing_ids': ','.join(missing_ids),
            'problems': problems,
        })
        _write_github_output(args.github_output, {
            'patched_sha256': patched_sha,
            'patched_size_bytes': patched_size,
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk if apk_min_sdk is not None else '',
            'cert_sha256': cert_sha,
            'matched_id_count': matched_count,
            'total_expected_ids': len(GMAPS_EXPECTED_RESOURCE_IDS),
            'missing_ids': ','.join(missing_ids),
        })

    _write_json(args.json_out, report)
    if problems:
        for p in problems:
            print(f'VERIFY ERROR: {p}', file=sys.stderr)
        return 5
    print(json.dumps(report, ensure_ascii=False))
    return 0


def _cmd_verify_vietmap(args):
    if not os.path.isfile(args.apk):
        print(f'Missing APK: {args.apk}', file=sys.stderr)
        return 2
    problems = verify_vietmap_dex(args.apk)
    patched_sha = _file_sha256(args.apk)
    patched_size = os.path.getsize(args.apk)
    report = {
        'apk': args.apk,
        'patched_sha256': patched_sha,
        'patched_size_bytes': patched_size,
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
        if pkg != VIETMAP_PACKAGE:
            problems.append(f'unexpected package name {pkg!r} (expected {VIETMAP_PACKAGE})')
        if args.expect_cert and not pb.cert_matches(cert_sha, args.expect_cert):
            problems.append(f'certificate SHA-256 {cert_sha} does not match expected prefix {args.expect_cert}')

        apk_min_sdk = pb.read_min_sdk(pb._manifest_of(args.apk))
        if apk_min_sdk is not None and apk_min_sdk > VIETMAP_EXPECTED_MIN_SDK:
            problems.append(
                f'minSdkVersion is {apk_min_sdk} (expected <= {VIETMAP_EXPECTED_MIN_SDK})'
            )

        manifest_tree = pb._run(
            [aapt2, 'dump', 'xmltree', args.apk, '--file', 'AndroidManifest.xml'],
            'aapt2 xmltree AndroidManifest.xml',
        )
        if not re.search(
            r'android:name\([^)]+\)="' + re.escape(VIETMAP_QUERIES_PACKAGE) + r'"',
            manifest_tree,
        ):
            problems.append(
                f'AndroidManifest.xml missing <queries> package {VIETMAP_QUERIES_PACKAGE}'
            )

        report.update({
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk,
            'cert_sha256': cert_sha,
            'problems': problems,
        })
        _write_github_output(args.github_output, {
            'patched_sha256': patched_sha,
            'patched_size_bytes': patched_size,
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk if apk_min_sdk is not None else '',
            'cert_sha256': cert_sha,
        })

    _write_json(args.json_out, report)
    if problems:
        for p in problems:
            print(f'VERIFY ERROR: {p}', file=sys.stderr)
        return 5
    print(json.dumps(report, ensure_ascii=False))
    return 0


def _cmd_verify_youtube(args):
    if not os.path.isfile(args.apk):
        print(f'Missing APK: {args.apk}', file=sys.stderr)
        return 2
    problems = verify_youtube_dex(args.apk)
    patched_sha = _file_sha256(args.apk)
    patched_size = os.path.getsize(args.apk)
    report = {
        'apk': args.apk,
        'patched_sha256': patched_sha,
        'patched_size_bytes': patched_size,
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
        pkg_m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", badging)
        pkg, ver_code, ver_name = pkg_m.groups() if pkg_m else ('', '', '')
        if pkg != YOUTUBE_PACKAGE:
            problems.append(f'unexpected package name {pkg!r} (expected {YOUTUBE_PACKAGE})')
        if args.expect_cert and not pb.cert_matches(cert_sha, args.expect_cert):
            problems.append(f'certificate SHA-256 {cert_sha} does not match expected prefix {args.expect_cert}')
        apk_min_sdk = pb.read_min_sdk(pb._manifest_of(args.apk))
        if apk_min_sdk is not None and apk_min_sdk > YOUTUBE_EXPECTED_MIN_SDK:
            problems.append(f'minSdkVersion is {apk_min_sdk} (expected <= {YOUTUBE_EXPECTED_MIN_SDK})')
        manifest_tree = pb._run(
            [aapt2, 'dump', 'xmltree', args.apk, '--file', 'AndroidManifest.xml'],
            'aapt2 xmltree AndroidManifest.xml',
        )
        for component in ('YouTubeEmbedService', 'AccountPickActivity', 'DensityProvider'):
            if f'app.jaecoo.extension.youtube.{component}"' not in manifest_tree:
                problems.append(f'AndroidManifest.xml does not declare app.jaecoo.extension.youtube.{component}')

        report.update({
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk,
            'cert_sha256': cert_sha,
            'problems': problems,
        })
        _write_github_output(args.github_output, {
            'patched_sha256': patched_sha,
            'patched_size_bytes': patched_size,
            'apk_package': pkg,
            'apk_version_code': ver_code,
            'apk_version_name': ver_name,
            'min_sdk': apk_min_sdk if apk_min_sdk is not None else '',
            'cert_sha256': cert_sha,
        })

    _write_json(args.json_out, report)
    if problems:
        for p in problems:
            print(f'VERIFY ERROR: {p}', file=sys.stderr)
        return 5
    print(json.dumps(report, ensure_ascii=False))
    return 0


def update_apps_json(apps_path, app_id, version, download_url, size_bytes, sha256, template=''):
    """Update a single app entry inside JaecooServer/server/src/data/apps.json atomically.

    [template] is a JSON file with the entry to add when the store does not list the app yet.
    """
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
    if target is None and template:
        with open(template, encoding='utf-8') as f:
            target = json.load(f)
        if target.get('id') != app_id:
            raise ValueError(f'{template} is for {target.get("id")!r}, not {app_id!r}')
        apps.append(target)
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
            template=args.template,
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
    p_check.add_argument('--app', default='waze', choices=['waze', 'chatgpt', 'gmaps', 'vietmap', 'youtube', 'tiktok'])
    p_check.add_argument('--page-url', default='')
    p_check.add_argument('--channel', default='stable')
    p_check.add_argument('--max-min-android', type=int, default=HEAD_UNIT_ANDROID)
    p_check.add_argument('--known-id', action='append', default=[], help='already-built upstream build ID')
    p_check.add_argument('--known-tag', action='append', default=[], help='already-published GitHub release tag')
    p_check.add_argument('--force', action='store_true', help='force has_update=true even when already built')
    p_check.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_check.add_argument('--json-out', help='write metadata JSON to file')

    p_ci_cg = sub.add_parser('ci-check-chatgpt', help='cross-platform check and download for ChatGPT CI')
    p_ci_cg.add_argument('--page-url', default='')
    p_ci_cg.add_argument('--force', action='store_true')
    p_ci_cg.add_argument('--github-output', default='')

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

    p_vc = sub.add_parser('verify-chatgpt', help='verify bytecode, minSdk, and signature of a patched ChatGPT XAPK')
    p_vc.add_argument('xapk', help='patched ChatGPT XAPK path')
    p_vc.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vc.add_argument('--dex-only', action='store_true', help='skip aapt2/apksigner checks')
    p_vc.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vc.add_argument('--json-out', help='write verification report JSON to file')

    p_vg = sub.add_parser('verify-gmaps', help='verify bytecode, package, resources, and signature of a patched Google Maps APK')
    p_vg.add_argument('apk', help='patched Google Maps APK path')
    p_vg.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vg.add_argument('--dex-only', action='store_true', help='skip aapt2/apksigner checks')
    p_vg.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vg.add_argument('--json-out', help='write verification report JSON to file')

    p_vv = sub.add_parser('verify-vietmap', help='verify bytecode, manifest queries, and signature of a patched VIETMAP LIVE APK')
    p_vv.add_argument('apk', help='patched VIETMAP LIVE APK path')
    p_vv.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vv.add_argument('--dex-only', action='store_true', help='skip aapt2/apksigner checks')
    p_vv.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vv.add_argument('--json-out', help='write verification report JSON to file')

    p_vy = sub.add_parser('verify-youtube', help='verify extension classes, Morphe reflection targets, and signature of a patched YouTube Morphe APK')
    p_vy.add_argument('apk', help='patched YouTube Morphe APK path')
    p_vy.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vy.add_argument('--dex-only', action='store_true', help='skip aapt2/apksigner checks')
    p_vy.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vy.add_argument('--json-out', help='write verification report JSON to file')

    p_vsm = sub.add_parser('verify-store-microg', help='verify that the store offers the MicroG package an APK needs')
    p_vsm.add_argument('apk', help='APK path')
    p_vsm.add_argument('--apps-json', required=True, help='path to JaecooServer server/src/data/apps.json')

    p_vtu = sub.add_parser('verify-tiktok-upstream', help='verify package, version and TikTok signature of a download')
    p_vtu.add_argument('apk', help='original TikTok Lite APK path')
    p_vtu.add_argument('--version', required=True, help='version the check found, e.g. 40.4.25')

    p_vt = sub.add_parser('verify-tiktok', help='verify extension, names, manifest, and signature of a patched TikTok Lite')
    p_vt.add_argument('apk', help='patched TikTok Lite APK path')
    p_vt.add_argument('--version', required=True, help='upstream version it was patched from, e.g. 40.4.25')
    p_vt.add_argument('--names', default='', help='TikTokNames.java the extension was built with')
    p_vt.add_argument('--expect-cert', default='', help='expected signing certificate SHA-256 prefix')
    p_vt.add_argument('--github-output', help='path to $GITHUB_OUTPUT file')
    p_vt.add_argument('--json-out', help='write verification report JSON to file')

    p_ua = sub.add_parser('update-apps-json', help='update an app entry in JaecooServer apps.json')
    p_ua.add_argument('--file', required=True, help='path to server/src/data/apps.json')
    p_ua.add_argument('--app-id', required=True, help='app id entry to update (e.g. waze)')
    p_ua.add_argument('--version', required=True, help='APK versionName (e.g. 5.24.5.0)')
    p_ua.add_argument('--download-url', required=True, help='public R2 download URL')
    p_ua.add_argument('--size-bytes', type=int, required=True, help='APK file size in bytes')
    p_ua.add_argument('--sha256', required=True, help='64-hex SHA-256 of patched APK')
    p_ua.add_argument('--template', default='', help='entry to add when the store does not list the app yet')

    args = ap.parse_args(argv)
    if args.cmd == 'check':
        return _cmd_check(args)
    if args.cmd == 'ci-check-chatgpt':
        return _cmd_ci_check_chatgpt(args)
    if args.cmd == 'download':
        return _cmd_download(args)
    if args.cmd == 'verify-waze':
        return _cmd_verify_waze(args)
    if args.cmd == 'verify-chatgpt':
        return _cmd_verify_chatgpt(args)
    if args.cmd == 'verify-gmaps':
        return _cmd_verify_gmaps(args)
    if args.cmd == 'verify-vietmap':
        return _cmd_verify_vietmap(args)
    if args.cmd == 'verify-youtube':
        return _cmd_verify_youtube(args)
    if args.cmd == 'verify-store-microg':
        return _cmd_verify_store_microg(args)
    if args.cmd == 'verify-tiktok-upstream':
        return _cmd_verify_tiktok_upstream(args)
    if args.cmd == 'verify-tiktok':
        return _cmd_verify_tiktok(args)
    if args.cmd == 'update-apps-json':
        return _cmd_update_apps_json(args)
    return 2


if __name__ == '__main__':
    sys.exit(main())
