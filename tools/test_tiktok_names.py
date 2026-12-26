"""Tests for tools/tiktok_names.py: name search in a small DEX built with the shape of TikTok Lite's code."""
import os
import re
import struct
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import dex as dex_mod  # noqa: E402
import tiktok_names as tn  # noqa: E402
import upstream  # noqa: E402

STR = 'Ljava/lang/String;'
OBJ = 'Ljava/lang/Object;'
PARAMS = 'LZ/0Yo;'
TASK = 'LZ/00C;'
FACTORY = 'LZ/0ZT;'
REQUEST = 'LZ/0ZJ;'
INSTANCE, STATIC = 0x1, 0x9


def _uleb(v):
    out = bytearray()
    while True:
        out.append((v & 0x7f) | (0x80 if v > 0x7f else 0))
        v >>= 7
        if not v:
            return bytes(out)


def _types(sig):
    out, i = [], 0
    while i < len(sig):
        j = sig.index(';', i) + 1 if sig[i] == 'L' else i + 1
        out.append(sig[i:j])
        i = j
    return out


def build_dex(classes):
    """A DEX with {class: (parent, {field: type}, [(name, signature, flags, steps or None)])}.

    steps: ('str', text), ('iget', 'Lc;->f:T'), ('call', 'Lc;->m(..)R').
    """
    fields, methods, texts = set(), set(), set()
    for cls, (_, own_fields, own_methods) in classes.items():
        fields |= {(cls, n, t) for n, t in own_fields.items()}
        for name, sig, _, steps in own_methods:
            methods.add((cls, name, sig))
            for kind, ref in steps or ():
                if kind == 'str':
                    texts.add(ref)
                elif kind == 'iget':
                    owner, rest = ref.split('->')
                    fields.add((owner, *rest.split(':')))
                else:
                    owner, rest = ref.split('->')
                    methods.add((owner, rest[:rest.index('(')], rest[rest.index('('):]))
    protos = sorted({m[2] for m in methods})
    types = {t for cls, v in classes.items() for t in (cls, v[0])} | {f[0] for f in fields} | {f[2] for f in fields}
    types |= {m[0] for m in methods}
    for p in protos:
        params, ret = p[1:].split(')')
        types |= set(_types(params)) | {ret}
    strings = sorted(types | texts | {f[1] for f in fields} | {m[1] for m in methods})
    types, fields, methods = sorted(types), sorted(fields), sorted(methods)
    si, ti = strings.index, types.index
    header = 0x70
    offs, at = [], header
    for size in (4 * len(strings), 4 * len(types), 12 * len(protos), 8 * len(fields), 8 * len(methods),
                 32 * len(classes)):
        offs.append(at)
        at += size
    data = bytearray()

    def put(blob):
        while len(data) % 4:
            data.append(0)
        off = at + len(data)
        data.extend(blob)
        return off

    str_offs = [put(_uleb(len(s)) + s.encode() + b'\0') for s in strings]
    proto_rows = []
    for p in protos:
        params, ret = p[1:].split(')')
        params = _types(params)
        off = put(struct.pack('<I%dH' % len(params), len(params), *map(ti, params))) if params else 0
        proto_rows.append(struct.pack('<III', 0, ti(ret), off))
    class_rows = []
    for cls, (parent, own_fields, own_methods) in classes.items():
        body = _uleb(0) + _uleb(len(own_fields)) + _uleb(0) + _uleb(len(own_methods))
        last = 0
        for idx in sorted(fields.index((cls, n, t)) for n, t in own_fields.items()):
            body += _uleb(idx - last) + _uleb(1)
            last = idx
        last = 0
        for idx, flags, steps in sorted((methods.index((cls, n, s)), f, st) for n, s, f, st in own_methods):
            code = 0
            if steps is not None:
                units = []
                for kind, ref in steps:
                    if kind == 'str':
                        units += [0x1a, si(ref)]
                    elif kind == 'iget':
                        owner, rest = ref.split('->')
                        units += [0x52, fields.index((owner, *rest.split(':')))]
                    else:
                        owner, rest = ref.split('->')
                        units += [0x72, methods.index((owner, rest[:rest.index('(')], rest[rest.index('('):])), 0]
                units.append(0x0e)
                code = put(struct.pack('<4HII%dH' % len(units), 1, 1, 1, 0, 0, len(units), *units))
            body += _uleb(idx - last) + _uleb(flags) + _uleb(code)
            last = idx
        class_rows.append(struct.pack('<8I', ti(cls), 1, ti(parent), 0, 0xffffffff, 0, put(body), 0))
    counts = (len(strings), len(types), len(protos), len(fields), len(methods), len(classes))
    head = struct.pack('<8sI20s8I', b'dex\n035\0', 0, b'\0' * 20, 0, header, 0x12345678, 0, 0, 0, 0, 0)[:0x38]
    head += b''.join(struct.pack('<II', n, o) for n, o in zip(counts, offs)) + struct.pack('<II', len(data), at)
    ids = [struct.pack('<I', o) for o in str_offs] + [struct.pack('<I', si(t)) for t in types] + proto_rows
    ids += [struct.pack('<HHI', ti(c), ti(t), si(n)) for c, n, t in fields]
    ids += [struct.pack('<HHI', ti(c), protos.index(s), si(n)) for c, n, s in methods]
    return head + b''.join(ids + class_rows) + bytes(data)


