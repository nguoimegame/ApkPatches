# Moved from JaecooApp/tools/waze-patch/dex.py (2026-11-26): finds and dumps methods in dex files.
"""Minimal pure-Python DEX reader + Dalvik disassembler (enough to locate and diff methods).

No dependencies, so it runs without a JDK or apktool. Handy to inspect target APKs when upgrading
an app version (see docs/how-to-patch.md):

  python -I -X utf8 tools/dex.py str  android.hardware.type.automotive classes*.dex   # methods using a string
  python -I -X utf8 tools/dex.py call 'CommonUtils;->isAutomotiveOS'  classes*.dex   # callers of a method
  python -I -X utf8 tools/dex.py meth 'CommonUtils;->isAutomotiveOS'  classes*.dex   # dump a method

The disassembly is approximate (names for common opcodes only), enough to read a short method.
"""
import glob
import os
import struct
import sys


def uleb(b, o):
    r = s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7f) << s
        s += 7
        if x < 0x80:
            return r, o


# opcode -> (size in code units, format)
FMT = {}


def _f(ops, size, fmt):
    for op in ops:
        FMT[op] = (size, fmt)


_f([0x00, 0x0e], 1, '10x'); _f([0x01, 0x04, 0x07], 1, '12x'); _f([0x02, 0x05, 0x08], 2, '22x')
_f([0x03, 0x06, 0x09], 3, '32x'); _f([0x0a, 0x0b, 0x0c, 0x0d, 0x0f, 0x10, 0x11, 0x1d, 0x1e, 0x27], 1, '11x')
_f([0x12], 1, '11n'); _f([0x13], 2, '21s'); _f([0x14], 3, '31i'); _f([0x15], 2, '21h')
_f([0x16], 2, '21s'); _f([0x17], 3, '31i'); _f([0x18], 5, '51l'); _f([0x19], 2, '21h')
_f([0x1a], 2, '21c'); _f([0x1b], 3, '31c'); _f([0x1c, 0x1f, 0x22], 2, '21c')
_f([0x20, 0x23], 2, '22c'); _f([0x21], 1, '12x'); _f([0x24], 3, '35c'); _f([0x25], 3, '3rc')
_f([0x26], 3, '31t'); _f([0x28], 1, '10t'); _f([0x29], 2, '20t'); _f([0x2a], 3, '30t')
_f([0x2b, 0x2c], 3, '31t'); _f(range(0x2d, 0x32), 2, '23x'); _f(range(0x32, 0x38), 2, '22t')
_f(range(0x38, 0x3e), 2, '21t'); _f(range(0x3e, 0x44), 1, '10x'); _f(range(0x44, 0x52), 2, '23x')
_f(range(0x52, 0x60), 2, '22c'); _f(range(0x60, 0x6e), 2, '21c'); _f(range(0x6e, 0x73), 3, '35c')
_f([0x73], 1, '10x'); _f(range(0x74, 0x79), 3, '3rc'); _f(range(0x79, 0x7b), 1, '10x')
_f(range(0x7b, 0x90), 1, '12x'); _f(range(0x90, 0xb0), 2, '23x'); _f(range(0xb0, 0xd0), 1, '12x')
_f(range(0xd0, 0xd8), 2, '22s'); _f(range(0xd8, 0xe3), 2, '22b'); _f(range(0xe3, 0xfa), 1, '10x')
_f([0xfa], 4, '45cc'); _f([0xfb], 4, '4rcc'); _f([0xfc], 3, '35c'); _f([0xfd], 3, '3rc')
_f([0xfe, 0xff], 2, '21c')

NAMES = {
    0x00: 'nop', 0x01: 'move', 0x07: 'move-object', 0x0a: 'move-result', 0x0b: 'move-result-wide',
    0x0c: 'move-result-object', 0x0d: 'move-exception', 0x0e: 'return-void', 0x0f: 'return',
    0x10: 'return-wide', 0x11: 'return-object', 0x12: 'const/4', 0x13: 'const/16', 0x14: 'const',
    0x15: 'const/high16', 0x1a: 'const-string', 0x1b: 'const-string/jumbo', 0x1c: 'const-class',
    0x1f: 'check-cast', 0x20: 'instance-of', 0x22: 'new-instance', 0x23: 'new-array', 0x27: 'throw',
    0x28: 'goto', 0x29: 'goto/16', 0x2a: 'goto/32', 0x2b: 'packed-switch', 0x2c: 'sparse-switch',
    0x32: 'if-eq', 0x33: 'if-ne', 0x34: 'if-lt', 0x35: 'if-ge', 0x36: 'if-gt', 0x37: 'if-le',
    0x38: 'if-eqz', 0x39: 'if-nez', 0x3a: 'if-ltz', 0x3b: 'if-gez', 0x3c: 'if-gtz', 0x3d: 'if-lez',
    0x6e: 'invoke-virtual', 0x6f: 'invoke-super', 0x70: 'invoke-direct', 0x71: 'invoke-static',
    0x72: 'invoke-interface', 0x74: 'invoke-virtual/range', 0x75: 'invoke-super/range',
    0x76: 'invoke-direct/range', 0x77: 'invoke-static/range', 0x78: 'invoke-interface/range',
    0xd5: 'and-int/lit16', 0xdd: 'and-int/lit8', 0xdf: 'xor-int/lit8',
}
for _op in range(0x52, 0x59):
    NAMES[_op] = 'iget' + ['', '-wide', '-object', '-boolean', '-byte', '-char', '-short'][_op - 0x52]
