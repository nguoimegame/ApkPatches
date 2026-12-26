"""Find the obfuscated TikTok Lite names our extension reaches by reflection, and write TikTokNames.java.

TikTok Lite keeps its real code compressed inside the APK and unpacks it to `files/edex-extract/classes.dex` the first
time it runs, and every release renames the obfuscated classes. The names are found again by what does not change: the
text of `FeedRequestParams.toString()`, the un-obfuscated `FeedApi`, and method signatures. Everything else the
extension reads by name is checked to still be there, so a release that changed more than names stops here instead of
reaching a car.

  python -I -X utf8 tools/tiktok_names.py unpack <apk> --out <dir> [--adb <adb>] [--serial <emulator>]
  python -I -X utf8 tools/tiktok_names.py find <classes.dex...> [--version 40.4.25] [--write <TikTokNames.java>]
"""
import argparse
import os
import re
import struct
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import dex as dex_mod  # noqa: E402

PACKAGE = 'com.zhiliaoapp.musically.go'
UNPACK_DIR = f'/data/data/{PACKAGE}/files/edex-extract'
UNPACK_TIMEOUT_S = 90
NAMES_JAVA = os.path.join(HERE, '..', 'extensions', 'tiktok', 'src', 'main', 'java', 'app', 'jaecoo', 'extension',
                          'tiktok', 'TikTokNames.java')

FEED_API = 'Ldom/ss/android/ugc/aweme/feed/model/network/FeedApi;'
FEED_CALL = FEED_API + '->fetchRecommendFeedWithRec('
KEVA = 'Ldom/bytedance/keva/Keva;'
# FeedRequestParams.toString(), in order: the constructor call in TikTokApi relies on this layout.
PARAMS_LABELS = ['FeedRequestParams(pullType=', ', source=', ', minCursor=', ', maxCursor=']
PARAMS_CTOR = '(IIJI)V'
# The terms the driver accepted, and the store the feed_id of a request is read from.
KEVA_STRINGS = ('tpc_consent', 'is_consent_accepted', 'repo_name_for_pull_type')
KEVA_METHODS = (f'getRepo(Ljava/lang/String;I){KEVA}', 'getBoolean(Ljava/lang/String;Z)Z',
                'storeString(Ljava/lang/String;Ljava/lang/String;)V')
_FEED_ITEMS = 'Lcom/ss/android/ugc/aweme/feed/data/bean/FeedItemList;'
_AWEME = 'Ldom/ss/android/ugc/aweme/feed/model/Aweme;'
_VIDEO = 'Ldom/ss/android/ugc/aweme/feed/model/Video;'
_USER = 'Ldom/ss/android/ugc/aweme/profile/model/User;'
_URLS = 'Ldom/ss/android/ugc/aweme/base/model/UrlModel;'
# What TikTokApi.clips() reads by name. A type ending in * means that class or a subclass of it.
REQUIRED_FIELDS = (
    (_FEED_ITEMS, 'status_code', 'I'),
    (_FEED_ITEMS, 'items', 'Ljava/util/List;'),
    (_FEED_ITEMS, 'minCursor', 'J'),
    (_FEED_ITEMS, 'maxCursor', 'J'),
    (_AWEME, 'aid', 'Ljava/lang/String;'),
    (_AWEME, 'desc', 'Ljava/lang/String;'),
    (_AWEME, 'isAd', 'Z'),
    (_AWEME, 'awemeType', 'I'),
    (_AWEME, 'author', _USER),
    (_AWEME, 'video', _VIDEO),
    (_USER, 'uniqueId', 'Ljava/lang/String;'),
    (_VIDEO, 'playAddr', _URLS + '*'),
    (_VIDEO, 'cover', _URLS + '*'),
    (_VIDEO, 'width', 'I'),
    (_VIDEO, 'height', 'I'),
    (_URLS, 'urlList', 'Ljava/util/List;'),
)
ACC_STATIC = 0x8


class NamesError(Exception):
    """This TikTok build does not have the shape the extension needs."""


class ClassInfo:
    def __init__(self, dex, name, parent):
        self.dex = dex
        self.name = name
        self.parent = parent
        self.fields = {}  # name -> type
        self.methods = []  # (name, signature, access flags, code offset)


def load_classes(dexes):
    """Every class defined in [dexes], by descriptor. The first definition wins, as on Android."""
    out = {}
    for d in dexes:
        for ci in range(d.cls_n):
            cls, _, parent, _, _, _, data, _ = struct.unpack_from('<8I', d.b, d.cls_off + 32 * ci)
            info = ClassInfo(d, d.t(cls), None if parent == 0xffffffff else d.t(parent))
            if data:
                _read_members(d, data, info)
            out.setdefault(info.name, info)
    return out