def tiktok_classes():
    """The parts of an unpacked TikTok Lite the finder looks at."""
    classes = {
        PARAMS: (OBJ, {'L': 'I', 'LB': 'I', 'LBL': 'J', 'LC': 'J'}, [
            ('<init>', '(IIJI)V', INSTANCE, []),
            ('toString', '()' + STR, INSTANCE, [
                step for label, field in zip(tn.PARAMS_LABELS, ('L:I', 'LB:I', 'LBL:J', 'LC:J'))
                for step in (('str', label), ('iget', f'{PARAMS}->{field}'))]),
        ]),
        TASK: (OBJ, {}, [('L', '()Z', INSTANCE, []), ('LC', '()' + OBJ, INSTANCE, []),
                         ('LCC', '()Ljava/lang/Exception;', INSTANCE, [])]),
        FACTORY: (OBJ, {}, [('L', '()' + tn.FEED_API, STATIC, [])]),
        REQUEST: (OBJ, {}, [('L', f'({tn.FEED_API}{PARAMS}){TASK}', STATIC, [('call', f'{tn.FEED_CALL}I){TASK}')])]),
        tn.FEED_API: (OBJ, {}, [('fetchRecommendFeedWithRec', f'(I){TASK}', INSTANCE, None)]),
        tn.KEVA: (OBJ, {}, [(m[:m.index('(')], m[m.index('('):], INSTANCE, []) for m in tn.KEVA_METHODS]),
        'LZ/0dX;': (OBJ, {}, [('L', '()V', INSTANCE, [('str', s) for s in tn.KEVA_STRINGS])]),
        'LZ/187;': (tn._URLS, {}, []),
    }
    for cls, field, kind in tn.REQUIRED_FIELDS:
        # playAddr is a subclass of UrlModel in the real app
        classes.setdefault(cls, (OBJ, {}, []))[1][field] = 'LZ/187;' if kind.endswith('*') else kind
    return classes


def find(classes):
    return tn.find_names([dex_mod.Dex(build_dex(classes))])