for _op in range(0x59, 0x60):
    NAMES[_op] = 'iput' + ['', '-wide', '-object', '-boolean', '-byte', '-char', '-short'][_op - 0x59]
for _op in range(0x60, 0x67):
    NAMES[_op] = 'sget' + ['', '-wide', '-object', '-boolean', '-byte', '-char', '-short'][_op - 0x60]
for _op in range(0x67, 0x6e):
    NAMES[_op] = 'sput' + ['', '-wide', '-object', '-boolean', '-byte', '-char', '-short'][_op - 0x67]


def _utf16_key(text):
    return text.encode('utf-16-be', 'surrogatepass')


class Dex:
    def __init__(self, path_or_bytes):
        if isinstance(path_or_bytes, (bytes, bytearray)):
            self.b = b = bytes(path_or_bytes)
        else:
            with open(path_or_bytes, 'rb') as f:
                self.b = b = f.read()
        h = struct.unpack_from('<8sI20s20I', b, 0)
        (self.str_n, self.str_off, self.type_n, self.type_off, self.proto_n, self.proto_off,
         self.field_n, self.field_off, self.meth_n, self.meth_off, self.cls_n, self.cls_off) = h[9:21]
        self._s = {}

    def s(self, i):
        if i in self._s:
            return self._s[i]
        off = struct.unpack_from('<I', self.b, self.str_off + 4 * i)[0]
        _, o = uleb(self.b, off)
        e = self.b.index(b'\0', o)
        v = self.b[o:e].decode('utf-8', 'replace')
        self._s[i] = v
        return v

    def t(self, i):
        return self.s(struct.unpack_from('<I', self.b, self.type_off + 4 * i)[0])

    def field(self, i):
        c, ty, n = struct.unpack_from('<HHI', self.b, self.field_off + 8 * i)
        return f'{self.t(c)}->{self.s(n)}:{self.t(ty)}'

    def proto(self, i):
        _, ret, par = struct.unpack_from('<III', self.b, self.proto_off + 12 * i)
        ps = ''
        if par:
            n = struct.unpack_from('<I', self.b, par)[0]
            ps = ''.join(self.t(struct.unpack_from('<H', self.b, par + 4 + 2 * k)[0]) for k in range(n))
        return f'({ps}){self.t(ret)}'

    def meth(self, i):
        c, p, n = struct.unpack_from('<HHI', self.b, self.meth_off + 8 * i)
        return f'{self.t(c)}->{self.s(n)}{self.proto(p)}'

    def find_string(self, text):
        target = _utf16_key(text)
        lo, hi = 0, self.str_n - 1
        while lo <= hi:  # DEX string_ids are strictly sorted by UTF-16 code units
            m = (lo + hi) // 2
            v = self.s(m)
            if v == text:
                return m
            if _utf16_key(v) < target:
                lo = m + 1
            else:
                hi = m - 1
        return None

    def methods(self):
        """yield (method_idx, code_off) for every method with code"""
        for ci in range(self.cls_n):
            data = struct.unpack_from('<8I', self.b, self.cls_off + 32 * ci)[6]
            if not data:
                continue
            o = data
            sf, o = uleb(self.b, o); inf, o = uleb(self.b, o); dm, o = uleb(self.b, o); vm, o = uleb(self.b, o)
            for _ in range(sf + inf):
                _, o = uleb(self.b, o); _, o = uleb(self.b, o)
            for cnt in (dm, vm):
                idx = 0
                for _ in range(cnt):
                    d, o = uleb(self.b, o); idx += d
                    _, o = uleb(self.b, o); code, o = uleb(self.b, o)
                    if code:
                        yield idx, code

    def insns(self, code):
        _, _, _, _, _, n = struct.unpack_from('<HHHHII', self.b, code)
        base = code + 16
        pc = 0
        while pc < n:
            u = struct.unpack_from('<H', self.b, base + 2 * pc)[0]
            op = u & 0xff
            if op == 0 and u in (0x100, 0x200, 0x300):  # payloads
                if u == 0x100:
                    sz = struct.unpack_from('<H', self.b, base + 2 * pc + 2)[0]
                    pc += sz * 2 + 4
                elif u == 0x200:
                    sz = struct.unpack_from('<H', self.b, base + 2 * pc + 2)[0]
                    pc += sz * 4 + 2
                else:
                    w, sz = struct.unpack_from('<HI', self.b, base + 2 * pc + 2)
                    pc += (sz * w + 1) // 2 + 4
                continue
            size, fmt = FMT.get(op, (1, '10x'))
            units = struct.unpack_from('<%dH' % size, self.b, base + 2 * pc)
            yield pc, op, fmt, units
            pc += size

    def render(self, op, fmt, u, pc):
        name = NAMES.get(op, 'op_%02x' % op)
        a = u[0] >> 8
        if fmt == '21c' or fmt == '31c':
            idx = u[1] if fmt == '21c' else (u[1] | u[2] << 16)
            if op in (0x1a, 0x1b):
                ref = repr(self.s(idx))
            elif op in (0x1c, 0x1f, 0x22):
                ref = self.t(idx)
            else:
                ref = self.field(idx)
            return f'{name} v{a}, {ref}'
        if fmt == '22c':
            ref = self.field(u[1]) if 0x52 <= op < 0x60 else self.t(u[1])
            return f'{name} v{a & 0xf}, v{a >> 4}, {ref}'
        if fmt in ('35c', '3rc'):
            ref = self.meth(u[1]) if op != 0x24 and op != 0x25 else self.t(u[1])
            if fmt == '35c':
                cnt = a >> 4; g = a & 0xf
                regs = [u[2] & 0xf, (u[2] >> 4) & 0xf, (u[2] >> 8) & 0xf, u[2] >> 12, g][:cnt]
                rs = ', '.join('v%d' % r for r in regs)
            else:
                rs = '' if a == 0 else f'v{u[2]}..v{u[2] + a - 1}'
            return f'{name} {{{rs}}}, {ref}'
        if fmt == '21t':
            return f'{name} v{a}, :{pc + struct.unpack("<h", struct.pack("<H", u[1]))[0]:04x}'
        if fmt == '22t':
            return f'{name} v{a & 0xf}, v{a >> 4}, :{pc + struct.unpack("<h", struct.pack("<H", u[1]))[0]:04x}'
        if fmt == '10t':
            return f'{name} :{pc + struct.unpack("<b", bytes([a]))[0]:04x}'
        if fmt == '20t':
            return f'{name} :{pc + struct.unpack("<h", struct.pack("<H", u[1]))[0]:04x}'
        if fmt == '11n':
            v = a >> 4
            v = v - 16 if v > 7 else v
            return f'{name} v{a & 0xf}, {v}'
        if fmt == '21s':
            return f'{name} v{a}, {struct.unpack("<h", struct.pack("<H", u[1]))[0]}'
        if fmt == '11x':
            return f'{name} v{a}'
        if fmt == '12x':
            return f'{name} v{a & 0xf}, v{a >> 4}'
        return f'{name} ' + ' '.join('%04x' % x for x in u)

    def dump(self, code):
        return [f'{pc:04x}: ' + self.render(op, fmt, u, pc) for pc, op, fmt, u in self.insns(code)]