def _read_members(d, o, info):
    counts = []
    for _ in range(4):
        n, o = dex_mod.uleb(d.b, o)
        counts.append(n)
    for count in counts[:2]:
        idx = 0
        for _ in range(count):
            delta, o = dex_mod.uleb(d.b, o)
            _, o = dex_mod.uleb(d.b, o)
            idx += delta
            name, kind = d.field(idx).split('->', 1)[1].split(':', 1)
            info.fields[name] = kind
    for count in counts[2:]:
        idx = 0
        for _ in range(count):
            delta, o = dex_mod.uleb(d.b, o)
            flags, o = dex_mod.uleb(d.b, o)
            code, o = dex_mod.uleb(d.b, o)
            idx += delta
            name, sig = d.meth(idx).split('->', 1)[1].split('(', 1)
            info.methods.append((name, '(' + sig, flags, code))


def _one(what, found):
    if len(found) != 1:
        raise NamesError(f'{what}: expected exactly one, found {len(found)} {found[:5]}')
    return found[0]


def _steps(info, code):
    """('str', text) and ('iget', field reference) in the order the method uses them."""
    d = info.dex
    for _, op, _, u in d.insns(code):
        if op == 0x1a:
            yield 'str', d.s(u[1])
        elif op == 0x1b:
            yield 'str', d.s(u[1] | u[2] << 16)
        elif 0x52 <= op <= 0x58:
            yield 'iget', d.field(u[1])


def _find_params(classes):
    """The FeedRequestParams class and its fields in PARAMS_LABELS order."""
    found = []
    for info in classes.values():
        for name, sig, _, code in info.methods:
            if name != 'toString' or sig != '()Ljava/lang/String;' or not code:
                continue
            steps = list(_steps(info, code))
            if ('str', PARAMS_LABELS[0]) in steps:
                found.append((info, steps))
    info, steps = _one('class of FeedRequestParams', found)
    labels = [text for kind, text in steps if kind == 'str' and '=' in text]
    if labels != PARAMS_LABELS:
        raise NamesError(f'FeedRequestParams changed: {labels}')
    fields = []
    for i, (kind, text) in enumerate(steps):
        if kind == 'str' and text in PARAMS_LABELS:
            read = steps[i + 1] if i + 1 < len(steps) else ('', '')
            if read[0] != 'iget' or not read[1].startswith(info.name + '->'):
                raise NamesError(f'FeedRequestParams.toString() reads no field after {text!r}')
            fields.append(read[1].split('->', 1)[1])
    if [f.split(':')[1] for f in fields] != ['I', 'I', 'J', 'J'] or len(set(fields)) != 4:
        raise NamesError(f'FeedRequestParams fields changed: {fields}')
    if not any(name == '<init>' and sig == PARAMS_CTOR for name, sig, _, _ in info.methods):
        raise NamesError(f'FeedRequestParams has no {PARAMS_CTOR} constructor')
    return info.name, fields[2].split(':')[0], fields[3].split(':')[0]


def _statics(classes, want):
    return [(c.name, sig, code) for c in classes.values() for _, sig, flags, code in c.methods
            if flags & ACC_STATIC and code and want(sig)]


def _check_task(classes, task):
    """TikTokApi finds the task's getError and getResult by return type, so each must be the only one."""
    info = classes.get(task)
    if info is None:
        raise NamesError(f'task class {task} is missing')
    for kind, what in (('Ljava/lang/Exception;', 'getError'), ('Ljava/lang/Object;', 'getResult')):
        _one(f'{what} of {task}',
             [name for name, sig, flags, _ in info.methods if sig == '()' + kind and not flags & ACC_STATIC])


def _is_a(classes, name, base):
    while name and name != base:
        name = classes[name].parent if name in classes else None
    return name == base


def _check_required(classes, dexes):
    problems = []
    for cls, field, kind in REQUIRED_FIELDS:
        got = classes[cls].fields.get(field) if cls in classes else None
        if got is None:
            problems.append(f'no field {cls}->{field}')
        elif not (_is_a(classes, got, kind[:-1]) if kind.endswith('*') else got == kind):
            problems.append(f'field {cls}->{field} is now {got}')
    keva = {name + sig for name, sig, _, _ in classes[KEVA].methods} if KEVA in classes else set()
    problems += [f'no method {KEVA}->{m}' for m in KEVA_METHODS if m not in keva]
    problems += [f'string {s!r} is gone' for s in KEVA_STRINGS if all(d.find_string(s) is None for d in dexes)]
    if problems:
        raise NamesError('; '.join(problems))