class FindNamesTest(unittest.TestCase):
    def assert_refused(self, classes, text):
        with self.assertRaises(tn.NamesError) as e:
            find(classes)
        self.assertIn(text, str(e.exception))

    def test_finds_every_name(self):
        self.assertEqual(find(tiktok_classes()), {
            'PARAMS': 'Z.0Yo', 'PARAMS_MIN_CURSOR': 'LBL', 'PARAMS_MAX_CURSOR': 'LC', 'API_FACTORY': 'Z.0ZT', 'REQUEST': 'Z.0ZJ'})

    def test_apk_without_unpacked_code_is_refused(self):
        self.assert_refused({'LMain;': (OBJ, {}, [('a', '()V', INSTANCE, [])])}, 'not the unpacked TikTok code')

    def test_changed_request_params_are_refused(self):
        classes = tiktok_classes()
        steps = classes[PARAMS][2][1][3]
        steps[2:2] = [('str', ', region='), ('iget', PARAMS + '->LB:I')]
        self.assert_refused(classes, 'FeedRequestParams changed')

    def test_changed_constructor_is_refused(self):
        classes = tiktok_classes()
        classes[PARAMS][2][0] = ('<init>', '(IIJJI)V', INSTANCE, [])
        self.assert_refused(classes, 'constructor')

    def test_two_candidates_are_refused(self):
        classes = tiktok_classes()
        classes['LZ/0ZU;'] = classes[FACTORY]
        self.assert_refused(classes, 'expected exactly one, found 2')

    def test_task_with_two_results_is_refused(self):
        classes = tiktok_classes()
        classes[TASK][2].append(('LD', '()' + OBJ, INSTANCE, []))
        self.assert_refused(classes, 'getResult')

    def test_missing_and_retyped_fields_are_all_named(self):
        classes = tiktok_classes()
        del classes[tn._AWEME][1]['aid']
        classes[tn._VIDEO][1]['playAddr'] = OBJ
        self.assert_refused(classes, 'Aweme;->aid; field')
        self.assert_refused(classes, 'Video;->playAddr is now')

    def test_moved_consent_is_refused(self):
        classes = tiktok_classes()
        classes['LZ/0dX;'][2][0] = ('L', '()V', INSTANCE, [('str', 'tpc_consent')])
        self.assert_refused(classes, 'is_consent_accepted')

    def test_moved_feed_id_store_is_refused(self):
        classes = tiktok_classes()
        classes['LZ/0dX;'][2][0] = ('L', '()V', INSTANCE, [('str', s) for s in tn.KEVA_STRINGS[:2]])
        self.assert_refused(classes, 'repo_name_for_pull_type')
        classes = tiktok_classes()
        classes[tn.KEVA][2].pop()
        self.assert_refused(classes, 'storeString')

    def test_command_writes_java_only_when_found(self):
        good, bad = tiktok_classes(), tiktok_classes()
        del bad[FACTORY]
        with tempfile.TemporaryDirectory() as tmp:
            java = os.path.join(tmp, 'TikTokNames.java')
            for name, classes, code in (('bad', bad, 5), ('good', good, 0)):
                path = os.path.join(tmp, name + '.dex')
                with open(path, 'wb') as f:
                    f.write(build_dex(classes))
                self.assertEqual(tn.main(['find', path, '--version', '41.0.1', '--write', java]), code)
                self.assertEqual(os.path.exists(java), code == 0)
            with open(java, encoding='utf-8') as f:
                text = f.read()
            self.assertIn('VERSION = "41.0.1"', text)
            self.assertIn('REQUEST = "Z.0ZJ"', text)


class JavaFileTest(unittest.TestCase):
    def test_committed_file_is_what_the_tool_writes(self):
        with open(tn.NAMES_JAVA, encoding='utf-8') as f:
            text = f.read()
        version, _ = upstream.read_tiktok_names(tn.NAMES_JAVA)
        names = dict(re.findall(r'String (\w+) = "([^"]+)";', text))
        del names['VERSION']
        self.assertEqual(tn.render_java(names, version), text)

    def test_unsafe_values_never_reach_java(self):
        with self.assertRaises(ValueError):
            tn.render_java({'PARAMS': 'x"; evil'}, '40.4.25')
        with self.assertRaises(ValueError):
            tn.render_java({'PARAMS': 'Z.0Yo'}, '40"')

    def test_extension_reads_only_checked_fields(self):
        # A field TikTokApi reads but the finder does not check would ship a card that stays empty.
        with open(os.path.join(os.path.dirname(tn.NAMES_JAVA), 'TikTokApi.java'), encoding='utf-8') as f:
            read = set(re.findall(r'\bget\([^()"]+, "(\w+)"\)', f.read()))
        self.assertTrue(read)
        self.assertEqual(read - {field for _, field, _ in tn.REQUIRED_FIELDS}, set())


if __name__ == '__main__':
    unittest.main()