def callers_of_string(dex, text):
    si = dex.find_string(text)
    if si is None:
        return []
    out = []
    for mi, code in dex.methods():
        for _, op, _, u in dex.insns(code):
            if op == 0x1a and u[1] == si or op == 0x1b and (u[1] | u[2] << 16) == si:
                out.append((mi, code))
                break
    return out


def callers_of_method(dex, needle):
    targets = {i for i in range(dex.meth_n) if needle in dex.meth(i)}
    out = []
    if not targets:
        return out
    for mi, code in dex.methods():
        for _, op, fmt, u in dex.insns(code):
            if fmt in ('35c', '3rc') and 0x6e <= op <= 0x78 and u[1] in targets:
                out.append((mi, code))
                break
    return out


def find_method(dex, needle):
    return [(mi, code) for mi, code in dex.methods() if needle in dex.meth(mi)]


def _expand_paths(patterns):
    paths = []
    for pat in patterns:
        if os.path.exists(pat):
            paths.append(pat)
        else:
            matched = sorted(glob.glob(pat))
            if not matched:
                raise FileNotFoundError(pat)
            paths.extend(matched)
    return paths


def main(argv=None):
    args = sys.argv[1:] if argv is None else list(argv)
    if len(args) < 3 or args[0] not in ('str', 'call', 'meth'):
        print('Usage: python -I -X utf8 tools/dex.py <str|call|meth> <needle> <classes.dex...>', file=sys.stderr)
        return 2
    mode, text = args[0], args[1]
    fn = {'str': callers_of_string, 'call': callers_of_method, 'meth': find_method}[mode]
    for p in _expand_paths(args[2:]):
        d = Dex(p)
        for mi, code in fn(d, text):
            print(f'### {p} :: {d.meth(mi)}')
            for line in d.dump(code):
                print('   ', line)
    return 0


if __name__ == '__main__':
    sys.exit(main())
