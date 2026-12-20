"""Writes the GameTest platform structure (7x4x7, stone floor at y=0). Usage: python3 make_test_structure.py <out.nbt>"""
import gzip, struct, sys

def s(x): b = x.encode(); return struct.pack('>H', len(b)) + b
def tag(t, name, payload): return bytes([t]) + s(name) + payload
def i(v): return struct.pack('>i', v)
def compound(items): return b''.join(items) + b'\x00'
def lst(elem_type, elems): return bytes([elem_type]) + i(len(elems)) + b''.join(elems)

W, H, D = 7, 4, 7
blocks = [compound([tag(9, 'pos', lst(3, [i(x), i(0), i(z)])), tag(3, 'state', i(0))]) for x in range(W) for z in range(D)]
root = compound([
    tag(3, 'DataVersion', i(3955)),
    tag(9, 'size', lst(3, [i(W), i(H), i(D)])),
    tag(9, 'palette', lst(10, [compound([tag(8, 'Name', s('minecraft:stone'))])])),
    tag(9, 'blocks', lst(10, blocks)),
    tag(9, 'entities', lst(10, [])),
])
with gzip.open(sys.argv[1], 'wb') as f:
    f.write(tag(10, '', root))