def find_names(dexes):
    """{constant in TikTokNames.java: name}; NamesError when this build is not the shape the extension needs."""
    classes = load_classes(dexes)
    if FEED_API not in classes:
        raise NamesError(f'{FEED_API} is missing: not the unpacked TikTok code?')
    params, min_cursor, max_cursor = _find_params(classes)
    factory = _one('method that makes FeedApi', _statics(classes, lambda sig: sig == '()' + FEED_API))
    request = _one('feed request method', _statics(classes, lambda sig: sig.startswith(f'({FEED_API}{params})')))
    owner = classes[request[0]].dex
    calls = [owner.meth(u[1]) for _, op, fmt, u in owner.insns(request[2])
             if fmt in ('35c', '3rc') and 0x6e <= op <= 0x78]
    if not any(c.startswith(FEED_CALL) for c in calls):
        raise NamesError(f'the feed request no longer calls {FEED_CALL})')
    _check_task(classes, request[1].split(')')[1])
    _check_required(classes, dexes)
    return {
        'PARAMS': _java_name(params),
        'PARAMS_MIN_CURSOR': min_cursor,
        'PARAMS_MAX_CURSOR': max_cursor,
        'API_FACTORY': _java_name(factory[0]),
        'REQUEST': _java_name(request[0]),
    }


def _java_name(descriptor):
    return descriptor[1:-1].replace('/', '.')


def render_java(names, version):
    if not re.fullmatch(r'\d+(\.\d+)+', version):
        raise ValueError(f'bad version {version!r}')
    for value in names.values():
        if not re.fullmatch(r'[\w.$]+', value):
            raise ValueError(f'bad name {value!r}')
    lines = [f'    static final String {key} = "{value}";' for key, value in names.items()]
    return '\n'.join([
        'package app.jaecoo.extension.tiktok;',
        '',
        '/**',
        f' * Obfuscated names of TikTok Lite {version}. Written by tools/tiktok_names.py: do not edit by hand.',
        ' */',
        'final class TikTokNames {',
        '',
        f'    static final String VERSION = "{version}";',
        *lines,
        '',
        '    private TikTokNames() {',
        '    }',
        '}',
        '',
    ])


def unpack(apk, out_dir, adb='adb', serial=''):
    """Run [apk] once on a rooted emulator and pull the code it unpacks. TikTok's terms are not accepted."""
    base = [adb] + (['-s', serial] if serial else [])

    def run(*args, check=True):
        p = subprocess.run(base + list(args), capture_output=True, text=True, encoding='utf-8', errors='replace',
                           timeout=180)
        if check and p.returncode:
            raise RuntimeError(f'adb {" ".join(args[:3])} failed: {(p.stderr or p.stdout).strip()}')
        return p.stdout.strip()

    if run('shell', 'getprop', 'ro.kernel.qemu') != '1' and run('shell', 'getprop', 'ro.boot.qemu') != '1':
        raise RuntimeError('unpack replaces the installed TikTok, so it only runs on an emulator')
    run('root')
    run('wait-for-device')
    run('uninstall', PACKAGE, check=False)
    run('install', apk)
    run('shell', 'monkey', '-p', PACKAGE, '-c', 'android.intent.category.LAUNCHER', '1')
    before = None
    end = time.monotonic() + UNPACK_TIMEOUT_S
    while time.monotonic() < end:
        time.sleep(2)
        listing = run('shell', f'stat -c "%s %n" {UNPACK_DIR}/*.dex 2>/dev/null', check=False)
        if listing and listing == before:  # same sizes twice: written to the end
            break
        before = listing
    else:
        raise RuntimeError(f'TikTok unpacked no code into {UNPACK_DIR} in {UNPACK_TIMEOUT_S} s')
    os.makedirs(out_dir, exist_ok=True)
    paths = []
    for line in listing.splitlines():
        remote = line.split(' ', 1)[1].strip()
        local = os.path.join(out_dir, os.path.basename(remote))
        run('pull', remote, local)
        paths.append(local)
    if not run('shell', 'pidof', PACKAGE, check=False):
        raise RuntimeError('TikTok is not running any more after its first start')
    return paths


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    sub = ap.add_subparsers(dest='cmd', required=True)
    p_un = sub.add_parser('unpack', help='run the APK once on an emulator and pull its unpacked code')
    p_un.add_argument('apk')
    p_un.add_argument('--out', required=True)
    p_un.add_argument('--adb', default='adb')
    p_un.add_argument('--serial', default='')
    p_find = sub.add_parser('find', help='find the names in the unpacked code')
    p_find.add_argument('dex', nargs='+')
    p_find.add_argument('--version', default='')
    p_find.add_argument('--write', default='', help='TikTokNames.java to write (needs --version)')
    args = ap.parse_args(argv)
    try:
        if args.cmd == 'unpack':
            print('\n'.join(unpack(args.apk, args.out, args.adb, args.serial)))
            return 0
        names = find_names([dex_mod.Dex(p) for p in args.dex])
        if args.write:
            text = render_java(names, args.version)
            with open(args.write, 'w', encoding='utf-8', newline='\n') as f:
                f.write(text)
    except (NamesError, RuntimeError, ValueError, OSError, subprocess.TimeoutExpired) as e:
        print(f'TIKTOK NAMES ERROR: {e}', file=sys.stderr)
        return 5
    for key, value in names.items():
        print(f'{key}={value}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
