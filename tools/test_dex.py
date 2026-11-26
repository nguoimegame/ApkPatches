"""Tests for tools/dex.py using an in-memory minimal DEX image."""
import os
import struct
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import dex as dex_mod  # noqa: E402


def _uleb_bytes(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            byte |= 0x80
        out.append(byte)
        if not value:
            return bytes(out)


def _build_minimal_dex():
    """Builds a valid minimal DEX containing class LTest; with method greet()V calling helper()V
    and referencing string 'hello-jaecoo'."""
    strings = sorted([
        'LTest;',
        'Ljava/lang/Object;',
        'V',
        'greet',
        'helper',
        'hello-jaecoo',
    ], key=lambda s: s.encode('utf-16-be'))
    s_idx = {s: i for i, s in enumerate(strings)}

    # Types: LTest;, Ljava/lang/Object;, V
    types = ['LTest;', 'Ljava/lang/Object;', 'V']
    t_idx = {t: i for i, t in enumerate(types)}

    # Proto: ()V
    # Methods: 0 -> LTest;->greet()V, 1 -> LTest;->helper()V
    methods = [
        (t_idx['LTest;'], 0, s_idx['greet']),
        (t_idx['LTest;'], 0, s_idx['helper']),
    ]

    buf = bytearray(0x70)  # DEX header placeholder

    def align4():
        while len(buf) % 4:
            buf.append(0)

    str_off = len(buf)
    buf.extend(b'\x00' * (4 * len(strings)))

    type_off = len(buf)
    for t in types:
        buf.extend(struct.pack('<I', s_idx[t]))

    proto_off = len(buf)
    buf.extend(struct.pack('<III', s_idx['V'], t_idx['V'], 0))

    meth_off = len(buf)
    for cls_i, proto_i, name_i in methods:
        buf.extend(struct.pack('<HHI', cls_i, proto_i, name_i))

    cls_off = len(buf)
    buf.extend(b'\x00' * 32)

    # String data
    for i, s in enumerate(strings):
        data_off = len(buf)
        struct.pack_into('<I', buf, str_off + 4 * i, data_off)
        raw = s.encode('utf-8')
        buf.extend(_uleb_bytes(len(s)))
        buf.extend(raw + b'\x00')

    # Code item for greet()V:
    #   const-string v0, "hello-jaecoo"      (21c: 0x001a, str_idx)
    #   invoke-static/range {}, LTest;->helper()V  (3rc: 0x0077, meth_idx=1, start=0)
    #   return-void                          (10x: 0x000e)
    align4()
    code_greet = len(buf)
    insns = struct.pack('<HHHHHH', 0x001A, s_idx['hello-jaecoo'], 0x0077, 1, 0, 0x000E)
    buf.extend(struct.pack('<HHHHII', 1, 0, 0, 0, 0, len(insns) // 2))
    buf.extend(insns)

    # Code item for helper()V: return-void
    align4()
    code_helper = len(buf)
    buf.extend(struct.pack('<HHHHIIH', 0, 0, 0, 0, 0, 1, 0x000E))

    # class_data_item: 0 static fields, 0 instance fields, 2 direct methods, 0 virtual methods
    class_data_off = len(buf)
    buf.extend(_uleb_bytes(0) + _uleb_bytes(0) + _uleb_bytes(2) + _uleb_bytes(0))
    # direct method 0 (idx delta 0)
    buf.extend(_uleb_bytes(0) + _uleb_bytes(0x0009) + _uleb_bytes(code_greet))
    # direct method 1 (idx delta 1)
    buf.extend(_uleb_bytes(1) + _uleb_bytes(0x0009) + _uleb_bytes(code_helper))

    # Fill class_def_item
    struct.pack_into(
        '<8I', buf, cls_off,
        t_idx['LTest;'], 0x0001, t_idx['Ljava/lang/Object;'], 0, 0, 0, class_data_off, 0,
    )

    # Fill header
    struct.pack_into(
        '<8sI20s20I', buf, 0,
        b'dex\n035\x00', 0, b'\x00' * 20,
        len(buf), 0x70, 0x12345678, 0, 0, 0,
        len(strings), str_off,
        len(types), type_off,
        1, proto_off,
        0, 0,
        len(methods), meth_off,
        1, cls_off,
        0, 0,
    )
    return bytes(buf)


class DexReaderTest(unittest.TestCase):
    def setUp(self):
        self.dex = dex_mod.Dex(_build_minimal_dex())

    def test_find_string_hit_and_miss(self):
        idx = self.dex.find_string('hello-jaecoo')
        self.assertIsNotNone(idx)
        self.assertEqual(self.dex.s(idx), 'hello-jaecoo')
        self.assertIsNone(self.dex.find_string('absent-string'))

    def test_callers_of_string_and_method(self):
        str_hits = dex_mod.callers_of_string(self.dex, 'hello-jaecoo')
        self.assertEqual([self.dex.meth(mi) for mi, _ in str_hits], ['LTest;->greet()V'])

        call_hits = dex_mod.callers_of_method(self.dex, 'LTest;->helper')
        self.assertEqual([self.dex.meth(mi) for mi, _ in call_hits], ['LTest;->greet()V'])

    def test_disassembly_handles_empty_invoke_range(self):
        hits = dex_mod.find_method(self.dex, 'LTest;->greet')
        self.assertEqual(len(hits), 1)
        lines = self.dex.dump(hits[0][1])
        self.assertTrue(any("'hello-jaecoo'" in line for line in lines), lines)
        self.assertTrue(any('invoke-static/range {}, LTest;->helper()V' in line for line in lines), lines)
        self.assertTrue(any('return-void' in line for line in lines), lines)

    def test_cli_glob_expansion_and_bad_args(self):
        self.assertEqual(dex_mod.main([]), 2)
        self.assertEqual(dex_mod.main(['badmode', 'x', 'y.dex']), 2)
        with tempfile.TemporaryDirectory() as tmp:
            p = os.path.join(tmp, 'classes2.dex')
            with open(p, 'wb') as f:
                f.write(_build_minimal_dex())
            self.assertEqual(dex_mod.main(['str', 'hello-jaecoo', os.path.join(tmp, 'classes*.dex')]), 0)


if __name__ == '__main__':
    unittest.main()
